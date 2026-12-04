package org.gapvault.core.ton

import org.gapvault.core.chain.Ed25519Key
import org.gapvault.core.chain.Hashes
import org.gapvault.core.util.Base64Codec

/** TON 地址：workchain + 32 字节账户哈希。 */
data class TonAddress(val workchain: Int, val hash: ByteArray) {

    init {
        require(hash.size == 32) { "TON 地址哈希必须为 32 字节" }
        require(workchain in -128..127) { "TON workchain 非法" }
    }

    /** 用户友好地址；[bounceable] 为 false 时以 UQ 开头。 */
    fun format(bounceable: Boolean = false): String {
        val tag = if (bounceable) 0x11 else 0x51
        val payload = byteArrayOf(tag.toByte(), workchain.toByte()) + hash
        val checksum = crc16(payload)
        val bytes = payload + byteArrayOf((checksum ushr 8).toByte(), checksum.toByte())
        return Base64Codec.encode(bytes).replace('+', '-').replace('/', '_').trimEnd('=')
    }

    /** 原始格式 `workchain:hex`。 */
    fun toRaw(): String = "$workchain:${Hashes.bytesToHex(hash)}"

    override fun equals(other: Any?): Boolean =
        other is TonAddress && other.workchain == workchain && other.hash.contentEquals(hash)

    override fun hashCode(): Int = 31 * workchain + hash.contentHashCode()

    companion object {

        /** 解析用户友好地址或原始地址；仅接受主网。 */
        fun parse(text: String): TonAddress {
            val value = text.trim()
            if (value.contains(':')) {
                val parts = value.split(':')
                require(parts.size == 2) { "TON 原始地址格式非法" }
                val workchain = parts[0].toIntOrNull()
                    ?: throw IllegalArgumentException("TON workchain 非法")
                val hash = runCatching { Hashes.hexToBytes(parts[1]) }.getOrElse {
                    throw IllegalArgumentException("TON 地址哈希非法")
                }
                return TonAddress(workchain, hash)
            }
            val normalized = value.replace('-', '+').replace('_', '/')
                .let { if (it.length % 4 == 0) it else it + "=".repeat(4 - it.length % 4) }
            val bytes = runCatching { Base64Codec.decode(normalized) }.getOrElse {
                throw IllegalArgumentException("TON 地址编码非法")
            }
            require(bytes.size == 36) { "TON 地址长度非法" }
            val tag = bytes[0].toInt() and 0xFF
            require(tag and 0x80 == 0) { "仅支持 TON 主网地址" }
            require(tag and 0x7F == 0x11 || tag and 0x7F == 0x51) { "TON 地址标签非法" }
            val payload = bytes.copyOfRange(0, 34)
            val expected = crc16(payload)
            val actual = ((bytes[34].toInt() and 0xFF) shl 8) or (bytes[35].toInt() and 0xFF)
            require(expected == actual) { "TON 地址校验和错误" }
            return TonAddress(bytes[1].toInt(), bytes.copyOfRange(2, 34))
        }

        private fun crc16(data: ByteArray): Int {
            var crc = 0
            data.forEach { byte ->
                crc = crc xor ((byte.toInt() and 0xFF) shl 8)
                repeat(8) {
                    crc = if (crc and 0x8000 != 0) {
                        (crc shl 1) xor 0x1021
                    } else {
                        crc shl 1
                    }
                    crc = crc and 0xFFFF
                }
            }
            return crc
        }
    }
}

/** V4R2 转账参数；金额单位为 nanoton。 */
data class TonTransfer(
    val destination: String,
    val amountNano: Long,
    val seqno: Long,
    val validUntil: Long,
    val includeStateInit: Boolean,
    val bounce: Boolean = true,
    val subwalletId: Long = TonWalletV4R2.WALLET_ID
)

/** Jetton 转账参数；[jettonAmount] 为代币最小单位，[jettonWallet] 由观察端经链上查询提供。 */
data class TonJettonTransfer(
    val jettonWallet: String,
    val jettonAmount: java.math.BigInteger,
    val destination: String,
    val responseDestination: String,
    val forwardTonNano: Long,
    val amountNano: Long,
    val seqno: Long,
    val validUntil: Long,
    val subwalletId: Long = TonWalletV4R2.WALLET_ID
)

