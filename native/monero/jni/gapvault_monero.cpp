// JNI bridge for the official Monero wallet2 library.
// Cold side: parse an unsigned transaction set, expose a review summary, sign offline.
// Watch side: watch-only wallet construction, daemon sync, unsigned transaction set export.

#include <jni.h>
#include <android/log.h>

#include <cstdio>
#include <cstring>
#include <memory>
#include <sstream>
#include <stdexcept>
#include <string>
#include <vector>

#include "wallet/wallet2.h"
#include "mnemonics/electrum-words.h"
#include "cryptonote_basic/cryptonote_basic_impl.h"
#include "cryptonote_basic/cryptonote_format_utils.h"
#include "common/util.h"
#include "string_tools.h"
#include "wipeable_string.h"

#define LOG_TAG "GapVaultMonero"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

using tools::wallet2;

struct WalletHandle {
    std::unique_ptr<wallet2> wallet;
    std::string path;
    epee::wipeable_string password;
    bool watch_only = false;
    bool daemon_ready = false;
};

std::string to_string(JNIEnv *env, jstring value) {
    if (value == nullptr) {
        return {};
    }
    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string out(chars == nullptr ? "" : chars);
    if (chars != nullptr) {
        env->ReleaseStringUTFChars(value, chars);
    }
    return out;
}

std::vector<uint8_t> to_bytes(JNIEnv *env, jbyteArray value) {
    std::vector<uint8_t> out;
    if (value == nullptr) {
        return out;
    }
    const jsize size = env->GetArrayLength(value);
    out.resize(static_cast<size_t>(size));
    env->GetByteArrayRegion(value, 0, size, reinterpret_cast<jbyte *>(out.data()));
    return out;
}

epee::wipeable_string to_secret(JNIEnv *env, jbyteArray value) {
    if (value == nullptr) {
        return {};
    }
    const jsize size = env->GetArrayLength(value);
    std::vector<char> buffer(static_cast<size_t>(size));
    env->GetByteArrayRegion(value, 0, size, reinterpret_cast<jbyte *>(buffer.data()));
    epee::wipeable_string secret(buffer.data(), buffer.size());
    if (!buffer.empty()) {
        memset(buffer.data(), 0, buffer.size());
    }
    return secret;
}

WalletHandle *handle_of(jlong handle) {
    auto *wallet = reinterpret_cast<WalletHandle *>(handle);
    if (wallet == nullptr || wallet->wallet == nullptr) {
        throw std::runtime_error("wallet is not open");
    }
    return wallet;
}

cryptonote::network_type network_of(jint network) {
    switch (network) {
        case 0:
            return cryptonote::MAINNET;
        case 1:
            return cryptonote::TESTNET;
        case 2:
            return cryptonote::STAGENET;
        default:
            throw std::runtime_error("unsupported network");
    }
}

void remove_wallet_files(const std::string &path) {
    std::remove((path + ".keys").c_str());
    std::remove((path + ".cache").c_str());
    std::remove((path + ".address.txt").c_str());
}

std::string json_escape(const std::string &value) {
    std::string out;
    out.reserve(value.size() + 8);
    for (unsigned char c : value) {
        switch (c) {
            case '"':
                out += "\\\"";
                break;
            case '\\':
                out += "\\\\";
                break;
            case '\n':
                out += "\\n";
                break;
            case '\r':
                out += "\\r";
                break;
            case '\t':
                out += "\\t";
                break;
            default:
                if (c < 0x20) {
                    char buffer[8];
                    snprintf(buffer, sizeof(buffer), "\\u%04x", c);
                    out += buffer;
                } else {
                    out += static_cast<char>(c);
                }
        }
    }
    return out;
}

void throw_illegal(JNIEnv *env, const std::string &message) {
    LOGE("%s", message.c_str());
    jclass type = env->FindClass("java/lang/IllegalStateException");
    if (type != nullptr) {
        env->ThrowNew(type, message.c_str());
    }
}

