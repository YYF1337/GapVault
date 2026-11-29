package org.gapvault.core.monero

import org.gapvault.core.chain.ChainAddresses
import org.gapvault.core.evm.Keccak
import java.math.BigInteger

/**
 * Monero 子地址派生。
 *
 * 公式与官方 wallet 一致：
 * `m = sc_reduce32(keccak256("SubAddr\0" || a || major_le32 || minor_le32))`，
 * `D = B + m·G`（子地址 spend 公钥），`C = a·D`（子地址 view 公钥），
 * 前缀使用子地址网络字节（主网 0x2A）。账户 0 / 索引 0 即主地址本身。
 *
 * 仅需 view 私钥与 spend 公钥即可派生，因此观察端也能生成收款子地址。
 */
object MoneroSubaddress {

    private const val DOMAIN = "SubAddr"

    private val L = BigInteger(
        "7237005577332262213973186563042994240857116359379907606001950938285454250989"
    )

    data class Derived(
        val network: MoneroNetwork,
        val major: Int,
        val minor: Int,
        val spend: ByteArray,
        val view: ByteArray,
        val address: String
    )

    /** 由 spend 私钥派生（冷端路径）：view 私钥与 spend 公钥即时计算。 */
    fun fromSpendKey(
        spendKey: ByteArray,
        network: MoneroNetwork = MoneroNetwork.MAINNET,
        major: Int = 0,
        minor: Int = 0
    ): Derived {
        require(spendKey.size == 32) { "Monero spend key 必须为 32 字节" }
        val viewPrivate = ChainAddresses.moneroViewKey(spendKey)
        return try {
            derive(
                viewPrivate,
                ChainAddresses.moneroAddressPublicKey(spendKey),
                network, major, minor
            )
        } finally {
            viewPrivate.fill(0)
        }
    }

    /**
     * 由 view 私钥与 spend 公钥派生（观察端路径）；调用方负责清除 view 私钥。
     */
    fun derive(
        viewPrivateKey: ByteArray,
        spendPublicKey: ByteArray,
        network: MoneroNetwork = MoneroNetwork.MAINNET,
        major: Int = 0,
        minor: Int = 0
    ): Derived {
        require(viewPrivateKey.size == 32) { "Monero view key 必须为 32 字节" }
        require(spendPublicKey.size == 32) { "Monero spend 公钥必须为 32 字节" }
        require(major >= 0 && minor >= 0) { "子地址索引不能为负" }

        val spend = edPoint(spendPublicKey) ?: error("Monero spend 公钥无法解压")
        val viewScalar = reduce(viewPrivateKey)
        val baseView = edScalarMultBase(viewScalar)

        // (0,0) 是主地址，官方钱包同样特殊处理。
        if (major == 0 && minor == 0) {
            val address = MoneroAddress.encode(
                network, MoneroAddressType.STANDARD, spendPublicKey, baseView
            )
            return Derived(network, major, minor, spendPublicKey, baseView, address)
        }

        val m = subaddressScalar(viewPrivateKey, major, minor)
        val subSpendPoint = edPointAdd(spend, edScalarMultPoint(BASE, m))
        val subViewPoint = edScalarMultPoint(subSpendPoint, viewScalar)
        val subSpend = edEncode(subSpendPoint)
        val subView = edEncode(subViewPoint)
        val address = MoneroAddress.encode(
            network, MoneroAddressType.SUBADDRESS, subSpend, subView
        )
        return Derived(network, major, minor, subSpend, subView, address)
    }

    private fun subaddressScalar(viewPrivateKey: ByteArray, major: Int, minor: Int): ByteArray {
        val payload = ByteArray(DOMAIN.length + 1 + 32 + 8)
        DOMAIN.toByteArray(Charsets.US_ASCII).copyInto(payload, 0)
        payload[DOMAIN.length] = 0
        viewPrivateKey.copyInto(payload, DOMAIN.length + 1, 0, 32)
        writeLe32(payload, DOMAIN.length + 33, major)
        writeLe32(payload, DOMAIN.length + 37, minor)
        return reduce(Keccak.keccak256(payload)).also { payload.fill(0) }
    }

    private fun writeLe32(target: ByteArray, offset: Int, value: Int) {
        for (index in 0 until 4) {
            target[offset + index] = ((value ushr (8 * index)) and 0xff).toByte()
        }
    }

