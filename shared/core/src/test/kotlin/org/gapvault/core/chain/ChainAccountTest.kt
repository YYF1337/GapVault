package org.gapvault.core.chain

import org.junit.jupiter.api.Test
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ChainAccountTest {

    private val mnemonic = "abandon abandon abandon abandon abandon abandon " +
        "abandon abandon abandon abandon abandon about"

    @Test
    fun `slip10 official vector`() {
        val seed = Hashes.hexToBytes("000102030405060708090a0b0c0d0e0f")
        Slip10Node.fromSeed(seed).use { node ->
            assertEquals(
                "2b4be7f19ee27bbf30c667b642d5f4aa69fd169872f8fc3059c08ebae2eb19e7",
                Hashes.bytesToHex(node.privateKey())
            )
            assertEquals(
                "a4b2856bfec510abab89753fac1ac0e1112364e7d250545963f135f2a33188ed",
                Hashes.bytesToHex(node.publicKey())
            )
        }
        Slip10Node.fromSeed(seed).use { master ->
            master.derive(0).use { child ->
                assertEquals(
                    "68e0fe46dfb67e368c75379acec591dad19df3cde26e63b93a8e704f1dade7a3",
                    Hashes.bytesToHex(child.privateKey())
                )
            }
        }
    }

    @Test
    fun `btc derives bip84 native segwit address`() {
        val words = mnemonic.split(' ')

        val account = ChainAccountDeriver.deriveAtIndex(words, Chain.BTC, 0)
        assertEquals("m/84'/0'/0'/0/0", account.path)
        // BIP84 官方向量：abandon…about 的首个接收地址
        assertEquals("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", account.address)

        val fifth = ChainAccountDeriver.deriveAtIndex(words, Chain.BTC, 5)
        assertEquals("m/84'/0'/0'/0/5", fifth.path)
        assertTrue(fifth.address.startsWith("bc1q"))
        assertNotEquals(account.address, fifth.address)

        val secret = ChainAccountDeriver.derivePrivateKeyAtIndex(words, Chain.BTC, 0)
        try {
            assertEquals(32, secret.size)
        } finally {
            secret.fill(0)
        }
    }

    @Test
    fun `indexed private key matches derived address`() {
        val words = mnemonic.split(' ')
        val index = 5

        val evmAccount = ChainAccountDeriver.deriveAtIndex(words, Chain.EVM, index)
        val evmSecret = ChainAccountDeriver.derivePrivateKeyAtIndex(words, Chain.EVM, index)
        try {
            assertEquals(
                evmAccount.address.lowercase(),
                org.gapvault.core.evm.EvmKey.addressOf(evmSecret).lowercase()
            )
        } finally {
            evmSecret.fill(0)
        }

        val solanaAccount = ChainAccountDeriver.deriveAtIndex(words, Chain.SOLANA, index)
        val solanaSeed = ChainAccountDeriver.derivePrivateKeyAtIndex(words, Chain.SOLANA, index)
        try {
            assertEquals(
                solanaAccount.address,
                Base58.encode(PrivateKeyFormats.ed25519PublicKey(solanaSeed))
            )
        } finally {
            solanaSeed.fill(0)
        }

        val tonAccount = ChainAccountDeriver.deriveAtIndex(words, Chain.TON, index)
        val tonSeed = ChainAccountDeriver.derivePrivateKeyAtIndex(words, Chain.TON, index)
        try {
            val publicKey = PrivateKeyFormats.ed25519PublicKey(tonSeed)
            assertEquals(
                tonAccount.address,
                org.gapvault.core.ton.TonWalletV4R2.address(publicKey)
                    .format(bounceable = false)
            )
        } finally {
            tonSeed.fill(0)
        }
    }

    @Test
    fun `base58 official vector and roundtrip`() {
        assertEquals("StV1DL6CwTryKyV", Base58.encode("hello world".toByteArray()))
        assertTrue(Base58.decode("StV1DL6CwTryKyV").contentEquals("hello world".toByteArray()))
    }

    @Test
    fun `bech32 vector decodes`() {
        val (hrp, words) = Bech32.decodeWords("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4")
        assertEquals("bc", hrp)
        assertEquals(33, words.size)
    }

    @Test
    fun `evm account matches known address`() {
        val account = ChainAccountDeriver.derive(mnemonic.split(' '), Chain.EVM)
        assertEquals("0x9858effd232b4033e47d90003d41ec34ecaeda94", account.address.lowercase())
        assertEquals("m/44'/60'/0'/0/0", account.path)
    }

    @Test
    fun `ed25519 chains derive formatted addresses`() {
        val words = mnemonic.split(' ')
        val solana = ChainAccountDeriver.derive(words, Chain.SOLANA)
        assertEquals(32, Base58.decode(solana.address).size)

        val sui = ChainAccountDeriver.derive(words, Chain.SUI)
        assertTrue(sui.address.startsWith("0x") && sui.address.length == 66)

        val aptos = ChainAccountDeriver.derive(words, Chain.APTOS)
        assertTrue(aptos.address.startsWith("0x") && aptos.address.length == 66)

        val near = ChainAccountDeriver.derive(words, Chain.NEAR)
        assertEquals(64, near.address.length)

        val seed = ByteArray(32) { (it + 3).toByte() }
        PrivateKeyFormats.parse(Chain.CARDANO, Hashes.bytesToHex(seed)).use { parsed ->
            assertTrue(ChainAccountDeriver.fromPrivateKey(parsed).address.startsWith("addr1"))
        }
        PrivateKeyFormats.parse(Chain.SUBSTRATE, Hashes.bytesToHex(seed)).use { parsed ->
            assertTrue(ChainAccountDeriver.fromPrivateKey(parsed).address.startsWith("5"))
        }

        val ton = ChainAccountDeriver.derive(words, Chain.TON)
        assertTrue(ton.address.startsWith("UQ") && ton.address.length == 48)
        assertNull(ton.note)
    }

    @Test
    fun `secp256k1 chains derive formatted addresses`() {
        val words = mnemonic.split(' ')
        assertTrue(ChainAccountDeriver.derive(words, Chain.TRON).address.startsWith("T"))
        assertTrue(ChainAccountDeriver.derive(words, Chain.COSMOS).address.startsWith("cosmos1"))
        assertTrue(ChainAccountDeriver.derive(words, Chain.XRP).address.startsWith("r"))
        assertTrue(ChainAccountDeriver.derive(words, Chain.FILECOIN).address.startsWith("f1"))
        assertTrue(ChainAccountDeriver.derive(words, Chain.CKB).address.startsWith("ckb1"))
    }

    @Test
    fun `litecoin dogecoin zcash derive formatted addresses`() {
        val words = mnemonic.split(' ')
        val ltc = ChainAccountDeriver.derive(words, Chain.LTC)
        assertTrue(ltc.address.startsWith("ltc1q"), "Litecoin 应为 bech32 P2WPKH")
        assertEquals("m/84'/2'/0'/0/0", ltc.path)

        val doge = ChainAccountDeriver.derive(words, Chain.DOGE)
        assertTrue(doge.address.startsWith("D"), "Dogecoin 应为 P2PKH D 开头")
        val dogePayload = Base58.decodeCheck(doge.address)
        assertEquals(0x1e, dogePayload[0].toInt() and 0xff)
        assertEquals(21, dogePayload.size)

        val zec = ChainAccountDeriver.derive(words, Chain.ZEC)
        assertTrue(zec.address.startsWith("t1"), "Zcash 应为透明 t1 地址")
        val zecPayload = Base58.decodeCheck(zec.address)
        assertEquals(22, zecPayload.size)
        assertEquals(0x1c, zecPayload[0].toInt() and 0xff)
        assertEquals(0xb8, zecPayload[1].toInt() and 0xff)
        assertTrue(zec.note != null)
    }

    @Test
    fun `cashaddr official vectors`() {
        // 创世 coinbase 地址（hash160 751e76...c74），payload 含 P2PKH version byte 0
        assertEquals(
            "bitcoincash:qp63uahgrxged4z5jswyt5dn5v3lzsem6cy4spdc2h",
            ChainAddresses.cashaddrEncode(
                "bitcoincash",
                byteArrayOf(0) + Hashes.hexToBytes("751e76e8199196d454941c45d1b3a323f1433bd6")
            )
        )
        // 20 字节 P2PKH 规范向量（cashaddr 实现通用测试集）
        assertEquals(
            "bitcoincash:qr6m7j9njldwwzlg9v7v53unlr4jkmx6eylep8ekg2",
            ChainAddresses.cashaddrEncode(
                "bitcoincash",
                byteArrayOf(0) + Hashes.hexToBytes("f5bf48b397dae70be82b3cca4793f8eb2b6cdac9")
            )
        )
        // 24 字节 payload 向量在规范实现中为 P2SH 类型，此处只保留 P2PKH 权威向量
    }

    @Test
    fun `bitcoin cash derives cashaddr with roundtrip`() {
        val words = mnemonic.split(' ')
        val bch = ChainAccountDeriver.derive(words, Chain.BCH)
        assertEquals("m/44'/145'/0'/0/0", bch.path)
        assertTrue(bch.address.startsWith("bitcoincash:q"), "BCH 应为 CashAddr P2PKH")
        val payload = ChainAddresses.cashaddrDecode(bch.address)
        assertEquals(21, payload.size)
        assertEquals(0, payload[0].toInt())
    }

    @Test
    fun `stellar derives strkey address`() {
        val words = mnemonic.split(' ')
        val xlm = ChainAccountDeriver.derive(words, Chain.XLM)
        assertEquals("m/44'/148'/0'", xlm.path)
        assertTrue(xlm.address.startsWith("G"), "Stellar 应为 G 开头 strkey")
        assertEquals(56, xlm.address.length)
        val payload = strkeyDecode(xlm.address)
        assertEquals(48, payload[0].toInt() and 0xff)
        assertEquals(35, payload.size)
    }

    @Test
    fun `monero only accepts official 25-word mnemonic`() {
        val mnemonic = "vinegar talent sorry hybrid ultimate template nimbly jukebox axes inactive veered " +
            "toenail pride plotting chrome victim agnostic science bailed paddles wounded peaches king laptop king"
        PrivateKeyFormats.parse(Chain.XMR, mnemonic).use { parsed ->
            val account = ChainAccountDeriver.fromPrivateKey(parsed)
            assertEquals(
                "43A8A4fqgD698bedTnjaqBdF9MgHEiiCq2nNXNMtqzNj3t1Fv2VsDc9i8zyFh6srcgdkQs5bhpwrvHPY646xu8ijSyeWRnJ",
                account.address
            )
            assertEquals(
                "287fe37fc3c6b9309cacb2ea3882aed8b01a4e00343b6a0aa7cac956a5ed6011",
                account.publicKeyHex
            )
            assertEquals(95, account.address.length)
            assertTrue(account.note != null)
        }
        // 十六进制 spend key 导入已移除
        assertFailsWith<IllegalArgumentException> {
            PrivateKeyFormats.parse(Chain.XMR, "01".repeat(32)).close()
        }
        // 24 词直接拒绝
        assertFailsWith<IllegalArgumentException> {
            PrivateKeyFormats.parse(
                Chain.XMR,
                "vinegar talent sorry hybrid ultimate template nimbly jukebox axes inactive veered " +
                    "toenail pride plotting chrome victim agnostic science bailed paddles wounded " +
                    "peaches king laptop"
            ).close()
        }
        // BIP-39 助记词不派生 Monero
        assertFailsWith<IllegalArgumentException> {
            ChainAccountDeriver.derive(mnemonic.split(' '), Chain.XMR)
        }
    }

    @Test
    fun `monero unreduced spend key uses raw view key and public key field`() {
        val spendKey = Hashes.hexToBytes("ff".repeat(32))
        val keys = ChainAddresses.moneroKeys(spendKey)
        assertEquals(
            "49voQEbjouUQSDikRWKUt1PGbS47TBde4hiGyftN46CvT7G378qfAdMRKMekVLopsc" +
                "BXNuY9N2tU99sn6Dcv2s5vFTnbQyA",
            ChainAddresses.moneroAddress(keys)
        )
        assertEquals(
            "db27fe4b7a4beb8c1b8c38a21e943a852304c9bb3035a5f36626b51162a68f9c",
            Hashes.bytesToHex(keys.spend)
        )
        // 导入路径不接受裸私钥
        assertFailsWith<IllegalArgumentException> {
            PrivateKeyFormats.parse(Chain.XMR, "ff".repeat(32)).close()
        }
    }

    @Test
    fun `ed25519 scalar base matches known encoding and bouncycastle oracle`() {
        // 标量 1 的公钥即基点压缩编码；小端表示为最低字节置 1
        val one = ByteArray(32).also { it[0] = 1 }
        assertEquals(
            "5866666666666666666666666666666666666666666666666666666666666666",
            Hashes.bytesToHex(ChainAddresses.moneroAddressPublicKey(one))
        )
        // BouncyCastle 互验：其公钥 = clamp(SHA512(seed)[0..31]) 的基点乘；
        // 测试端复现同一标量，比对压缩编码。
        val seed = ByteArray(32) { (it * 17 + 3).toByte() }
        val oracle = org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters(seed, 0)
            .generatePublicKey().encoded
        val hash = java.security.MessageDigest.getInstance("SHA-512").digest(seed)
        val scalar = hash.copyOfRange(0, 32)
        scalar[0] = (scalar[0].toInt() and 248).toByte()
        scalar[31] = ((scalar[31].toInt() and 63) or 64).toByte()
        assertEquals(
            Hashes.bytesToHex(oracle),
            Hashes.bytesToHex(ChainAddresses.moneroAddressPublicKey(scalar))
        )
    }

    @Test
    fun `derive at index replaces last path segment`() {
        val words = mnemonic.split(' ')
        val evm0 = ChainAccountDeriver.deriveAtIndex(words, Chain.EVM, 0)
        val evmDefault = ChainAccountDeriver.derive(words, Chain.EVM)
        assertEquals(evmDefault.address, evm0.address)
        assertEquals("m/44'/60'/0'/0/0", evm0.path)

        val evm1 = ChainAccountDeriver.deriveAtIndex(words, Chain.EVM, 1)
        assertEquals("m/44'/60'/0'/0/1", evm1.path)
        assertTrue(evm1.address != evm0.address)

        val xlm1 = ChainAccountDeriver.deriveAtIndex(words, Chain.XLM, 1)
        assertEquals("m/44'/148'/1'", xlm1.path)

        val sol1 = ChainAccountDeriver.deriveAtIndex(words, Chain.SOLANA, 1)
        assertEquals("m/44'/501'/0'/1'", sol1.path)

        assertFailsWith<IllegalArgumentException> {
            ChainAccountDeriver.deriveAtIndex(words, Chain.XMR, 0)
        }
    }

    /** 测试内实现的 Stellar strkey 解码：base32 → 字节，校验 CRC16-XModem。 */
    private fun strkeyDecode(address: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        require(address.length == 56) { "strkey 长度非法" }
        var accumulator = 0
        var bits = 0
        val out = mutableListOf<Byte>()
        address.forEach { char ->
            val index = alphabet.indexOf(char)
            require(index >= 0) { "strkey 字符非法" }
            accumulator = (accumulator shl 5) or index
            bits += 5
            while (bits >= 8) {
                bits -= 8
                out += ((accumulator ushr bits) and 0xff).toByte()
            }
        }
        val payload = out.toByteArray()
        require(payload.size == 35) { "strkey 长度非法" }
        var crc = 0
        payload.copyOfRange(0, 33).forEach { byte ->
            crc = crc xor ((byte.toInt() and 0xff) shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) {
                    (crc shl 1) xor 0x1021
                } else {
                    crc shl 1
                } and 0xFFFF
            }
        }
        val expected = (payload[33].toInt() and 0xff) or ((payload[34].toInt() and 0xff) shl 8)
        require(crc == expected) { "strkey CRC 不匹配" }
        return payload
    }

    @Test
    fun `import private key hex and wif`() {
        val secret = "0000000000000000000000000000000000000000000000000000000000000001"

        PrivateKeyFormats.parse(Chain.EVM, secret).use { parsed ->
            val account = ChainAccountDeriver.fromPrivateKey(parsed)
            assertEquals("0x7e5f4552091a69125d5dfcb7b8c2659029395bdf", account.address.lowercase())
            assertEquals("imported", account.path)
        }

        PrivateKeyFormats.parse(
            Chain.BTC,
            "KwDiBf89QgGbjEhKnhXJuH7LrciVrZi3qYjgd9M7rFU73sVHnoWn"
        ).use { parsed ->
            val account = ChainAccountDeriver.fromPrivateKey(parsed)
            assertTrue(account.address.startsWith("bc1q"))
        }

        PrivateKeyFormats.parse(
            Chain.BTC,
            "5HpHagT65TZzG1PH3CSu63k8DbpvD8s5ip4nEB3kEsreAnchuDf"
        ).use { parsed ->
            val account = ChainAccountDeriver.fromPrivateKey(parsed)
            assertTrue(account.address.startsWith("1"))
        }
    }

    @Test
    fun `solana accepts base58 64 byte json and seed`() {
        val seed = ByteArray(32) { (it + 1).toByte() }
        val publicKey = PrivateKeyFormats.ed25519PublicKey(seed)
        val secret64 = seed + publicKey

        PrivateKeyFormats.parse(Chain.SOLANA, Base58.encode(secret64)).use { parsed ->
            assertEquals(32, parsed.secret().size)
            assertEquals(
                Base58.encode(publicKey),
                ChainAccountDeriver.fromPrivateKey(parsed).address
            )
        }

        val json = secret64.joinToString(",", "[", "]") { (it.toInt() and 0xff).toString() }
        PrivateKeyFormats.parse(Chain.SOLANA, json).use { parsed ->
            assertEquals(Base58.encode(publicKey), ChainAccountDeriver.fromPrivateKey(parsed).address)
        }

        PrivateKeyFormats.parse(Chain.SOLANA, Hashes.bytesToHex(seed)).use { parsed ->
            assertEquals(Base58.encode(publicKey), ChainAccountDeriver.fromPrivateKey(parsed).address)
        }
    }

    @Test
    fun `all importable chains derive an address`() {
        val secret = ByteArray(32) { (it + 1).toByte() }
        Chain.values().filter { it.importable && it != Chain.XMR }.forEach { chain ->
            PrivateKeyFormats.parse(chain, Hashes.bytesToHex(secret)).use { parsed ->
                val account = ChainAccountDeriver.fromPrivateKey(parsed)
                assertTrue(account.address.isNotBlank(), "${chain.displayName} 地址为空")
                assertEquals("imported", account.path)
            }
        }
        PrivateKeyFormats.parse(
            Chain.XMR,
            "vinegar talent sorry hybrid ultimate template nimbly jukebox axes inactive veered " +
                "toenail pride plotting chrome victim agnostic science bailed paddles wounded " +
                "peaches king laptop king"
        ).use { parsed ->
            assertEquals("imported", ChainAccountDeriver.fromPrivateKey(parsed).path)
        }
    }

    @Test
    fun `invalid keys rejected`() {
        assertFailsWith<IllegalArgumentException> {
            PrivateKeyFormats.parse(Chain.SOLANA, "not a key").close()
        }
        assertFailsWith<IllegalArgumentException> {
            PrivateKeyFormats.parse(Chain.EVM, "00".repeat(31)).close()
        }
        val seed = ByteArray(32) { 7 }
        val wrong = seed + ByteArray(32) { 9 }
        assertFailsWith<IllegalArgumentException> {
            PrivateKeyFormats.parse(Chain.SOLANA, Hashes.bytesToHex(wrong)).close()
        }
    }
}

    @Test
    fun `BIP39 passphrase 改变派生地址`() {
        val words = "legal winner thank year wave sausage worth useful legal winner thank yellow".split(' ')
        val default = ChainAccountDeriver.deriveAtIndex(words, Chain.EVM, 0)
        val withPhrase = ChainAccountDeriver.deriveAtIndex(words, Chain.EVM, 0, "TREZOR")
        val otherPhrase = ChainAccountDeriver.deriveAtIndex(words, Chain.EVM, 0, "other")
        assertNotEquals(default.address, withPhrase.address)
        assertNotEquals(withPhrase.address, otherPhrase.address)
        assertEquals(default.address, ChainAccountDeriver.deriveAtIndex(words, Chain.EVM, 0, "").address)
    }

    @Test
    fun `passphrase 为空时与旧行为一致`() {
        val words = "legal winner thank year wave sausage worth useful legal winner thank yellow".split(' ')
        assertEquals(
            ChainAccountDeriver.deriveAtIndex(words, Chain.EVM, 3).address,
            ChainAccountDeriver.deriveAtIndex(words, Chain.EVM, 3, "").address
        )
    }

@Test
fun `SeedMaterial 的指纹随 passphrase 改变`() {
    val words = "legal winner thank year wave sausage worth useful legal winner thank yellow".split(' ')
    org.gapvault.core.vault.SeedMaterial.fromWords(words).use { plain ->
        org.gapvault.core.vault.SeedMaterial.fromWords(words, "TREZOR").use { withPhrase ->
            val net = org.gapvault.core.btc.BtcNetwork.MAINNET
            assertNotEquals(plain.fingerprint(net), withPhrase.fingerprint(net))
        }
    }
}
