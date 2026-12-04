package org.gapvault.core.monero

/**
 * 官方 Monero wallet2 的 JNI 入口。
 *
 * 原生库只随冷端与观察端 APK 分发；JVM 单元测试不得调用这些方法。
 */
object MoneroNative {

    private val available: Boolean by lazy {
        runCatching { System.loadLibrary("gapvault_monero") }.isSuccess
    }

    fun isAvailable(): Boolean = available

    /** 网络编号必须与 C++ 侧的 cryptonote::network_type 一致。 */
    fun networkId(network: MoneroNetwork): Int = when (network) {
        MoneroNetwork.MAINNET -> 0
        MoneroNetwork.TESTNET -> 1
        MoneroNetwork.STAGENET -> 2
    }

    external fun nativeCreateFromSpendKey(
        network: Int,
        spendKey: ByteArray,
        password: ByteArray,
        workDir: String
    ): Long

    external fun nativeCreateWatchOnly(
        network: Int,
        address: String,
        viewKeyHex: String,
        password: ByteArray,
        workDir: String,
        restoreHeight: Long
    ): Long

    external fun nativeClose(handle: Long)

    external fun nativeAddress(handle: Long): String

    external fun nativeDescribeUnsigned(handle: Long, unsignedSet: ByteArray): String

    external fun nativeSignUnsigned(handle: Long, unsignedSet: ByteArray): String

    external fun nativeSetDaemon(handle: Long, url: String, trusted: Boolean): Boolean

    external fun nativeSync(handle: Long): Long

    external fun nativeHeight(handle: Long): Long

    external fun nativeCreateTransfer(
        handle: Long,
        destinations: String,
        mixin: Int,
        priority: Int
    ): ByteArray
}