/** NFT 转账参数；[nftAddress] 为 NFT 合约地址，[destination] 为新所有者。 */
data class TonNftTransfer(
    val nftAddress: String,
    val destination: String,
    val responseDestination: String,
    val forwardTonNano: Long,
    val amountNano: Long,
    val seqno: Long,
    val validUntil: Long,
    val subwalletId: Long = TonWalletV4R2.WALLET_ID
)

/** 签名结果。 */
data class TonSignedTransfer(
    val address: String,
    val signedBocBase64: String,
    val bodyHash: String
)

/**
 * TON Wallet V4R2 地址与外部消息签名。
 *
 * 代码单元固定为官方 V4R2 BOC；外部消息只包含一条原生转账。
 */
object TonWalletV4R2 {

    /** 主网 V4R2 默认 subwallet_id。 */
    const val WALLET_ID = 698983191L

    private const val MAX_AMOUNT = 1_000_000_000_000_000_000L

    private val code: TonCell by lazy {
        TonCell.fromBoc(Base64Codec.decode(CODE_BOC))
    }

    /** 计算 StateInit Cell（seqno 固定为 0）。 */
    fun stateInit(publicKey: ByteArray, walletId: Long = WALLET_ID): TonCell {
        require(publicKey.size == 32) { "TON 公钥必须为 32 字节" }
        val data = TonCellBuilder()
            .storeUint(0, 32)
            .storeUint(walletId, 32)
            .storeBytes(publicKey)
            .storeBit(false)
            .endCell()
        return TonCellBuilder()
            .storeBit(false)
            .storeBit(false)
            .storeBit(true)
            .storeBit(true)
            .storeBit(false)
            .storeRef(code)
            .storeRef(data)
            .endCell()
    }

    /** 由 Ed25519 公钥计算 V4R2 地址。 */
    fun address(publicKey: ByteArray, walletId: Long = WALLET_ID): TonAddress =
        TonAddress(0, stateInit(publicKey, walletId).hash())

    /**
     * 构造并签名外部消息，返回 BOC 的 Base64。
     *
     * [includeStateInit] 为真时附带部署状态；已激活钱包应传 false。
     */
    fun signTransfer(
        publicKey: ByteArray,
        seed: ByteArray,
        transfer: TonTransfer
    ): TonSignedTransfer {
        require(publicKey.size == 32) { "TON 公钥必须为 32 字节" }
        require(transfer.subwalletId == WALLET_ID) { "TON 仅支持默认 subwallet_id" }
        require(transfer.amountNano in 1..MAX_AMOUNT) { "TON 金额超出范围" }
        require(transfer.seqno in 0..0xFFFFFFFFL) { "TON seqno 超出范围" }
        require(transfer.validUntil in 1..0xFFFFFFFFL) { "TON 有效期超出范围" }
        // V4R2 在首次部署（seqno 为 0）时约定有效期字段为全 1。
        if (transfer.seqno == 0L) {
            require(transfer.validUntil == 0xFFFFFFFFL) { "TON 首次部署有效期必须为 0xFFFFFFFF" }
        }
        val validUntil = transfer.validUntil
        val destination = TonAddress.parse(transfer.destination)
        require(destination.workchain == 0) { "TON 仅支持基础链 workchain 0" }
        val own = address(publicKey, transfer.subwalletId)
        require(own != destination) { "TON 发送方与接收方不能相同" }

        val internalMessage = buildInternalMessage(destination, transfer.amountNano, transfer.bounce)
        val unsignedBody = TonCellBuilder()
            .storeUint(transfer.subwalletId, 32)
            .storeUint(validUntil, 32)
            .storeUint(transfer.seqno, 32)
            .storeUint(0, 8)
            .storeUint(1, 8)
            .storeRef(internalMessage)
            .endCell()
        val signature = Ed25519Key.fromSeed(seed).use { it.sign(unsignedBody.hash()) }
        val signedBody = TonCellBuilder()
            .storeBytes(signature)
            .storeUint(transfer.subwalletId, 32)
            .storeUint(validUntil, 32)
            .storeUint(transfer.seqno, 32)
            .storeUint(0, 8)
            .storeUint(1, 8)
            .storeRef(internalMessage)
            .endCell()

        val message = TonCellBuilder()
            .storeUint(2, 2)
            .storeUint(0, 2)
            .storeUint(2, 2)
            .storeBit(false)
            .storeInt(own.workchain, 8)
            .storeBytes(own.hash)
            .storeCoins(0)
        if (transfer.includeStateInit) {
            message.storeBit(true)
            message.storeBit(true)
            message.storeRef(stateInit(publicKey, transfer.subwalletId))
        } else {
            message.storeBit(false)
        }
        val root = message
            .storeBit(true)
            .storeRef(signedBody)
            .endCell()
        return TonSignedTransfer(
            address = own.format(bounceable = false),
            signedBocBase64 = Base64Codec.encode(root.toBoc()),
            bodyHash = Hashes.bytesToHex(signedBody.hash())
        )
    }