std::string describe_unsigned(wallet2 &wallet, const std::string &payload) {
    wallet2::unsigned_tx_set unsigned_set;
    if (!wallet.parse_unsigned_tx_from_str(payload, unsigned_set)) {
        throw std::runtime_error("invalid monero unsigned transaction set");
    }
    std::ostringstream out;
    out << "{\"txs\":[";
    for (size_t index = 0; index < unsigned_set.txes.size(); ++index) {
        const auto &tx = unsigned_set.txes[index];
        if (index > 0) {
            out << ",";
        }
        uint64_t input_amount = 0;
        for (const auto &source : tx.sources) {
            input_amount += source.amount;
        }
        uint64_t output_amount = 0;
        for (const auto &destination : tx.splitted_dsts) {
            output_amount += destination.amount;
        }
        const uint64_t fee = input_amount > output_amount ? input_amount - output_amount : 0;
        const size_t ring_size = tx.sources.empty() ? 0 : tx.sources.front().outputs.size();
        out << "{\"inputs\":" << tx.sources.size()
            << ",\"ringSize\":" << ring_size
            << ",\"fee\":" << fee
            << ",\"unlockTime\":" << tx.unlock_time
            << ",\"ringct\":" << (tx.use_rct ? "true" : "false")
            << ",\"destinations\":[";
        for (size_t d = 0; d < tx.splitted_dsts.size(); ++d) {
            const auto &destination = tx.splitted_dsts[d];
            const bool change = destination.amount == tx.change_dts.amount &&
                                memcmp(&destination.addr, &tx.change_dts.addr,
                                       sizeof(destination.addr)) == 0;
            if (d > 0) {
                out << ",";
            }
            out << "{\"address\":\""
                << json_escape(cryptonote::get_account_address_as_str(
                       wallet.nettype(), destination.is_subaddress, destination.addr))
                << "\",\"amount\":" << destination.amount
                << ",\"change\":" << (change ? "true" : "false") << "}";
        }
        out << "]}";
    }
    out << "]}";
    return out.str();
}

}  // namespace

// wallet2's device layer expects the host app to implement hardware-wallet
// transports. GapVault does not support them; report "no device" instead.
extern "C" int LedgerExchange(
    unsigned char *, unsigned int, unsigned char *, unsigned int) {
    return -1;
}

extern "C" int BtExchange(
    unsigned char *, unsigned int, unsigned char *, unsigned int) {
    return -1;
}

