package org.gapvault.core.solana

import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Ed25519Key
import org.gapvault.core.util.Base64Codec
import java.io.ByteArrayOutputStream

/** 已解码的 Solana 交易语义；kind 决定展示字段。 */
data class SolanaReview(
    val feePayer: String,
    val recentBlockhash: String,
    val feeLamports: Long,
    /** system_transfer、spl_transfer、spl_transfer_checked、ata_create、stake_delegate、stake_deactivate、stake_withdraw。 */
    val kind: String = "system_transfer",
    /** system_transfer 的接收方与金额。 */
    val to: String = "",
    val lamports: Long = 0,
    /** SPL 转账的来源与目标 token 账户。 */
    val source: String = "",
    val destination: String = "",
    /** transfer_checked 的 mint 与精度。 */
    val mint: String = "",
    val tokenAmount: Long = 0,
    val decimals: Int = -1,
    /** Stake Program 指令的质押账户与验证人。 */
    val stakeAccount: String = "",
    val validator: String = "",
    /** stake_withdraw 的提款目标。 */
    val withdrawTo: String = ""
)

/**
 * Solana 交易编解码与 Ed25519 签名。
 *
 * 支持白名单指令：System 原生转账、SPL Token transfer / transferChecked、
 * ATA 幂等创建、Stake Program 委托 / 停用 / 提取；
 * 兼容 legacy 与 Versioned v0（要求无地址查找表）；
 * 其他程序、附加指令与多签名一律拒绝。
 */
object SolanaTransaction {

    /** 单签名交易的基础手续费（lamports）。 */
    const val FEE_PER_SIGNATURE = 5_000L

    private val SYSTEM_PROGRAM = ByteArray(32)
    private val TOKEN_PROGRAM = decodeProgram("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")
    private val ATA_PROGRAM = decodeProgram("ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL")
    private val STAKE_PROGRAM = decodeProgram("Stake11111111111111111111111111111111111111")
    private val RENT_SYSVAR = decodeProgram("SysvarRent111111111111111111111111111111111")
    private const val STAKE_ACCOUNT_SPACE = 200L

    private fun decodeProgram(base58: String): ByteArray =
        runCatching { Base58.decode(base58) }.getOrElse {
            throw IllegalStateException("Solana 程序地址非法")
        }.also { require(it.size == 32) }

    private fun programMatches(keys: List<ByteArray>, index: Int, program: ByteArray): Boolean =
        index in keys.indices && keys[index].contentEquals(program)