    /** sc_reduce32：小端 256 位整数对曲线阶取模。 */
    private fun reduce(bytes: ByteArray): ByteArray {
        val value = BigInteger(1, bytes.reversedArray()).mod(L)
        val raw = value.toByteArray()
        val out = ByteArray(32)
        for (index in 0 until minOf(32, raw.size)) {
            out[index] = raw[raw.size - 1 - index]
        }
        return out
    }

    private val P = BigInteger.TWO.pow(255).subtract(BigInteger.valueOf(19))
    private val D = BigInteger.valueOf(-121665L)
        .multiply(BigInteger.valueOf(121666L).modInverse(P)).mod(P)
    private val SQRT_M1 = BigInteger.TWO.modPow(P.subtract(BigInteger.ONE).divide(BigInteger.valueOf(4)), P)
    private val BASE: Point = run {
        val y = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)
        val x = solveX(y, even = true) ?: error("Ed25519 基点恢复失败")
        Point(x, y)
    }
    private val IDENTITY = Point(BigInteger.ZERO, BigInteger.ONE)

    private data class Point(val x: BigInteger, val y: BigInteger)

    /** 解压压缩点：y 低位 255 bit 为 y，最高位为 x 奇偶。 */
    private fun edPoint(encoded: ByteArray): Point? {
        if (encoded.size != 32) return null
        val bytes = encoded.copyOf()
        val sign = (bytes[31].toInt() and 0x80) != 0
        bytes[31] = (bytes[31].toInt() and 0x7f).toByte()
        val y = BigInteger(1, bytes.reversedArray()).mod(P)
        val x = solveX(y, even = !sign) ?: return null
        return Point(x, y)
    }

    private fun solveX(y: BigInteger, even: Boolean): BigInteger? {
        val y2 = y.multiply(y).mod(P)
        val u = y2.subtract(BigInteger.ONE).mod(P)
        val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
        val v3 = v.multiply(v).mod(P).multiply(v).mod(P)
        val v7 = v3.multiply(v3).mod(P).multiply(v).mod(P)
        var x = u.multiply(v3).mod(P)
            .multiply(u.multiply(v7).mod(P).modPow(
                P.subtract(BigInteger.valueOf(5)).divide(BigInteger.valueOf(8)), P
            )).mod(P)
        val vx2 = v.multiply(x).mod(P).multiply(x).mod(P)
        if (vx2.subtract(u).mod(P) != BigInteger.ZERO) {
            x = x.multiply(SQRT_M1).mod(P)
        }
        val check = v.multiply(x).mod(P).multiply(x).mod(P)
        if (check.subtract(u).mod(P) != BigInteger.ZERO) return null
        if (x.testBit(0) != !even) x = P.subtract(x).mod(P)
        return x
    }

    private fun edPointAdd(a: Point, b: Point): Point {
        val dxy = D.multiply(a.x).multiply(b.x).multiply(a.y).multiply(b.y).mod(P)
        val x = a.x.multiply(b.y).add(a.y.multiply(b.x)).mod(P)
            .multiply(BigInteger.ONE.add(dxy).mod(P).modInverse(P)).mod(P)
        val y = a.y.multiply(b.y).add(a.x.multiply(b.x)).mod(P)
            .multiply(BigInteger.ONE.subtract(dxy).mod(P).modInverse(P)).mod(P)
        return Point(x, y)
    }

    private fun edScalarMultBase(scalar: ByteArray): ByteArray = edEncode(edScalarMultPoint(BASE, scalar))

    private fun edScalarMultPoint(point: Point, scalar: ByteArray): Point {
        require(scalar.size == 32) { "Ed25519 标量必须为 32 字节" }
        val k = BigInteger(1, scalar.reversedArray())
        var acc = IDENTITY
        for (bit in 255 downTo 0) {
            acc = edPointAdd(acc, acc)
            if (k.testBit(bit)) acc = edPointAdd(acc, point)
        }
        return acc
    }

    private fun edEncode(point: Point): ByteArray {
        val raw = point.y.toByteArray()
        val trimmed = if (raw.size > 32) raw.copyOfRange(raw.size - 32, raw.size) else raw
        val padded = if (trimmed.size < 32) ByteArray(32 - trimmed.size) + trimmed else trimmed
        val out = ByteArray(32)
        for (index in 0 until 32) {
            out[index] = padded[31 - index]
        }
        if (point.x.testBit(0)) out[31] = (out[31].toInt() or 0x80).toByte()
        return out
    }
}
