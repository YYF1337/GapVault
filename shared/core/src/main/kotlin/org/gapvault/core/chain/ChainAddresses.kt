package org.gapvault.core.chain

import org.gapvault.core.evm.Keccak
import org.gapvault.core.evm.Secp256k1
import org.gapvault.core.ton.TonWalletV4R2
import java.math.BigInteger

/**
 * 各链地址编码。
 *
 * 只接收公钥字节，不保留私钥；EVM 与 TRON 共用 Keccak 地址体。
 */
object ChainAddresses {

    /** P2WPKH 主网地址，bc1q…。 */
    fun bitcoinP2wpkh(compressedPublicKey: ByteArray): String =
        bech32P2wpkh("bc", compressedPublicKey)

    /** Litecoin P2WPKH 主网地址，ltc1q…。 */
    fun litecoinP2wpkh(compressedPublicKey: ByteArray): String =
        bech32P2wpkh("ltc", compressedPublicKey)

    /** Bech32 P2WPKH 通用编码；hrp 区分 BTC 系分叉。 */
    private fun bech32P2wpkh(hrp: String, compressedPublicKey: ByteArray): String {
        require(compressedPublicKey.size == 33) { "压缩公钥必须为 33 字节" }
        val program = Hashes.hash160(compressedPublicKey)
        return Bech32.encodeWords(hrp, listOf(0) + Bech32.toWords(program))
    }

    /** P2PKH 主网地址，仅用于未压缩 WIF 私钥。 */
    fun bitcoinP2pkh(uncompressedPublicKey: ByteArray): String {
        require(uncompressedPublicKey.size == 65) { "未压缩公钥必须为 65 字节" }
        return base58P2pkh(byteArrayOf(0), Hashes.hash160(uncompressedPublicKey))
    }

    /** Dogecoin P2PKH 主网地址，D 开头。 */
    fun dogecoinP2pkh(compressedPublicKey: ByteArray): String =
        base58P2pkh(byteArrayOf(0x1e.toByte()), Hashes.hash160(compressedPublicKey))

    /** Zcash 透明 P2PKH 主网地址，t1 开头；shielded 地址不含隐私属性。 */
    fun zcashTransparentP2pkh(compressedPublicKey: ByteArray): String =
        base58P2pkh(byteArrayOf(0x1c.toByte(), 0xb8.toByte()), Hashes.hash160(compressedPublicKey))

    /** Base58Check P2PKH 通用编码；version 可为一到两字节。 */
    private fun base58P2pkh(version: ByteArray, hash160: ByteArray): String {
        require(hash160.size == 20) { "P2PKH 哈希必须为 20 字节" }
        return Base58.encodeCheck(version + hash160)
    }

    /** Bitcoin Cash CashAddr 编码，P2PKH 类型；prefix 固定 bitcoincash。 */
    fun bitcoinCashCashaddr(compressedPublicKey: ByteArray): String {
        require(compressedPublicKey.size == 33) { "压缩公钥必须为 33 字节" }
        val hash = Hashes.hash160(compressedPublicKey)
        return cashaddrEncode("bitcoincash", byteArrayOf(0) + hash)
    }

    /**
     * CashAddr 编码：5 位组打包，polymod 校验和 40 位，字符集与 bech32 相同。
     * payload 不足 5 位组时高位补零。
     */
    internal fun cashaddrEncode(prefix: String, payload: ByteArray): String {
        val charset = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
        val groups = pack5bit(payload)
        // CashAddr 前缀展开：每字符 ord & 31，再补一个 0 分隔；与 bech32 的高低分离不同。
        val checksumInput = prefix.map { it.code and 31 } + listOf(0) + groups +
            listOf(0, 0, 0, 0, 0, 0, 0, 0)
        val polymod = cashaddrPolymod(checksumInput)
        val checksum = IntArray(8) { ((polymod ushr (5 * (7 - it))) and 31L).toInt() }
        val data = groups + checksum.toList()
        return "$prefix:" + data.joinToString("") { charset[it].toString() }
    }