    private fun buildInternalMessage(
        destination: TonAddress,
        amountNano: Long,
        bounce: Boolean
    ): TonCell = TonCellBuilder()
        .storeBit(false)
        .storeBit(true)
        .storeBit(bounce)
        .storeBit(false)
        .storeUint(0, 2)
        .storeUint(2, 2)
        .storeBit(false)
        .storeInt(destination.workchain, 8)
        .storeBytes(destination.hash)
        .storeCoins(amountNano)
        .storeBit(false)
        .storeCoins(0)
        .storeCoins(0)
        .storeUint(0, 64)
        .storeUint(0, 32)
        .storeBit(false)
        .storeBit(false)
        .endCell()

    /**
     * 构造并签名携带 Jetton 转账 body 的外部消息。
     *
     * body 为官方 Jetton `transfer` 布局（op=0x0f8a7ea5）：
     * query_id、代币金额、接收地址、退款地址、无自定义负载、
     * 通知金额与空 forward payload。
     */
    fun signJettonTransfer(
        publicKey: ByteArray,
        seed: ByteArray,
        jetton: TonJettonTransfer
    ): TonSignedTransfer {
        require(publicKey.size == 32) { "TON 公钥必须为 32 字节" }
        require(jetton.subwalletId == WALLET_ID) { "TON 仅支持默认 subwallet_id" }
        require(jetton.jettonAmount.signum() > 0) { "TON Jetton 金额必须大于零" }
        require(jetton.jettonAmount.bitLength() <= 120) { "TON Jetton 金额超出范围" }
        require(jetton.amountNano in 0..MAX_AMOUNT) { "TON 金额超出范围" }
        require(jetton.forwardTonNano in 0..MAX_AMOUNT) { "TON 通知金额超出范围" }
        require(jetton.seqno in 0..0xFFFFFFFFL) { "TON seqno 超出范围" }
        require(jetton.validUntil in 1..0xFFFFFFFFL) { "TON 有效期超出范围" }
        if (jetton.seqno == 0L) {
            throw IllegalArgumentException("TON Jetton 转账不支持未部署钱包")
        }
        val jettonWallet = TonAddress.parse(jetton.jettonWallet)
        val destination = TonAddress.parse(jetton.destination)
        val response = TonAddress.parse(jetton.responseDestination)
        require(jettonWallet.workchain == 0 && destination.workchain == 0 && response.workchain == 0) {
            "TON 仅支持基础链 workchain 0"
        }
        val own = address(publicKey, jetton.subwalletId)
        require(own != jettonWallet) { "TON 发送方不能是自己的 Jetton 钱包" }

        val body = TonCellBuilder()
            .storeUint(0x0f8a7ea5L, 32)
            .storeUint(0, 64)
            .storeVarUint16(jetton.jettonAmount)
            .storeStdAddress(destination)
            .storeStdAddress(response)
            .storeBit(false)
            .storeCoins(jetton.forwardTonNano)
            .storeBit(false)
            .endCell()

        val internalMessage = TonCellBuilder()
            .storeBit(false)
            .storeBit(true)
            .storeBit(false)
            .storeBit(false)
            .storeUint(0, 2)
            .storeUint(2, 2)
            .storeBit(false)
            .storeInt(jettonWallet.workchain, 8)
            .storeBytes(jettonWallet.hash)
            .storeCoins(jetton.amountNano)
            .storeCoins(0)
            .storeCoins(0)
            .storeUint(0, 64)
            .storeUint(0, 32)
            .storeBit(false)
            .storeBit(true)
            .storeRef(body)
            .endCell()

        val unsignedBody = TonCellBuilder()
            .storeUint(jetton.subwalletId, 32)
            .storeUint(jetton.validUntil, 32)
            .storeUint(jetton.seqno, 32)
            .storeUint(0, 8)
            .storeUint(1, 8)
            .storeRef(internalMessage)
            .endCell()
        val signature = Ed25519Key.fromSeed(seed).use { it.sign(unsignedBody.hash()) }
        val signedBody = TonCellBuilder()
            .storeBytes(signature)
            .storeUint(jetton.subwalletId, 32)
            .storeUint(jetton.validUntil, 32)
            .storeUint(jetton.seqno, 32)
            .storeUint(0, 8)
            .storeUint(1, 8)
            .storeRef(internalMessage)
            .endCell()

        val message = TonCellBuilder()
            .storeUint(2, 2)
            .storeUint(0, 2)
            .storeUint(2, 2)
            .storeBit(false)
            .storeInt(own.workchain, 8)
            .storeBytes(own.hash)
            .storeCoins(0)
            .storeBit(false)
            .storeBit(true)
            .storeRef(signedBody)
            .endCell()
        return TonSignedTransfer(
            address = own.format(bounceable = false),
            signedBocBase64 = Base64Codec.encode(message.toBoc()),
            bodyHash = Hashes.bytesToHex(signedBody.hash())
        )
    }