    /** 构造 legacy 转账消息（不含签名）。 */
    fun buildMessage(
        from: String,
        to: String,
        lamports: Long,
        recentBlockhash: String
    ): ByteArray {
        require(lamports > 0) { "Solana 金额必须大于零" }
        val fromKey = decodeKey(from, "发送方")
        val toKey = decodeKey(to, "接收方")
        val blockhash = decodeKey(recentBlockhash, "区块哈希")
        require(blockhash.any { it != 0.toByte() }) { "Solana 区块哈希不能为零" }
        require(!fromKey.contentEquals(toKey)) { "发送方与接收方不能相同" }

        val data = ByteArray(12)
        data[0] = 2
        writeU64Le(data, 4, lamports)
        require(lamports <= MAX_SAFE_LAMPORTS) { "Solana 金额超出范围" }

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(1, 0, 1))
        writeShortVec(out, 3)
        out.write(fromKey)
        out.write(toKey)
        out.write(SYSTEM_PROGRAM)
        out.write(blockhash)
        writeShortVec(out, 1)
        out.write(2)
        writeShortVec(out, 2)
        out.write(0)
        out.write(1)
        writeShortVec(out, data.size)
        out.write(data)
        return out.toByteArray()
    }

    /**
     * 完整解码交易消息并核对内容。
     *
     * 允许至多两条白名单指令（如 ATA 创建 + SPL 转账组合）；
     * 多条资金指令会导致语义无法唯一核对，直接拒绝。
     */
    fun review(message: ByteArray): SolanaReview {
        val reader = MessageReader(message)
        val versioned = message.isNotEmpty() && message[0].toInt() and 0x80 != 0
        if (versioned) {
            val version = message[0].toInt() and 0x7f
            require(version == 0) { "Solana 仅支持 Versioned v0" }
            reader.readByte()
        }

        val header = reader.readBytes(3)
        require(header[0].toInt() == 1) { "Solana 交易签名数必须为 1" }
        require(header[1].toInt() == 0 && (header[2].toInt() and 0xff) <= 6) {
            "Solana 只读账户布局非法"
        }
        val keyCount = reader.readShortVec()
        require(keyCount in 2..64) { "Solana 账户数量非法" }
        val keys = List(keyCount) { reader.readBytes(32) }
        val blockhash = reader.readBytes(32)
        require(blockhash.any { it != 0.toByte() }) { "Solana 区块哈希不能为零" }

        if (versioned) {
            val lookups = reader.readShortVec()
            require(lookups == 0) { "Solana 含地址查找表，离线无法展开，拒绝签名" }
        }

        val instructionCount = reader.readShortVec()
        require(instructionCount in 1..2) { "Solana 指令数量非法" }
        val instructions = List(instructionCount) { decodeInstruction(reader, keys) }
        require(reader.remaining == 0) { "Solana 交易存在多余数据" }

        val main = instructions.filter { it.kind != "ata_create" }
        require(main.size <= 2) { "Solana 资金指令数量非法" }
        val ataCreated = instructions.count { it.kind == "ata_create" }
        require(ataCreated <= 1) { "Solana ATA 创建指令数量非法" }
        require(main.isNotEmpty() || ataCreated == 1) { "Solana 交易缺少指令" }

        // 纯 ATA 创建（无资金指令）合法：空投或首次收款前建账户。
        if (main.isEmpty()) {
            return SolanaReview(
                feePayer = Base58.encode(keys[0]),
                recentBlockhash = Base58.encode(blockhash),
                feeLamports = FEE_PER_SIGNATURE,
                kind = "ata_create"
            )
        }

        // 质押账户创建：create_account_with_seed + initialize 两条指令组合。
        if (main.size == 2) {
            val create = main.firstOrNull { it.kind == "system_create_account" }
            val initialize = main.firstOrNull { it.kind == "stake_initialize" }
            require(create != null && initialize != null) {
                "Solana 多指令组合未支持，禁止签名"
            }
            return SolanaReview(
                feePayer = Base58.encode(keys[0]),
                recentBlockhash = Base58.encode(blockhash),
                feeLamports = FEE_PER_SIGNATURE,
                kind = "stake_create",
                stakeAccount = Base58.encode(keys[initialize.accountIndices[0]]),
                lamports = create.lamports
            )
        }

        val primary = main.first()
        val feePayer = Base58.encode(keys[0])
        // 签名账户必须参与资金指令，防止签名后资金流向他人。
        require(primary.kind == "ata_create" || primary.accountIndices.contains(0)) {
            "Solana 签名账户未参与资金指令"
        }

        return when (primary.kind) {
            "system_transfer" -> {
                val toKey = keys[primary.accountIndices[1]]
                require(!keys[primary.accountIndices[0]].contentEquals(toKey)) {
                    "发送方与接收方不能相同"
                }
                SolanaReview(
                    feePayer = feePayer,
                    recentBlockhash = Base58.encode(blockhash),
                    feeLamports = FEE_PER_SIGNATURE,
                    kind = "system_transfer",
                    to = Base58.encode(toKey),
                    lamports = primary.lamports
                )
            }
            "spl_transfer" -> SolanaReview(
                feePayer = feePayer,
                recentBlockhash = Base58.encode(blockhash),
                feeLamports = FEE_PER_SIGNATURE,
                kind = "spl_transfer",
                source = Base58.encode(keys[primary.accountIndices[0]]),
                destination = Base58.encode(keys[primary.accountIndices[1]]),
                tokenAmount = primary.lamports
            )
            "spl_transfer_checked" -> SolanaReview(
                feePayer = feePayer,
                recentBlockhash = Base58.encode(blockhash),
                feeLamports = FEE_PER_SIGNATURE,
                kind = "spl_transfer_checked",
                source = Base58.encode(keys[primary.accountIndices[0]]),
                destination = Base58.encode(keys[primary.accountIndices[2]]),
                mint = Base58.encode(keys[primary.accountIndices[1]]),
                tokenAmount = primary.lamports,
                decimals = primary.decimals
            )
            "stake_delegate" -> SolanaReview(
                feePayer = feePayer,
                recentBlockhash = Base58.encode(blockhash),
                feeLamports = FEE_PER_SIGNATURE,
                kind = "stake_delegate",
                stakeAccount = Base58.encode(keys[primary.accountIndices[0]]),
                validator = Base58.encode(keys[primary.accountIndices[1]])
            )
            "stake_deactivate" -> SolanaReview(
                feePayer = feePayer,
                recentBlockhash = Base58.encode(blockhash),
                feeLamports = FEE_PER_SIGNATURE,
                kind = "stake_deactivate",
                stakeAccount = Base58.encode(keys[primary.accountIndices[0]])
            )
            "stake_withdraw" -> SolanaReview(
                feePayer = feePayer,
                recentBlockhash = Base58.encode(blockhash),
                feeLamports = FEE_PER_SIGNATURE,
                kind = "stake_withdraw",
                stakeAccount = Base58.encode(keys[primary.accountIndices[0]]),
                withdrawTo = Base58.encode(keys[primary.accountIndices[1]]),
                lamports = primary.lamports
            )
            else -> throw IllegalArgumentException("Solana 指令未支持")
        }
    }

    /** 构造 SPL Token 转账 legacy 消息；[amount] 为最小单位。 */
    fun buildSplTransferMessage(
        owner: String,
        sourceTokenAccount: String,
        destinationTokenAccount: String,
        amount: Long,
        recentBlockhash: String
    ): ByteArray {
        require(amount > 0) { "Solana SPL 金额必须大于零" }
        val ownerKey = decodeKey(owner, "授权方")
        val sourceKey = decodeKey(sourceTokenAccount, "来源代币账户")
        val destKey = decodeKey(destinationTokenAccount, "目标代币账户")
        val blockhash = decodeKey(recentBlockhash, "区块哈希")
        require(blockhash.any { it != 0.toByte() }) { "Solana 区块哈希不能为零" }
        val data = byteArrayOf(3) + writeU64LeBytes(amount)
        return assembleMessage(
            keys = listOf(ownerKey, sourceKey, destKey, TOKEN_PROGRAM),
            blockhash = blockhash,
            instructions = listOf(InstructionBytes(3, listOf(1, 2, 0), data))
        )
    }

    /** 构造 SPL Token transferChecked legacy 消息；[createDestinationAta] 为真时前置 ATA 幂等创建。 */
    fun buildSplTransferCheckedMessage(
        owner: String,
        sourceTokenAccount: String,
        mint: String,
        destinationTokenAccount: String,
        amount: Long,
        decimals: Int,
        recentBlockhash: String,
        createDestinationAta: Boolean = false
    ): ByteArray {
        require(amount > 0) { "Solana SPL 金额必须大于零" }
        require(decimals in 0..18) { "Solana 精度非法" }
        val ownerKey = decodeKey(owner, "授权方")
        val sourceKey = decodeKey(sourceTokenAccount, "来源代币账户")
        val mintKey = decodeKey(mint, "Mint")
        val destKey = decodeKey(destinationTokenAccount, "目标代币账户")
        val blockhash = decodeKey(recentBlockhash, "区块哈希")
        val data = byteArrayOf(12) + writeU64LeBytes(amount) + byteArrayOf(decimals.toByte())
        if (!createDestinationAta) {
            return assembleMessage(
                keys = listOf(ownerKey, sourceKey, mintKey, destKey, TOKEN_PROGRAM),
                blockhash = blockhash,
                instructions = listOf(InstructionBytes(4, listOf(1, 2, 3, 0), data))
            )
        }
        // 双指令：ATA 创建(payer, ata, wallet, mint, system, token) + transferChecked。
        val keys = listOf(
            ownerKey, sourceKey, destKey, mintKey,
            SYSTEM_PROGRAM, TOKEN_PROGRAM, ATA_PROGRAM
        )
        return assembleMessage(
            keys = keys,
            blockhash = blockhash,
            instructions = listOf(
                InstructionBytes(6, listOf(0, 2, 0, 3, 4, 5), byteArrayOf(1)),
                InstructionBytes(5, listOf(1, 3, 2, 0), data)
            ),
            readonlyUnsigned = 4
        )
    }

    /** 构造 Stake 委托 legacy 消息。 */
    fun buildStakeDelegateMessage(
        authority: String,
        stakeAccount: String,
        validatorVoteAccount: String,
        recentBlockhash: String
    ): ByteArray {
        val authorityKey = decodeKey(authority, "授权方")
        val stakeKey = decodeKey(stakeAccount, "质押账户")
        val voteKey = decodeKey(validatorVoteAccount, "验证人投票账户")
        // Stake Program config 账户（StakeConfig111111...）按字节写入。
        val configKey = ByteArray(32) { 0x77.toByte() }
        val blockhash = decodeKey(recentBlockhash, "区块哈希")
        return assembleMessage(
            keys = listOf(authorityKey, stakeKey, voteKey, configKey, STAKE_PROGRAM),
            blockhash = blockhash,
            instructions = listOf(InstructionBytes(4, listOf(1, 2, 3, 0), byteArrayOf(2)))
        )
    }

    /** 构造 Stake 停用 legacy 消息。 */
    fun buildStakeDeactivateMessage(
        authority: String,
        stakeAccount: String,
        recentBlockhash: String
    ): ByteArray {
        val authorityKey = decodeKey(authority, "授权方")
        val stakeKey = decodeKey(stakeAccount, "质押账户")
        val blockhash = decodeKey(recentBlockhash, "区块哈希")
        return assembleMessage(
            keys = listOf(authorityKey, stakeKey, STAKE_PROGRAM),
            blockhash = blockhash,
            instructions = listOf(InstructionBytes(2, listOf(1, 0), byteArrayOf(3)))
        )
    }

    /** 构造 Stake 提取 legacy 消息。 */
    fun buildStakeWithdrawMessage(
        authority: String,
        stakeAccount: String,
        withdrawTo: String,
        lamports: Long,
        recentBlockhash: String
    ): ByteArray {
        require(lamports > 0) { "Solana 提取金额必须大于零" }
        val authorityKey = decodeKey(authority, "授权方")
        val stakeKey = decodeKey(stakeAccount, "质押账户")
        val destKey = decodeKey(withdrawTo, "提款目标")
        val blockhash = decodeKey(recentBlockhash, "区块哈希")
        val data = byteArrayOf(4) + writeU64LeBytes(lamports)
        return assembleMessage(
            keys = listOf(authorityKey, stakeKey, destKey, STAKE_PROGRAM),
            blockhash = blockhash,
            instructions = listOf(InstructionBytes(3, listOf(1, 2, 0), data))
        )
    }

    /** 由 base 与 seed 派生的质押账户地址（create_account_with_seed）。 */
    fun stakeAccountWithSeed(authority: String, seed: String): String {
        val authorityKey = decodeKey(authority, "授权方")
        val seedBytes = seed.toByteArray(Charsets.UTF_8)
        require(seedBytes.size in 1..32) { "Solana seed 长度非法" }
        val derived = org.gapvault.core.chain.Hashes.sha256(
            authorityKey + seedBytes + STAKE_PROGRAM
        )
        return Base58.encode(derived)
    }

    /**
     * 构造质押账户创建 + 初始化消息。
     *
     * 使用 create_account_with_seed（无需新账户私钥）：
     * 派生地址 = sha256(base || seed || stake_program)，随后 initialize 激活。
     */
    fun buildStakeCreateMessage(
        authority: String,
        seed: String,
        lamports: Long,
        recentBlockhash: String
    ): ByteArray {
        require(lamports in 1..MAX_SAFE_LAMPORTS) { "Solana 金额非法" }
        val seedBytes = seed.toByteArray(Charsets.UTF_8)
        require(seedBytes.size in 1..32) { "Solana seed 长度非法" }
        val authorityKey = decodeKey(authority, "授权方")
        val blockhash = decodeKey(recentBlockhash, "区块哈希")
        require(blockhash.any { it != 0.toByte() }) { "Solana 区块哈希不能为零" }
        val newAccount = org.gapvault.core.chain.Hashes.sha256(
            authorityKey + seedBytes + STAKE_PROGRAM
        )
        val data = ByteArray(4 + 32 + 8 + seedBytes.size + 8 + 8 + 32)
        var position = 0
        data[0] = 3
        position = 4
        authorityKey.copyInto(data, position)
        position += 32
        writeU64Le(data, position, seedBytes.size.toLong())
        position += 8
        seedBytes.copyInto(data, position)
        position += seedBytes.size
        writeU64Le(data, position, lamports)
        position += 8
        writeU64Le(data, position, STAKE_ACCOUNT_SPACE)
        position += 8
        STAKE_PROGRAM.copyInto(data, position)
        val keys = listOf(
            authorityKey, newAccount, STAKE_PROGRAM, SYSTEM_PROGRAM, RENT_SYSVAR
        )
        return assembleMessage(
            keys = keys,
            blockhash = blockhash,
            instructions = listOf(
                InstructionBytes(3, listOf(0, 1, 0), data),
                InstructionBytes(2, listOf(1, 4), byteArrayOf(0))
            ),
            readonlyUnsigned = 3
        )
    }

    private data class InstructionBytes(
        val programIndex: Int,
        val accountIndices: List<Int>,
        val data: ByteArray
    )

    private fun assembleMessage(
        keys: List<ByteArray>,
        blockhash: ByteArray,
        instructions: List<InstructionBytes>,
        readonlyUnsigned: Int = 1
    ): ByteArray {
        require(readonlyUnsigned in 0..6) { "Solana 只读账户数量非法" }
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(1, 0, readonlyUnsigned.toByte()))
        writeShortVec(out, keys.size)
        keys.forEach { out.write(it) }
        out.write(blockhash)
        writeShortVec(out, instructions.size)
        instructions.forEach { instruction ->
            out.write(instruction.programIndex)
            writeShortVec(out, instruction.accountIndices.size)
            instruction.accountIndices.forEach { out.write(it) }
            writeShortVec(out, instruction.data.size)
            out.write(instruction.data)
        }
        return out.toByteArray()
    }

    private fun writeU64LeBytes(value: Long): ByteArray =
        ByteArray(8).also { writeU64Le(it, 0, value) }

    /** 对消息签名并返回 Base64 交易。 */
    fun sign(message: ByteArray, seed: ByteArray): String {
        val signature = Ed25519Key.fromSeed(seed).use { it.sign(message) }
        val out = ByteArrayOutputStream()
        writeShortVec(out, 1)
        out.write(signature)
        out.write(message)
        return Base64Codec.encode(out.toByteArray())
    }

    /** 解码 Base64 交易消息，供冷端核对。 */
    fun decodeMessage(base64: String): ByteArray {
        val message = Base64Codec.decode(base64)
        require(message.size in 100..1232) { "Solana 交易长度非法" }
        return message
    }

    /** 已签名交易的签名值（Base58），即 Solana 交易签名。 */
    fun transactionSignature(signedBase64: String): String {
        val reader = MessageReader(Base64Codec.decode(signedBase64))
        val count = reader.readShortVec()
        require(count >= 1 && count <= 8) { "Solana 签名数量非法" }
        return Base58.encode(reader.readBytes(64))
    }

    /** 根据交易消息计算签名账户地址。 */
    fun feePayer(message: ByteArray): String = review(message).feePayer

    private data class DecodedInstruction(
        val kind: String,
        val accountIndices: List<Int>,
        val lamports: Long = 0,
        val decimals: Int = -1
    )

    private fun decodeInstruction(reader: MessageReader, keys: List<ByteArray>): DecodedInstruction {
        val programIndex = reader.readByte()
        val accountCount = reader.readShortVec()
        require(accountCount in 1..16) { "Solana 指令账户数量非法" }
        val accountIndices = List(accountCount) {
            val index = reader.readByte()
            require(index in keys.indices) { "Solana 账户索引越界" }
            index
        }
        val dataLength = reader.readShortVec()
        require(dataLength in 1..1232) { "Solana 指令数据长度非法" }
        val data = reader.readBytes(dataLength)

        return when {
            programMatches(keys, programIndex, SYSTEM_PROGRAM) ->
                decodeSystem(data, accountIndices)
            programMatches(keys, programIndex, TOKEN_PROGRAM) ->
                decodeToken(data, accountIndices)
            programMatches(keys, programIndex, ATA_PROGRAM) ->
                decodeAta(data, accountIndices)
            programMatches(keys, programIndex, STAKE_PROGRAM) ->
                decodeStake(data, accountIndices)
            else -> throw IllegalArgumentException("Solana 程序未支持，禁止签名")
        }
    }

    /** System Program：transfer(2) 与 create_account_with_seed(3)（仅限质押账户）。 */
    private fun decodeSystem(data: ByteArray, accounts: List<Int>): DecodedInstruction {
        when (readU32Le(data, 0)) {
            2L -> {
                require(data.size == 12) { "Solana System 指令非原生转账" }
                require(accounts.size == 2 && accounts[0] == 0) { "Solana 转账发送方必须是签名者" }
                val lamports = readU64Le(data, 4)
                require(lamports > 0 && lamports <= MAX_SAFE_LAMPORTS) { "Solana 金额非法" }
                return DecodedInstruction("system_transfer", accounts, lamports = lamports)
            }
            3L -> {
                require(data.size >= 4 + 32 + 8 + 8 + 8 + 32) { "Solana 创建账户数据非法" }
                var position = 4 + 32 // 跳过 base
                val seedLength = readU64Le(data, position).toInt()
                position += 8
                require(seedLength in 0..32 && position + seedLength <= data.size) {
                    "Solana seed 长度非法"
                }
                position += seedLength
                val lamports = readU64Le(data, position)
                position += 8
                val space = readU64Le(data, position)
                position += 8
                val owner = data.copyOfRange(position, position + 32)
                require(owner.contentEquals(STAKE_PROGRAM)) { "Solana 仅支持创建质押账户" }
                require(space in 0..512) { "Solana 账户空间非法" }
                require(lamports > 0 && lamports <= MAX_SAFE_LAMPORTS) { "Solana 金额非法" }
                require(accounts.size == 3 && accounts[0] == 0) {
                    "Solana 创建账户的付款方必须是签名者"
                }
                return DecodedInstruction("system_create_account", accounts, lamports = lamports)
            }
            else -> throw IllegalArgumentException("Solana System 指令未支持，禁止签名")
        }
    }

    /** Token Program：仅单签 transfer(3) 与 transferChecked(12)。 */
    private fun decodeToken(data: ByteArray, accounts: List<Int>): DecodedInstruction {
        when (data[0].toInt() and 0xff) {
            3 -> {
                // 多签 transfer 带 max_signers / signers 字节，长度 13。
                require(data.size == 9) { "Solana SPL 多签转账不支持" }
                require(accounts.size == 3 && accounts[2] == 0) { "Solana SPL 转账授权方必须是签名者" }
                val amount = readU64Le(data, 1)
                require(amount > 0) { "Solana SPL 金额必须大于零" }
                return DecodedInstruction("spl_transfer", accounts, lamports = amount)
            }
            12 -> {
                require(data.size == 10) { "Solana transferChecked 数据长度非法" }
                require(accounts.size == 4 && accounts[3] == 0) { "Solana transferChecked 授权方必须是签名者" }
                val amount = readU64Le(data, 1)
                val decimals = data[9].toInt() and 0xff
                require(amount > 0 && decimals <= 18) { "Solana transferChecked 参数非法" }
                return DecodedInstruction(
                    "spl_transfer_checked",
                    accounts,
                    lamports = amount,
                    decimals = decimals
                )
            }
            else -> throw IllegalArgumentException("Solana Token 指令未支持，禁止签名")
        }
    }

    /** ATA Program：仅幂等创建（data 首字节 1）；payer 必须为签名者。 */
    private fun decodeAta(data: ByteArray, accounts: List<Int>): DecodedInstruction {
        require(data.size == 1 && (data[0].toInt() and 0xff) == 1) {
            "Solana ATA 指令仅支持幂等创建"
        }
        require(accounts.size in 6..7) { "Solana ATA 创建账户布局非法" }
        require(accounts[0] == 0) { "Solana ATA 创建付款方必须是签名者" }
        return DecodedInstruction("ata_create", accounts)
    }

    /** Stake Program：仅 Delegate(2)、Deactivate(3)、Withdraw(4)。 */
    private fun decodeStake(data: ByteArray, accounts: List<Int>): DecodedInstruction {
        when (data[0].toInt() and 0xff) {
            0 -> {
                require(data.size == 1) { "Solana 初始化指令数据长度非法" }
                require(accounts.size == 2) { "Solana 初始化账户布局非法" }
                return DecodedInstruction("stake_initialize", accounts)
            }
            2 -> {
                require(data.size == 1) { "Solana 委托指令数据长度非法" }
                require(accounts.size == 4 && accounts[3] == 0) { "Solana 委托授权方必须是签名者" }
                return DecodedInstruction("stake_delegate", accounts)
            }
            3 -> {
                require(data.size == 1) { "Solana 停用指令数据长度非法" }
                require(accounts.size == 2 && accounts[1] == 0) { "Solana 停用授权方必须是签名者" }
                return DecodedInstruction("stake_deactivate", accounts)
            }
            4 -> {
                require(data.size == 9) { "Solana 提取指令数据长度非法" }
                require(accounts.size == 3 && accounts[2] == 0) { "Solana 提取授权方必须是签名者" }
                val lamports = readU64Le(data, 1)
                require(lamports >= 0) { "Solana 提取金额非法" }
                return DecodedInstruction("stake_withdraw", accounts, lamports = lamports)
            }
            else -> throw IllegalArgumentException("Solana Stake 指令未支持，禁止签名")
        }
    }

    private fun decodeKey(text: String, label: String): ByteArray {
        val bytes = runCatching { Base58.decode(text.trim()) }.getOrElse {
            throw IllegalArgumentException("$label 地址编码非法")
        }
        require(bytes.size == 32) { "$label 地址必须为 32 字节" }
        return bytes
    }

    private fun writeShortVec(out: ByteArrayOutputStream, value: Int) {
        var remaining = value
        while (remaining >= 0x80) {
            out.write((remaining and 0x7f) or 0x80)
            remaining = remaining ushr 7
        }
        out.write(remaining)
    }

    private fun readU32Le(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (index in 3 downTo 0) {
            value = (value shl 8) or (data[offset + index].toLong() and 0xff)
        }
        return value
    }

    private fun readU64Le(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (index in 7 downTo 0) {
            val byte = data[offset + index].toLong() and 0xff
            require(index < 7 || byte <= 0x7f) { "Solana 金额超出范围" }
            value = (value shl 8) or byte
        }
        return value
    }

    private fun writeU64Le(data: ByteArray, offset: Int, value: Long) {
        for (index in 0 until 8) {
            data[offset + index] = ((value ushr (index * 8)) and 0xff).toByte()
        }
    }

    private const val MAX_SAFE_LAMPORTS = 1_000_000_000_000_000_000L

    private class MessageReader(private val data: ByteArray) {

        private var position = 0

        val remaining: Int
            get() = data.size - position

        fun readByte(): Int {
            require(position < data.size) { "Solana 交易数据截断" }
            return data[position++].toInt() and 0xff
        }

        fun readBytes(size: Int): ByteArray {
            require(size >= 0 && position + size <= data.size) { "Solana 交易数据截断" }
            return data.copyOfRange(position, position + size).also { position += size }
        }

        fun readShortVec(): Int {
            var value = 0
            var shift = 0
            while (true) {
                require(shift <= 21) { "Solana 长度前缀过长" }
                val byte = readByte()
                value = value or ((byte and 0x7f) shl shift)
                if (byte and 0x80 == 0) return value
                shift += 7
            }
        }
    }
}

/** System Program 地址常量，供观察端展示。 */
val SOLANA_SYSTEM_PROGRAM: String
    get() = "11111111111111111111111111111111"