    /** CashAddr 解码，用于测试自洽；只接受 bitcoincash 前缀。 */
    fun cashaddrDecode(address: String): ByteArray {
        val text = address.trim().lowercase()
        require(text.startsWith("bitcoincash:")) { "CashAddr 前缀非法" }
        val charset = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
        val body = text.removePrefix("bitcoincash:")
        require(body.isNotEmpty()) { "CashAddr 为空" }
        val values = body.map { char ->
            val index = charset.indexOf(char)
            require(index >= 0) { "CashAddr 字符非法" }
            index
        }
        require(values.size > 8) { "CashAddr 长度非法" }
        val groups = values.subList(0, values.size - 8)
        val expected = cashaddrPolymod("bitcoincash".map { it.code and 31 } + listOf(0) + values)
        require(expected == 0L) { "CashAddr 校验和不匹配" }
        return Bech32.wordsToBytes(groups)
    }

    /** CashAddr 40 位 BCH 校验和，GF(2^5)，5 个生成器。 */
    private fun cashaddrPolymod(input: List<Int>): Long {
        val generators = longArrayOf(
            0x98f2bc8e61L, 0x79b76d99e2L, 0xf33e5fb3c4L, 0xae2eabe2a8L, 0x1e4f43e470L
        )
        var remainder = 1L
        input.forEach { value ->
            val top = remainder ushr 35
            remainder = ((remainder and 0x07ffffffffL) shl 5) xor value.toLong()
            generators.forEachIndexed { index, generator ->
                if ((top ushr index) and 1L == 1L) {
                    remainder = remainder xor generator
                }
            }
        }
        return remainder xor 1L
    }

    /** 字节流转 5 位组；右侧不足时低位补零（CashAddr 规则）。 */
    private fun pack5bit(data: ByteArray): List<Int> {
        val groups = mutableListOf<Int>()
        var accumulator = 0
        var bits = 0
        data.forEach { byte ->
            accumulator = (accumulator shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                groups += (accumulator ushr bits) and 31
            }
        }
        if (bits > 0) groups += (accumulator shl (5 - bits)) and 31
        return groups
    }

    /** Stellar strkey Ed25519 账户公钥，G 开头。 */
    fun stellarStrkey(ed25519PublicKey: ByteArray): String {
        require(ed25519PublicKey.size == 32) { "Ed25519 公钥必须为 32 字节" }
        val payload = byteArrayOf(48.toByte()) + ed25519PublicKey
        val checksum = crc16Xmodem(payload)
        return base32Standard(payload + byteArrayOf((checksum and 0xff).toByte(), (checksum ushr 8).toByte()))
    }

    fun isStellarAccount(text: String): Boolean {
        if (text.length != 56 || !text.startsWith("G")) return false
        val decoded = decodeBase32(text) ?: return false
        return stellarStrkey(decoded.copyOfRange(1, 33)) == text
    }

    private fun decodeBase32(text: String): ByteArray? = runCatching {
        Bech32.wordsToBytes(text.map { BASE32_ALPHABET.indexOf(it) })
    }.getOrNull()

    /** Filecoin ID、secp256k1、actor 和 BLS 地址。 */
    fun isFilecoinAddress(text: String): Boolean {
        if (text.length !in 3..86 || text.first() !in "ft") return false
        val body = text.drop(2)
        val size = when (text[1]) {
            '0' -> return body.toULongOrNull()?.toString() == body
            '1', '2' -> 20
            '3' -> 48
            else -> return false
        }
        if (body.any { it !in 'a'..'z' && it !in '2'..'7' }) return false
        val decoded = decodeBase32(body.uppercase()) ?: return false
        if (decoded.size != size + 4) return false
        val payload = decoded.copyOf(size)
        val checksum = Hashes.blake2b(byteArrayOf(text[1].digitToInt().toByte()) + payload, 32)
        return base32(payload + checksum) == body
    }