    /**
     * 构造并签名 NFT 转账外部消息。
     *
     * body 为 TEP-62 `transfer` 布局（op=0x5fcc3d14）：
     * query_id、新所有者、回执地址、无自定义负载、通知金额与空 forward payload。
     */
    fun signNftTransfer(
        publicKey: ByteArray,
        seed: ByteArray,
        nft: TonNftTransfer
    ): TonSignedTransfer {
        require(publicKey.size == 32) { "TON 公钥必须为 32 字节" }
        require(nft.subwalletId == WALLET_ID) { "TON 仅支持默认 subwallet_id" }
        require(nft.amountNano in 1..MAX_AMOUNT) { "TON 金额超出范围" }
        require(nft.forwardTonNano in 0..MAX_AMOUNT) { "TON 通知金额超出范围" }
        require(nft.seqno in 1..0xFFFFFFFFL) { "TON NFT 转账要求钱包已部署" }
        require(nft.validUntil in 1..0xFFFFFFFFL) { "TON 有效期超出范围" }
        val nftAddress = TonAddress.parse(nft.nftAddress)
        val destination = TonAddress.parse(nft.destination)
        val response = TonAddress.parse(nft.responseDestination)
        require(nftAddress.workchain == 0 && destination.workchain == 0 && response.workchain == 0) {
            "TON 仅支持基础链 workchain 0"
        }
        val own = address(publicKey, nft.subwalletId)
        require(own != destination) { "TON 不能将 NFT 转给自己" }

        val body = TonCellBuilder()
            .storeUint(0x5fcc3d14L, 32)
            .storeUint(0, 64)
            .storeStdAddress(destination)
            .storeStdAddress(response)
            .storeBit(false)
            .storeCoins(nft.forwardTonNano)
            .storeBit(false)
            .endCell()

        val internalMessage = TonCellBuilder()
            .storeBit(false)
            .storeBit(true)
            .storeBit(false)
            .storeUint(0, 2)
            .storeUint(2, 2)
            .storeBit(false)
            .storeInt(nftAddress.workchain, 8)
            .storeBytes(nftAddress.hash)
            .storeCoins(nft.amountNano)
            .storeCoins(0)
            .storeCoins(0)
            .storeUint(0, 64)
            .storeUint(0, 32)
            .storeBit(false)
            .storeBit(true)
            .storeRef(body)
            .endCell()

        val unsignedBody = TonCellBuilder()
            .storeUint(nft.subwalletId, 32)
            .storeUint(nft.validUntil, 32)
            .storeUint(nft.seqno, 32)
            .storeUint(0, 8)
            .storeUint(1, 8)
            .storeRef(internalMessage)
            .endCell()
        val signature = Ed25519Key.fromSeed(seed).use { it.sign(unsignedBody.hash()) }
        val signedBody = TonCellBuilder()
            .storeBytes(signature)
            .storeUint(nft.subwalletId, 32)
            .storeUint(nft.validUntil, 32)
            .storeUint(nft.seqno, 32)
            .storeUint(0, 8)
            .storeUint(1, 8)
            .storeRef(internalMessage)
            .endCell()

        val message = TonCellBuilder()
            .storeUint(2, 2)
            .storeUint(0, 2)
            .storeUint(2, 2)
            .storeBit(false)
            .storeInt(own.workchain, 8)
            .storeBytes(own.hash)
            .storeCoins(0)
            .storeBit(false)
            .storeBit(true)
            .storeRef(signedBody)
            .endCell()
        return TonSignedTransfer(
            address = own.format(bounceable = false),
            signedBocBase64 = Base64Codec.encode(message.toBoc()),
            bodyHash = Hashes.bytesToHex(signedBody.hash())
        )
    }