extern "C" {

JNIEXPORT jlong JNICALL
Java_org_gapvault_core_monero_MoneroNative_nativeCreateFromSpendKey(
    JNIEnv *env, jclass, jint network, jbyteArray spend_key, jbyteArray password,
    jstring work_dir) {
    try {
        const cryptonote::network_type nettype = network_of(network);
        std::vector<uint8_t> key_bytes = to_bytes(env, spend_key);
        if (key_bytes.size() != sizeof(crypto::secret_key)) {
            throw std::runtime_error("invalid monero spend key");
        }
        crypto::secret_key recovery_key{};
        memcpy(&recovery_key, key_bytes.data(), key_bytes.size());
        memset(key_bytes.data(), 0, key_bytes.size());
        epee::wipeable_string secret = to_secret(env, password);
        const std::string directory = to_string(env, work_dir);
        if (directory.empty()) {
            throw std::runtime_error("work directory is required");
        }
        auto handle = std::make_unique<WalletHandle>();
        handle->path = directory + "/wallet";
        remove_wallet_files(handle->path);
        handle->wallet = std::make_unique<wallet2>(nettype, 1, true);
        handle->wallet->generate(handle->path, secret, recovery_key, true, false, false);
        handle->wallet->set_offline(true);
        handle->password = std::move(secret);
        return reinterpret_cast<jlong>(handle.release());
    } catch (const std::exception &e) {
        throw_illegal(env, e.what());
        return 0;
    }
}

JNIEXPORT jlong JNICALL
Java_org_gapvault_core_monero_MoneroNative_nativeCreateWatchOnly(
    JNIEnv *env, jclass, jint network, jstring address, jstring view_key, jbyteArray password,
    jstring work_dir, jlong restore_height) {
    try {
        const cryptonote::network_type nettype = network_of(network);
        const std::string address_text = to_string(env, address);
        const std::string view_key_text = to_string(env, view_key);
        epee::wipeable_string secret = to_secret(env, password);
        const std::string directory = to_string(env, work_dir);
        if (directory.empty()) {
            throw std::runtime_error("work directory is required");
        }
        cryptonote::address_parse_info info;
        if (!cryptonote::get_account_address_from_str(info, nettype, address_text)) {
            throw std::runtime_error("invalid monero address");
        }
        crypto::secret_key view_secret;
        if (!epee::string_tools::hex_to_pod(view_key_text, view_secret)) {
            throw std::runtime_error("invalid monero view key");
        }
        auto handle = std::make_unique<WalletHandle>();
        handle->path = directory + "/wallet";
        remove_wallet_files(handle->path);
        handle->wallet = std::make_unique<wallet2>(nettype, 1, true);
        handle->wallet->generate(handle->path, secret, info.address, view_secret, false);
        handle->wallet->set_refresh_from_block_height(
            restore_height > 0 ? static_cast<uint64_t>(restore_height) : 0);
        handle->wallet->set_offline(false);
        handle->password = std::move(secret);
        handle->watch_only = true;
        return reinterpret_cast<jlong>(handle.release());
    } catch (const std::exception &e) {
        throw_illegal(env, e.what());
        return 0;
    }
}

JNIEXPORT void JNICALL
Java_org_gapvault_core_monero_MoneroNative_nativeClose(JNIEnv *, jclass, jlong handle) {
    auto *wallet = reinterpret_cast<WalletHandle *>(handle);
    if (wallet == nullptr) {
        return;
    }
    const std::string path = wallet->path;
    delete wallet;
    remove_wallet_files(path);
}

JNIEXPORT jstring JNICALL
Java_org_gapvault_core_monero_MoneroNative_nativeAddress(
    JNIEnv *env, jclass, jlong handle) {
    try {
        WalletHandle *wallet = handle_of(handle);
        return env->NewStringUTF(wallet->wallet->get_address_as_str().c_str());
    } catch (const std::exception &e) {
        throw_illegal(env, e.what());
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL
Java_org_gapvault_core_monero_MoneroNative_nativeDescribeUnsigned(
    JNIEnv *env, jclass, jlong handle, jbyteArray unsigned_set) {
    try {
        WalletHandle *wallet = handle_of(handle);
        const std::vector<uint8_t> bytes = to_bytes(env, unsigned_set);
        const std::string payload(bytes.begin(), bytes.end());
        return env->NewStringUTF(describe_unsigned(*wallet->wallet, payload).c_str());
    } catch (const std::exception &e) {
        throw_illegal(env, e.what());
        return nullptr;
    }
}

JNIEXPORT jstring JNICALL
Java_org_gapvault_core_monero_MoneroNative_nativeSignUnsigned(
    JNIEnv *env, jclass, jlong handle, jbyteArray unsigned_set) {
    try {
        WalletHandle *wallet = handle_of(handle);
        if (wallet->watch_only) {
            throw std::runtime_error("watch-only wallet cannot sign");
        }
        const std::vector<uint8_t> bytes = to_bytes(env, unsigned_set);
        wallet2::unsigned_tx_set parsed;
        if (!wallet->wallet->parse_unsigned_tx_from_str(
                std::string(bytes.begin(), bytes.end()), parsed)) {
            throw std::runtime_error("invalid monero unsigned transaction set");
        }
        std::vector<wallet2::pending_tx> pending;
        wallet2::signed_tx_set signed_set;
        if (!wallet->wallet->sign_tx(parsed, pending, signed_set)) {
            throw std::runtime_error("monero signing failed");
        }
        std::ostringstream out;
        out << "{\"txids\":[";
        for (size_t i = 0; i < signed_set.ptx.size(); ++i) {
            if (i > 0) {
                out << ",";
            }
            const auto &tx = signed_set.ptx[i].tx;
            out << "\"" << epee::string_tools::pod_to_hex(cryptonote::get_transaction_hash(tx))
                << "\"";
        }
        out << "],\"raw\":[";
        for (size_t i = 0; i < signed_set.ptx.size(); ++i) {
            if (i > 0) {
                out << ",";
            }
            out << "\""
                << epee::string_tools::buff_to_hex_nodelimer(
                       cryptonote::tx_to_blob(signed_set.ptx[i].tx))
                << "\"";
        }
        out << "],\"fees\":[";
        for (size_t i = 0; i < signed_set.ptx.size(); ++i) {
            if (i > 0) {
                out << ",";
            }
            out << signed_set.ptx[i].fee;
        }
        out << "]}";
        return env->NewStringUTF(out.str().c_str());
    } catch (const std::exception &e) {
        throw_illegal(env, e.what());
        return nullptr;
    }
}

JNIEXPORT jboolean JNICALL
Java_org_gapvault_core_monero_MoneroNative_nativeSetDaemon(
    JNIEnv *env, jclass, jlong handle, jstring url, jboolean trusted) {
    try {
        WalletHandle *wallet = handle_of(handle);
        if (!wallet->watch_only) {
            throw std::runtime_error("watch-only wallet is required for daemon access");
        }
        const std::string daemon = to_string(env, url);
        epee::net_utils::ssl_options_t ssl_options =
            epee::net_utils::ssl_support_t::e_ssl_support_autodetect;
        const bool ok = wallet->wallet->init(
            daemon, boost::none, "", 0, trusted == JNI_TRUE, ssl_options);
        wallet->daemon_ready = ok;
        return ok ? JNI_TRUE : JNI_FALSE;
    } catch (const std::exception &e) {
        throw_illegal(env, e.what());
        return JNI_FALSE;
    }
}

JNIEXPORT jlong JNICALL
Java_org_gapvault_core_monero_MoneroNative_nativeSync(
    JNIEnv *env, jclass, jlong handle) {
    try {
        WalletHandle *wallet = handle_of(handle);
        if (!wallet->daemon_ready) {
            throw std::runtime_error("daemon is not configured");
        }
        uint64_t blocks = 0;
        bool received = false;
        bool ok = false;
        wallet->wallet->refresh(wallet->wallet->is_trusted_daemon(), blocks, received, ok);
        if (!ok) {
            throw std::runtime_error("monero refresh failed");
        }
        wallet->wallet->store();
        return static_cast<jlong>(wallet->wallet->get_blockchain_current_height());
    } catch (const std::exception &e) {
        throw_illegal(env, e.what());
        return 0;
    }
}

JNIEXPORT jlong JNICALL
Java_org_gapvault_core_monero_MoneroNative_nativeHeight(
    JNIEnv *env, jclass, jlong handle) {
    try {
        WalletHandle *wallet = handle_of(handle);
        return static_cast<jlong>(wallet->wallet->get_blockchain_current_height());
    } catch (const std::exception &e) {
        throw_illegal(env, e.what());
        return 0;
    }
}

JNIEXPORT jbyteArray JNICALL
Java_org_gapvault_core_monero_MoneroNative_nativeCreateTransfer(
    JNIEnv *env, jclass, jlong handle, jstring destinations, jint mixin, jint priority) {
    try {
        WalletHandle *wallet = handle_of(handle);
        const std::string lines = to_string(env, destinations);
        std::vector<cryptonote::tx_destination_entry> targets;
        std::istringstream stream(lines);
        std::string line;
        while (std::getline(stream, line)) {
            if (line.empty()) {
                continue;
            }
            const size_t separator = line.find('|');
            if (separator == std::string::npos) {
                throw std::runtime_error("invalid destination line");
            }
            const std::string address = line.substr(0, separator);
            const uint64_t amount = std::stoull(line.substr(separator + 1));
            cryptonote::address_parse_info info;
            if (!cryptonote::get_account_address_from_str(
                    info, wallet->wallet->nettype(), address)) {
                throw std::runtime_error("invalid destination address");
            }
            cryptonote::tx_destination_entry entry{};
            entry.amount = amount;
            entry.addr = info.address;
            entry.is_subaddress = info.is_subaddress;
            entry.is_integrated = info.has_payment_id;
            targets.push_back(entry);
        }
        if (targets.empty()) {
            throw std::runtime_error("no destinations");
        }
        const auto pending = wallet->wallet->create_transactions_2(
            targets, static_cast<size_t>(mixin), static_cast<uint32_t>(priority), {}, 0, {});
        if (pending.empty()) {
            throw std::runtime_error("transaction construction failed");
        }
        const std::string unsigned_set = wallet->wallet->dump_tx_to_str(pending);
        if (unsigned_set.empty()) {
            throw std::runtime_error("unsigned transaction export failed");
        }
        jbyteArray out = env->NewByteArray(static_cast<jsize>(unsigned_set.size()));
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(unsigned_set.size()),
                                reinterpret_cast<const jbyte *>(unsigned_set.data()));
        return out;
    } catch (const std::exception &e) {
        throw_illegal(env, e.what());
        return nullptr;
    }
}

}  // extern "C"