    private fun crc16Xmodem(data: ByteArray): Int {
        var crc = 0
        data.forEach { byte ->
            crc = crc xor ((byte.toInt() and 0xff) shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) {
                    (crc shl 1) xor 0x1021
                } else {
                    crc shl 1
                } and 0xFFFF
            }
        }
        return crc and 0xFFFF
    }

    private val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    private fun base32Standard(data: ByteArray): String {
        var accumulator = 0
        var bits = 0
        return buildString {
            data.forEach { byte ->
                accumulator = (accumulator shl 8) or (byte.toInt() and 0xff)
                bits += 8
                while (bits >= 5) {
                    bits -= 5
                    append(BASE32_ALPHABET[(accumulator ushr bits) and 31])
                }
            }
            if (bits > 0) append(BASE32_ALPHABET[(accumulator shl (5 - bits)) and 31])
        }
    }

    /**
     * Monero 地址：导入 spend key 派生 view key 并编码主网地址。
     *
     * view = sc_reduce32(keccak256(spend 原始字节))，与官方 hash_to_scalar 一致；
     * spend 公钥由原始标量基点乘得到，等价于归约后标量。
     * 地址为 0x12 || spendPub || viewPub || keccak 校验前 4 字节，按 Monero Base58 编码。
     */
    fun monero(spendKey: ByteArray): String = moneroAddress(moneroKeys(spendKey))

    /**
     * Monero view 私钥：sc_reduce32(keccak256(spend key))。
     *
     * 仅供 watch-only 钱包导入与展示；持有 view 私钥可读取全部收支，但不具备转账能力。
     */
    fun moneroViewKey(spendKey: ByteArray): ByteArray {
        require(spendKey.size == 32) { "Monero spend key 必须为 32 字节" }
        return moneroScalar(Keccak.keccak256(spendKey))
    }

    /** Monero 公开密钥对；仅供地址编码与展示，不保留私钥。 */
    internal class MoneroPublicKeys(val spend: ByteArray, val view: ByteArray)

    internal fun moneroKeys(spendKey: ByteArray): MoneroPublicKeys {
        require(spendKey.size == 32) { "Monero spend key 必须为 32 字节" }
        val viewScalar = moneroViewKey(spendKey)
        return MoneroPublicKeys(
            spend = ed25519ScalarBase(spendKey),
            view = ed25519ScalarBase(viewScalar)
        )
    }

    internal fun moneroAddress(keys: MoneroPublicKeys): String {
        val payload = byteArrayOf(0x12) + keys.spend + keys.view
        val checksum = Keccak.keccak256(payload).copyOfRange(0, 4)
        return moneroBase58(payload + checksum)
    }

    /** 供测试互验：Ed25519 基点标量乘压缩编码。 */
    internal fun moneroAddressPublicKey(scalar: ByteArray): ByteArray = ed25519ScalarBase(scalar)

    /**
     * Monero sc_reduce32：输入字节串按 32 字节小端数值解释，mod 曲线阶后输出小端。
     */
    private fun moneroScalar(bytes: ByteArray): ByteArray {
        val raw = BigInteger(1, bytes.reversedArray()).mod(MONERO_L).toByteArrayUnsigned()
        val out = ByteArray(32)
        for (index in raw.indices) {
            out[index] = raw[raw.size - 1 - index]
        }
        return out
    }

    private fun BigInteger.toByteArrayUnsigned(): ByteArray {
        val raw = toByteArray()
        return if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
    }

    /**
     * Ed25519 基点标量乘，输出压缩编码。
     *
     * BouncyCastle rfc8032 入口不可用，此处以 affine BigInteger 实现
     * twisted Edwards(a=-1) 统一加法公式；仅用于 Monero 密钥派生，
     * 不承担签名性能路径。不做 Ed25519 标量 clamp，与 Monero 语义一致。
     */
    private fun ed25519ScalarBase(scalar: ByteArray): ByteArray =
        encodeEdPoint(edScalarMultBasePoint(scalar))

    /**
     * RFC 8032 / Monero 标量均为 32 字节小端解释；不做 Ed25519 clamp。
     */
    private fun edScalarMultBasePoint(scalar: ByteArray): Pair<BigInteger, BigInteger> {
        require(scalar.size == 32) { "Ed25519 标量必须为 32 字节" }
        val k = BigInteger(1, scalar.reversedArray())
        var acc = ED_IDENTITY
        for (bit in 255 downTo 0) {
            acc = edPointAdd(acc, acc)
            if (k.testBit(bit)) acc = edPointAdd(acc, ED_BASE)
        }
        return acc
    }

    private fun edPointAdd(
        p: Pair<BigInteger, BigInteger>,
        q: Pair<BigInteger, BigInteger>
    ): Pair<BigInteger, BigInteger> {
        val (x1, y1) = p
        val (x2, y2) = q
        val dx = ED_D.multiply(x1).multiply(x2).multiply(y1).multiply(y2).mod(ED_P)
        val x3 = x1.multiply(y2).add(y1.multiply(x2))
            .multiply(BigInteger.ONE.add(dx).modInverse(ED_P)).mod(ED_P)
        val y3 = y1.multiply(y2).add(x1.multiply(x2))
            .multiply(BigInteger.ONE.subtract(dx).mod(ED_P).modInverse(ED_P)).mod(ED_P)
        return x3 to y3
    }

    /** 压缩编码：y 低端序 32 字节，最高位为 x 的奇偶。 */
    private fun encodeEdPoint(point: Pair<BigInteger, BigInteger>): ByteArray {
        val (x, y) = point
        val yBytes = y.toByteArrayUnsigned()
        val out = ByteArray(32)
        for (index in yBytes.indices) {
            out[index] = yBytes[yBytes.size - 1 - index]
        }
        if (x.testBit(0)) {
            out[31] = (out[31].toInt() or 0x80).toByte()
        }
        return out
    }

    private val ED_P = BigInteger.TWO.pow(255).subtract(BigInteger.valueOf(19))
    private val ED_D = BigInteger.valueOf(-121665L)
        .multiply(BigInteger.valueOf(121666L).modInverse(ED_P)).mod(ED_P)

    /** 基点 y = 4/5；x 由曲线方程恢复，取偶数解（编码符号位 0）。 */
    private val ED_BASE: Pair<BigInteger, BigInteger> = run {
        val y = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(ED_P)).mod(ED_P)
        val v = y.multiply(y).subtract(BigInteger.ONE).mod(ED_P)
            .multiply(ED_D.multiply(y).multiply(y).add(BigInteger.ONE).modInverse(ED_P))
            .mod(ED_P)
        val exponent = ED_P.add(BigInteger.valueOf(3)).divide(BigInteger.valueOf(8))
        val candidate = v.modPow(exponent, ED_P)
        val square = candidate.multiply(candidate).mod(ED_P)
        val sqrtMinusOne = BigInteger.TWO.modPow(
            ED_P.subtract(BigInteger.ONE).divide(BigInteger.valueOf(4)), ED_P
        )
        val solved = when (square) {
            v -> candidate
            v.negate().mod(ED_P) -> candidate.multiply(sqrtMinusOne).mod(ED_P)
            else -> error("Ed25519 基点恢复失败")
        }
        val even = if (solved.testBit(0)) ED_P.subtract(solved) else solved
        even to y
    }
    private val ED_IDENTITY = BigInteger.ZERO to BigInteger.ONE

    /** Monero Base58：按 8 字节块转 11 字符，尾块按表映射。 */
    private fun moneroBase58(payload: ByteArray): String {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        val encodedSizes = intArrayOf(0, 2, 3, 5, 6, 7, 9, 10, 11)
        val result = StringBuilder()
        var offset = 0
        while (offset < payload.size) {
            val blockSize = minOf(8, payload.size - offset)
            var value = BigInteger.ZERO
            for (index in 0 until blockSize) {
                value = value.shiftLeft(8).or(BigInteger.valueOf(payload[offset + index].toLong() and 0xff))
            }
            val encoded = ByteArray(encodedSizes[blockSize])
            for (index in encoded.indices) {
                val digit = value.mod(MONERO_B58_BASE)
                encoded[index] = alphabet[digit.toInt()].code.toByte()
                value = value.divide(MONERO_B58_BASE)
            }
            result.append(String(encoded, Charsets.US_ASCII).reversed())
            offset += blockSize
        }
        return result.toString()
    }

    /** Monero/Ed25519 曲线阶 l = 2^252 + 27742317777372353535851937790883648493。 */
    private val MONERO_L =
        BigInteger("7237005577332262213973186563042994240857116359379907606001950938285454250989")
    private val MONERO_B58_BASE = BigInteger.valueOf(58)

    /** TRON 地址，T 开头。 */
    fun tron(uncompressedPublicKey: ByteArray): String {
        require(uncompressedPublicKey.size == 65 && uncompressedPublicKey[0] == 0x04.toByte()) {
            "TRON 需要 65 字节未压缩公钥"
        }
        val hash = Keccak.keccak256(uncompressedPublicKey.copyOfRange(1, 65))
        return Base58.encodeCheck(byteArrayOf(0x41) + hash.copyOfRange(12, 32))
    }

    /** Cosmos SDK 地址。 */
    fun cosmos(compressedPublicKey: ByteArray, hrp: String = "cosmos"): String {
        require(compressedPublicKey.size == 33) { "Cosmos 需要压缩公钥" }
        return Bech32.encode(hrp, Hashes.hash160(compressedPublicKey))
    }

    /** XRP Classic 地址，r 开头。 */
    fun xrp(compressedPublicKey: ByteArray): String {
        require(compressedPublicKey.size == 33) { "XRP 需要压缩公钥" }
        return Base58.encodeRippleCheck(byteArrayOf(0) + Hashes.hash160(compressedPublicKey))
    }

    /** Solana 地址，Ed25519 公钥 Base58。 */
    fun solana(ed25519PublicKey: ByteArray): String {
        require(ed25519PublicKey.size == 32) { "Ed25519 公钥必须为 32 字节" }
        return Base58.encode(ed25519PublicKey)
    }

    /** NEAR 隐式账户，公钥十六进制。 */
    fun near(ed25519PublicKey: ByteArray): String =
        Hashes.bytesToHex(ed25519PublicKey)

    /** Sui 地址，blake2b-256(0x00 || 公钥)。 */
    fun sui(ed25519PublicKey: ByteArray): String {
        require(ed25519PublicKey.size == 32) { "Ed25519 公钥必须为 32 字节" }
        return "0x" + Hashes.bytesToHex(Hashes.blake2b(byteArrayOf(0) + ed25519PublicKey, 256))
    }

    /** Aptos 地址，sha3-256(公钥 || 0x00)。 */
    fun aptos(ed25519PublicKey: ByteArray): String {
        require(ed25519PublicKey.size == 32) { "Ed25519 公钥必须为 32 字节" }
        return "0x" + Hashes.bytesToHex(Hashes.sha3_256(ed25519PublicKey + byteArrayOf(0)))
    }

    /** Filecoin f1 地址。 */
    fun filecoin(uncompressedPublicKey: ByteArray): String {
        require(uncompressedPublicKey.size == 65) { "Filecoin 需要未压缩公钥" }
        val payload = Hashes.blake2b(uncompressedPublicKey, 160)
        // 协议号参与校验，但在文本中已由 f1 表示。
        val checksum = Hashes.blake2b(byteArrayOf(1) + payload, 32)
        return "f1" + base32(payload + checksum)
    }

    /** RFC 0021，主网 SECP256K1_BLAKE160_SIGHASH_ALL 锁的完整地址。 */
    fun ckb(compressedPublicKey: ByteArray): String {
        require(compressedPublicKey.size == 33) { "CKB 需要压缩公钥" }
        val hash = Hashes.blake2bPersonal(compressedPublicKey, 256, "ckb-default-hash".toByteArray())
        return ckbSecpAddress(hash.copyOf(20))
    }

    internal fun ckbSecpAddress(args: ByteArray): String {
        require(args.size == 20)
        val codeHash = Hashes.hexToBytes("9bd7e06f3ecf4be0f2fcd2188b23f1b9fcc88e5d4b65a8637b17723bbda3cce8")
        return Bech32.encode("ckb", byteArrayOf(0) + codeHash + byteArrayOf(1) + args, bech32m = true)
    }

    /** 只更新能用随附公钥精确复现的旧版地址，绝不替换用户输入的其他地址。 */
    fun upgradeLegacyAddress(account: ChainAccount): ChainAccount {
        val legacy = when (account.chain) {
            Chain.FILECOIN -> account.address.startsWith("f1") && account.address.length == 42
            Chain.CKB -> account.address.startsWith("ckb1") && account.address.length == 46
            else -> false
        }
        if (!legacy || account.publicKeyHex.length !in setOf(66, 130)) return account
        val point = runCatching {
            Secp256k1.curve.decodePoint(Hashes.hexToBytes(account.publicKeyHex))
        }.getOrNull() ?: return account
        val key = point.getEncoded(account.chain == Chain.CKB)
        val hash = Hashes.blake2b(key, 160)
        val previous = if (account.chain == Chain.FILECOIN) {
            val payload = byteArrayOf(1) + hash
            "f1" + base32(payload + Hashes.blake2b(payload, 512).copyOf(4))
        } else {
            Bech32.encode("ckb", byteArrayOf(0, 0) + hash, bech32m = true)
        }
        if (previous != account.address) return account
        return account.copy(address = if (account.chain == Chain.FILECOIN) filecoin(key) else ckb(key))
    }

    /** Cardano 企业地址，仅含支付密钥哈希。 */
    fun cardanoEnterprise(ed25519PublicKey: ByteArray): String {
        require(ed25519PublicKey.size == 32) { "Ed25519 公钥必须为 32 字节" }
        val payload = byteArrayOf(0x61) + Hashes.blake2b(ed25519PublicKey, 224)
        return Bech32.encode("addr", payload)
    }

    /** Substrate SS58 地址，网络前缀 42，Ed25519 账户。 */
    fun substrate(ed25519PublicKey: ByteArray): String {
        require(ed25519PublicKey.size == 32) { "Ed25519 公钥必须为 32 字节" }
        val body = byteArrayOf(42) + ed25519PublicKey
        val checksum = Hashes.blake2b("SS58PRE".toByteArray(Charsets.US_ASCII) + body, 512)
            .copyOfRange(0, 2)
        return Base58.encode(body + checksum)
    }

    /** TON Wallet V4R2 用户友好地址（非 bounceable）。 */
    fun ton(ed25519PublicKey: ByteArray): String =
        TonWalletV4R2.address(ed25519PublicKey).format(bounceable = false)

    private fun base32(data: ByteArray): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz234567"
        var accumulator = 0
        var bits = 0
        return buildString {
            data.forEach { byte ->
                accumulator = (accumulator shl 8) or (byte.toInt() and 0xff)
                bits += 8
                while (bits >= 5) {
                    bits -= 5
                    append(alphabet[(accumulator ushr bits) and 31])
                }
            }
            if (bits > 0) append(alphabet[(accumulator shl (5 - bits)) and 31])
        }
    }
}