    private fun TonCellBuilder.storeStdAddress(address: TonAddress): TonCellBuilder =
        storeUint(2, 2)
            .storeBit(false)
            .storeInt(address.workchain, 8)
            .storeBytes(address.hash)

    /** 官方 V4R2 代码 BOC（ton-core 15.0.0，MIT）。 */
    private const val CODE_BOC =
        "te6ccgECFAEAAtQAART/APSkE/S88sgLAQIBIAIDAgFIBAUE+PKDCNcYINMf0x/THwL4I7vyZO1E0NMf0x/T//QE0VFDuvKhUVG68qIF+QFUEGT5EPKj+AAkpMjLH1JAyx9SMMv/UhD0AMntVPgPAdMHIcAAn2xRkyDXSpbTB9QC+wDoMOAhwAHjACHAAuMAAcADkTDjDQOkyMsfEssfy/8QERITAubQAdDTAyFxsJJfBOAi10nBIJJfBOAC0x8hghBwbHVnvSKCEGRzdHK9sJJfBeAD+kAwIPpEAcjKB8v/ydDtRNCBAUDXIfQEMFyBAQj0Cm+hMbOSXwfgBdM/yCWCEHBsdWe6kjgw4w0DghBkc3RyupJfBuMNBgcCASAICQB4AfoA9AQw+CdvIjBQCqEhvvLgUIIQcGx1Z4MesXCAGFAEywUmzxZY+gIZ9ADLaRfLH1Jgyz8gyYBA+wAGAIpQBIEBCPRZMO1E0IEBQNcgyAHPFvQAye1UAXKwjiOCEGRzdHKDHrFwgBhQBcsFUAPPFiP6AhPLassfyz/JgED7AJJfA+ICASAKCwBZvSQrb2omhAgKBrkPoCGEcNQICEekk30pkQzmkD6f+YN4EoAbeBAUiYcVnzGEAgFYDA0AEbjJftRNDXCx+AA9sp37UTQgQFA1yH0BDACyMoHy//J0AGBAQj0Cm+hMYAIBIA4PABmtznaiaEAga5Drhf/AABmvHfaiaEAQa5DrhY/AAG7SB/oA1NQi+QAFyMoHFcv/ydB3dIAYyMsFywIizxZQBfoCFMtrEszMyXP7AMhAFIEBCPRR8qcCAHCBAQjXGPoA0z/IVCBHgQEI9FHyp4IQbm90ZXB0gBjIywXLAlAGzxZQBPoCFMtqEssfyz/Jc/sAAgBsgQEI1xj6ANM/MFIkgQEI9Fnyp4IQZHN0cnB0gBjIywXLAlAFzxZQA/oCE8tqyx8Syz/Jc/sAAAr0AMntVA=="
}
