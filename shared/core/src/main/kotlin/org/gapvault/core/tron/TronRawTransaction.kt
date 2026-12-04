package org.gapvault.core.tron

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Hashes
import org.gapvault.core.dapp.DappDecodeException

/**
 * TRON `raw_data_hex` 最小 protobuf 解码与展示一致性校验。
 *
 * 支持转账、合约调用、Stake 2.0 质押与资源代理、SR 投票、账户权限更新；
 * 字段与原始 JSON 不一致、出现未知字段或未知合约类型时拒绝签名，
 * 避免展示内容与签名字节分离。
 */
object TronRawTransaction {

    /** java-tron ContractType 枚举编号。 */
    internal const val TYPE_TRANSFER = 1
    internal const val TYPE_WITHDRAW_BALANCE = 13
    internal const val TYPE_VOTE_WITNESS = 4
    internal const val TYPE_FREEZE_V2 = 54
    internal const val TYPE_UNFREEZE_V2 = 55
    internal const val TYPE_WITHDRAW_EXPIRE = 56
    internal const val TYPE_DELEGATE = 57
    internal const val TYPE_UNDELEGATE = 58
    internal const val TYPE_CANCEL_ALL_UNFREEZE = 59
    internal const val TYPE_PERMISSION_UPDATE = 46
    internal const val TYPE_TRIGGER = 31

    internal val CONTRACT_NAMES = mapOf(
        TYPE_TRANSFER to "TransferContract",
        TYPE_WITHDRAW_BALANCE to "WithdrawBalanceContract",
        TYPE_VOTE_WITNESS to "VoteWitnessContract",
        TYPE_FREEZE_V2 to "FreezeBalanceV2Contract",
        TYPE_UNFREEZE_V2 to "UnfreezeBalanceV2Contract",
        TYPE_WITHDRAW_EXPIRE to "WithdrawExpireUnfreezeContract",
        TYPE_DELEGATE to "DelegateResourceContract",
        TYPE_UNDELEGATE to "UnDelegateResourceContract",
        TYPE_CANCEL_ALL_UNFREEZE to "CancelAllUnfreezeV2Contract",
        TYPE_PERMISSION_UPDATE to "AccountPermissionUpdateContract",
        TYPE_TRIGGER to "TriggerSmartContract"
    )

    /** 支持的合约类型名集合；展示层 signable 判定与签名层保持一致。 */
    internal val SUPPORTED_TYPE_NAMES: Set<String> = CONTRACT_NAMES.values.toSet()

    internal fun contractName(type: Int): String = CONTRACT_NAMES[type] ?: "类型 $type"

    internal fun isSupported(type: Int): Boolean = CONTRACT_NAMES.containsKey(type)

    /** ResourceCode：0 带宽、1 能量、2 Tron Power。 */
    internal fun resourceName(resource: Int): String = when (resource) {
        0 -> "BANDWIDTH"
        1 -> "ENERGY"
        2 -> "TRON_POWER"
        else -> "未知资源 $resource"
    }

    data class VoteEntry(val address: String, val count: Long)

    data class PermissionEntry(
        val typeName: String,
        val id: Int,
        val name: String,
        val threshold: Long,
        val parentId: Int,
        val operationsHex: String,
        val keys: List<VoteEntry>
    )

    /** 权限变更交易的签名前核对数据。 */
    data class PermissionReview(
        val ownerThreshold: Long,
        val ownerKeys: List<VoteEntry>,
        val actives: List<PermissionEntry>
    )

    internal data class Raw(
        val type: Int,
        val ownerAddress: String,
        val toAddress: String,
        val amount: Long,
        val data: String,
        val callValue: Long,
        val resource: Int,
        val lock: Boolean,
        val lockPeriod: Long,
        val votes: List<VoteEntry>,
        val support: Boolean,
        val ownerPermission: PermissionEntry?,
        val witnessPermission: PermissionEntry?,
        val activePermissions: List<PermissionEntry>,
        val expiration: Long,
        val timestamp: Long,
        val feeLimit: Long,
        val refBlockBytes: String,
        val refBlockHash: String,
        val refBlockNum: Long
    )

    fun verify(raw: ByteArray, rawData: JsonObject) {
        val parsed = parse(raw)
        val contracts = rawData.getAsJsonArray("contract")
            ?: throw DappDecodeException("TRON 合约调用缺失")
        if (contracts.size() != 1) throw DappDecodeException("TRON 仅支持单合约交易")
        val contract = contracts[0].asJsonObject
        val typeName = contract.get("type")?.asString.orEmpty()
        val expectedType = CONTRACT_NAMES[parsed.type]
            ?: throw DappDecodeException("TRON 合约类型 ${parsed.type} 未解码，禁止签名")
        if (typeName.isNotBlank() && typeName != expectedType) {
            throw DappDecodeException("TRON 展示类型与原始数据不一致")
        }
        val value = contract.getAsJsonObject("parameter")?.getAsJsonObject("value")
            ?: throw DappDecodeException("TRON 合约参数缺失")
        requireHex("owner_address", value.get("owner_address")?.asString, parsed.ownerAddress)
        when (parsed.type) {
            TYPE_TRANSFER -> {
                requireHex("to_address", value.get("to_address")?.asString, parsed.toAddress)
                requireNumber("amount", value.get("amount")?.asString, parsed.amount)
            }
            TYPE_TRIGGER -> {
                requireHex(
                    "contract_address",
                    value.get("contract_address")?.asString,
                    parsed.toAddress
                )
                requireHex("data", value.get("data")?.asString, parsed.data)
                requireNumber("call_value", value.get("call_value")?.asString, parsed.callValue)
            }
            TYPE_FREEZE_V2 -> {
                requireNumber("frozen_balance", value.get("frozen_balance")?.asString, parsed.amount)
                compareResource("resource", value.get("resource")?.asString, parsed.resource)
            }
            TYPE_UNFREEZE_V2 -> {
                requireNumber(
                    "unfreeze_balance",
                    value.get("unfreeze_balance")?.asString,
                    parsed.amount
                )
                compareResource("resource", value.get("resource")?.asString, parsed.resource)
            }
            TYPE_WITHDRAW_EXPIRE, TYPE_CANCEL_ALL_UNFREEZE, TYPE_WITHDRAW_BALANCE -> Unit
            TYPE_DELEGATE -> {
                requireHex(
                    "receiver_address",
                    value.get("receiver_address")?.asString,
                    parsed.toAddress
                )
                requireNumber("balance", value.get("balance")?.asString, parsed.amount)
                compareResource("resource", value.get("resource")?.asString, parsed.resource)
                compareQuantity("lock_period", value.get("lock_period")?.asString, parsed.lockPeriod)
            }
            TYPE_UNDELEGATE -> {
                requireHex(
                    "receiver_address",
                    value.get("receiver_address")?.asString,
                    parsed.toAddress
                )
                requireNumber("balance", value.get("balance")?.asString, parsed.amount)
                compareResource("resource", value.get("resource")?.asString, parsed.resource)
            }
            TYPE_VOTE_WITNESS -> {
                requireVotes(value.get("votes")?.asJsonArray, parsed.votes)
                compareBoolean("support", value.get("support")?.asString, parsed.support)
            }
            TYPE_PERMISSION_UPDATE -> {
                requirePermission("owner", value.get("owner")?.asJsonObject, parsed.ownerPermission)
                comparePermission(
                    "witness",
                    value.get("witness")?.asJsonObject,
                    parsed.witnessPermission
                )
                requireActives(value.get("actives")?.asJsonArray, parsed.activePermissions)
            }
        }
        compareQuantity("expiration", rawData.get("expiration")?.asString, parsed.expiration)
        compareQuantity("timestamp", rawData.get("timestamp")?.asString, parsed.timestamp)
        requireQuantityIfNonZero("fee_limit", rawData.get("fee_limit")?.asString, parsed.feeLimit)
        compareHex("ref_block_bytes", rawData.get("ref_block_bytes")?.asString, parsed.refBlockBytes)
        compareHex("ref_block_hash", rawData.get("ref_block_hash")?.asString, parsed.refBlockHash)
        compareQuantity(
            "ref_block_num",
            rawData.get("ref_block_num")?.asString,
            parsed.refBlockNum
        )
    }

    private fun requireVotes(shown: JsonArray?, actual: List<VoteEntry>) {
        if (shown == null) throw DappDecodeException("TRON votes 缺失")
        if (shown.size() != actual.size) {
            throw DappDecodeException("TRON 投票数量与原始数据不一致")
        }
        actual.forEachIndexed { index, entry ->
            val item = shown[index].takeIf { it.isJsonObject }?.asJsonObject
                ?: throw DappDecodeException("TRON 投票条目格式非法")
            requireHex(
                "votes[$index].vote_address",
                item.get("vote_address")?.asString,
                entry.address
            )
            requireNumber(
                "votes[$index].vote_count",
                item.get("vote_count")?.asString,
                entry.count
            )
        }
    }

    private fun requireActives(shown: JsonArray?, actual: List<PermissionEntry>) {
        if (shown == null) throw DappDecodeException("TRON actives 缺失")
        if (shown.size() != actual.size) {
            throw DappDecodeException("TRON active 权限数量与原始数据不一致")
        }
        actual.forEachIndexed { index, entry ->
            val item = shown[index].takeIf { it.isJsonObject }?.asJsonObject
                ?: throw DappDecodeException("TRON 权限条目格式非法")
            comparePermission("actives[$index]", item, entry)
        }
    }

    /** owner 权限必须在展示中完整出现；缺失即拒绝。 */
    private fun requirePermission(
        label: String,
        shown: JsonObject?,
        actual: PermissionEntry?
    ) {
        if (actual == null) {
            if (shown != null) throw DappDecodeException("TRON $label 与原始数据不一致")
            return
        }
        if (shown == null) throw DappDecodeException("TRON $label 权限缺失，禁止签名")
        comparePermission(label, shown, actual)
    }

    /** witness 权限可缺省；出现时逐字段比对。 */
    private fun comparePermission(
        label: String,
        shown: JsonObject?,
        actual: PermissionEntry?
    ) {
        if (actual == null) {
            if (shown != null && shown.entrySet().isNotEmpty()) {
                throw DappDecodeException("TRON $label 与原始数据不一致")
            }
            return
        }
        if (shown == null) throw DappDecodeException("TRON $label 与原始数据不一致")
        compareQuantity("$label.threshold", shown.get("threshold")?.asString, actual.threshold)
        val keys = shown.get("keys")?.asJsonArray
            ?: throw DappDecodeException("TRON $label.keys 缺失")
        if (keys.size() != actual.keys.size) {
            throw DappDecodeException("TRON $label.keys 数量与原始数据不一致")
        }
        actual.keys.forEachIndexed { index, key ->
            val item = keys[index].takeIf { it.isJsonObject }?.asJsonObject
                ?: throw DappDecodeException("TRON 权限密钥格式非法")
            requireHex("$label.keys[$index].address", item.get("address")?.asString, key.address)
            requireNumber("$label.keys[$index].weight", item.get("weight")?.asString, key.count)
        }
        // 操作位图决定 active 权限可执行哪些合约，必须与原始字节一致。
        val shownOperations = shown.get("operations")?.asString
            ?.removePrefix("0x")?.removePrefix("0X")?.lowercase()
            .orEmpty()
        if (shownOperations != actual.operationsHex.lowercase()) {
            throw DappDecodeException("TRON $label.operations 与原始数据不一致")
        }
    }

    private fun requireNumber(label: String, shown: String?, actual: Long) {
        if (shown.isNullOrBlank()) throw DappDecodeException("TRON $label 缺失")
        if (shown.trim().toLongOrNull() != actual) {
            throw DappDecodeException("TRON $label 与原始数据不一致")
        }
    }

    private fun compareQuantity(label: String, shown: String?, actual: Long) {
        if (shown.isNullOrBlank()) return
        val value = shown.trim().toLongOrNull()
            ?: throw DappDecodeException("TRON $label 格式非法")
        if (value != actual) {
            throw DappDecodeException("TRON $label 与原始数据不一致")
        }
    }

    private fun compareBoolean(label: String, shown: String?, actual: Boolean) {
        if (shown.isNullOrBlank()) return
        val value = shown.trim().toBooleanStrictOrNull()
            ?: throw DappDecodeException("TRON $label 格式非法")
        if (value != actual) {
            throw DappDecodeException("TRON $label 与原始数据不一致")
        }
    }

    private fun compareResource(label: String, shown: String?, actual: Int) {
        if (shown.isNullOrBlank()) return
        if (shown.trim().uppercase() != resourceName(actual)) {
            throw DappDecodeException("TRON $label 与原始数据不一致")
        }
    }

    /** fee_limit 非零时必须展示，防止隐藏最高费用上限。 */
    private fun requireQuantityIfNonZero(label: String, shown: String?, actual: Long) {
        if (actual != 0L && shown.isNullOrBlank()) {
            throw DappDecodeException("TRON $label 缺失")
        }
        compareQuantity(label, shown, actual)
    }

    private fun compareHex(label: String, shown: String?, actual: String) {
        if (shown.isNullOrBlank()) return
        if (normalizeHex(shown) != actual) {
            throw DappDecodeException("TRON $label 与原始数据不一致")
        }
    }

    private fun requireHex(label: String, shown: String?, actual: String) {
        if (shown.isNullOrBlank()) throw DappDecodeException("TRON $label 缺失")
        if (normalizeHex(shown) != actual) {
            throw DappDecodeException("TRON $label 与原始数据不一致")
        }
    }

    private fun normalizeHex(value: String): String {
        val text = value.trim()
        if (text.startsWith("T") && text.length == 34) {
            return Hashes.bytesToHex(Base58.decodeCheck(text))
        }
        return text.removePrefix("0x").removePrefix("0X").lowercase()
    }

    /**
     * 重写 raw_data 的 expiration（field 8），其余字段字节保持不变。
     * 节点默认有效期约 60 秒，扫码往返不足；延长后需同步重算 txID。
     */
    fun rewriteExpiration(raw: ByteArray, expiration: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream(raw.size + 8)
        var index = 0
        var replaced = false
        while (index < raw.size) {
            val fieldStart = index
            var tag = 0L
            var shift = 0
            while (true) {
                if (index >= raw.size) throw DappDecodeException("TRON raw_data 截断")
                val byte = raw[index++].toInt() and 0xFF
                tag = tag or ((byte and 0x7F).toLong() shl shift)
                if (byte and 0x80 == 0) break
                shift += 7
                if (shift > 63) throw DappDecodeException("TRON raw_data 标签非法")
            }
            val field = (tag ushr 3).toInt()
            when (tag and 0x7L) {
                0L -> {
                    while (true) {
                        if (index >= raw.size) throw DappDecodeException("TRON raw_data 截断")
                        if (raw[index++].toInt() and 0x80 == 0) break
                    }
                }
                1L -> index += 8
                2L -> {
                    var length = 0L
                    var lengthShift = 0
                    while (true) {
                        if (index >= raw.size) throw DappDecodeException("TRON raw_data 截断")
                        val byte = raw[index++].toInt() and 0xFF
                        length = length or ((byte and 0x7F).toLong() shl lengthShift)
                        if (byte and 0x80 == 0) break
                        lengthShift += 7
                        if (lengthShift > 63) throw DappDecodeException("TRON raw_data 长度非法")
                    }
                    index += length.toInt()
                }
                5L -> index += 4
                else -> throw DappDecodeException("TRON raw_data 字段类型非法")
            }
            if (index > raw.size) throw DappDecodeException("TRON raw_data 截断")
            if (field == 8 && (tag and 0x7L) == 0L) {
                out.write(0x40)
                writeVarint(out, expiration)
                replaced = true
            } else {
                out.write(raw, fieldStart, index - fieldStart)
            }
        }
        if (!replaced) {
            out.write(0x40)
            writeVarint(out, expiration)
        }
        return out.toByteArray()
    }

    private fun writeVarint(out: java.io.ByteArrayOutputStream, value: Long) {
        var current = value
        while (true) {
            val byte = (current and 0x7F).toInt()
            current = current ushr 7
            if (current == 0L) {
                out.write(byte)
                return
            }
            out.write(byte or 0x80)
        }
    }

    /**
     * 读取权限变更交易的新权限结构；非权限变更返回 null。
     *
     * 缺少 owner 权限时直接拒绝，避免签名后账户失控。
     */
    fun permissionReview(raw: ByteArray): PermissionReview? {
        val parsed = parse(raw)
        if (parsed.type != TYPE_PERMISSION_UPDATE) return null
        val owner = parsed.ownerPermission
            ?: throw DappDecodeException("TRON 权限变更缺少 owner 权限，禁止签名")
        if (owner.keys.isEmpty()) throw DappDecodeException("TRON owner 权限缺少密钥，禁止签名")
        return PermissionReview(owner.threshold, owner.keys, parsed.activePermissions)
    }

    internal fun parse(raw: ByteArray): Raw {
        val reader = ProtoReader(raw)
        var type = 0
        var owner = ""
        var to = ""
        var amount = 0L
        var data = ""
        var callValue = 0L
        var resource = 0
        var lock = false
        var lockPeriod = 0L
        val votes = ArrayList<VoteEntry>()
        var support = false
        var ownerPermission: PermissionEntry? = null
        var witnessPermission: PermissionEntry? = null
        val activePermissions = ArrayList<PermissionEntry>()
        var expiration = 0L
        var timestamp = 0L
        var feeLimit = 0L
        var refBytes = ""
        var refHash = ""
        var refNum = 0L
        var contracts = 0
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> refBytes = Hashes.bytesToHex(reader.readBytes())
                2 -> refNum = reader.readVarint()
                4 -> refHash = Hashes.bytesToHex(reader.readBytes())
                8 -> expiration = reader.readVarint()
                11 -> {
                    contracts++
                    val contract = parseContract(reader.readBytes())
                    type = contract.type
                    owner = contract.owner
                    to = contract.to
                    amount = contract.amount
                    data = contract.data
                    callValue = contract.callValue
                    resource = contract.resource
                    lock = contract.lock
                    lockPeriod = contract.lockPeriod
                    votes.clear()
                    votes.addAll(contract.votes)
                    support = contract.support
                    ownerPermission = contract.ownerPermission
                    witnessPermission = contract.witnessPermission
                    activePermissions.clear()
                    activePermissions.addAll(contract.activePermissions)
                }
                14 -> timestamp = reader.readVarint()
                18 -> feeLimit = reader.readVarint()
                else -> throw DappDecodeException("TRON 原始数据含未知字段 ${tag.first}")
            }
        }
        if (contracts != 1) throw DappDecodeException("TRON 仅支持单合约交易")
        if (!isSupported(type)) {
            throw DappDecodeException("TRON 合约类型 $type 未解码，禁止签名")
        }
        return Raw(
            type = type,
            ownerAddress = owner,
            toAddress = to,
            amount = amount,
            data = data,
            callValue = callValue,
            resource = resource,
            lock = lock,
            lockPeriod = lockPeriod,
            votes = votes,
            support = support,
            ownerPermission = ownerPermission,
            witnessPermission = witnessPermission,
            activePermissions = activePermissions,
            expiration = expiration,
            timestamp = timestamp,
            feeLimit = feeLimit,
            refBlockBytes = refBytes,
            refBlockHash = refHash,
            refBlockNum = refNum
        )
    }

    private data class ContractFields(
        val type: Int,
        val owner: String,
        val to: String,
        val amount: Long,
        val data: String,
        val callValue: Long,
        val resource: Int,
        val lock: Boolean,
        val lockPeriod: Long,
        val votes: List<VoteEntry>,
        val support: Boolean,
        val ownerPermission: PermissionEntry?,
        val witnessPermission: PermissionEntry?,
        val activePermissions: List<PermissionEntry>
    )

    private fun emptyFields(type: Int) = ContractFields(
        type, "", "", 0, "", 0, 0, false, 0, emptyList(), false, null, null, emptyList()
    )

    private fun parseContract(bytes: ByteArray): ContractFields {
        val reader = ProtoReader(bytes)
        var type = 0
        var parameter: ByteArray? = null
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> type = reader.readVarint().toInt()
                2 -> parameter = reader.readBytes()
                else -> throw DappDecodeException("TRON 合约含未知字段 ${tag.first}")
            }
        }
        val any = parameter ?: throw DappDecodeException("TRON 合约参数缺失")
        val payload = parseAny(any)
        return when (type) {
            TYPE_TRANSFER -> parseTransfer(payload)
            TYPE_TRIGGER -> parseTrigger(payload)
            TYPE_FREEZE_V2 -> parseFreezeV2(payload, type)
            TYPE_UNFREEZE_V2 -> parseUnfreezeV2(payload, type)
            TYPE_WITHDRAW_EXPIRE -> parseOwnerOnly(payload, type)
            TYPE_WITHDRAW_BALANCE -> parseOwnerOnly(payload, type)
            TYPE_CANCEL_ALL_UNFREEZE -> parseOwnerOnly(payload, type)
            TYPE_DELEGATE -> parseDelegate(payload, type, withLock = true)
            TYPE_UNDELEGATE -> parseDelegate(payload, type, withLock = false)
            TYPE_VOTE_WITNESS -> parseVoteWitness(payload)
            TYPE_PERMISSION_UPDATE -> parsePermissionUpdate(payload)
            else -> throw DappDecodeException("TRON 合约类型 $type 未解码，禁止签名")
        }.copy(type = type)
    }

    private fun parseAny(bytes: ByteArray): ByteArray {
        val reader = ProtoReader(bytes)
        var value: ByteArray? = null
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> reader.skip(tag.second)
                2 -> value = reader.readBytes()
                else -> throw DappDecodeException("TRON 参数含未知字段 ${tag.first}")
            }
        }
        return value ?: throw DappDecodeException("TRON 合约负载缺失")
    }

    private fun parseTransfer(bytes: ByteArray): ContractFields {
        val reader = ProtoReader(bytes)
        var owner = ""
        var to = ""
        var amount = 0L
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> owner = Hashes.bytesToHex(reader.readBytes())
                2 -> to = Hashes.bytesToHex(reader.readBytes())
                3 -> amount = reader.readVarint()
                else -> throw DappDecodeException("TRON 转账含未知字段 ${tag.first}")
            }
        }
        return emptyFields(TYPE_TRANSFER).copy(owner = owner, to = to, amount = amount)
    }

    private fun parseTrigger(bytes: ByteArray): ContractFields {
        val reader = ProtoReader(bytes)
        var owner = ""
        var contract = ""
        var callValue = 0L
        var data = ""
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> owner = Hashes.bytesToHex(reader.readBytes())
                2 -> contract = Hashes.bytesToHex(reader.readBytes())
                3 -> callValue = reader.readVarint()
                4 -> data = Hashes.bytesToHex(reader.readBytes())
                5, 6 -> throw DappDecodeException("TRON TRC-10 代币调用暂不支持")
                else -> throw DappDecodeException("TRON 合约调用含未知字段 ${tag.first}")
            }
        }
        return emptyFields(TYPE_TRIGGER).copy(
            owner = owner,
            to = contract,
            data = data,
            callValue = callValue
        )
    }

    /** FreezeBalanceV2 / UnfreezeBalanceV2：owner(1)、balance(2)、resource(3)。 */
    private fun parseStakeV2(bytes: ByteArray, type: Int): ContractFields {
        val reader = ProtoReader(bytes)
        var owner = ""
        var balance = 0L
        var resource = 0
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> owner = Hashes.bytesToHex(reader.readBytes())
                2 -> balance = reader.readVarint()
                3 -> resource = reader.readVarint().toInt()
                else -> throw DappDecodeException("TRON ${contractName(type)} 含未知字段 ${tag.first}")
            }
        }
        return emptyFields(type).copy(owner = owner, amount = balance, resource = resource)
    }

    private fun parseFreezeV2(bytes: ByteArray, type: Int): ContractFields =
        parseStakeV2(bytes, type)

    private fun parseUnfreezeV2(bytes: ByteArray, type: Int): ContractFields =
        parseStakeV2(bytes, type)

    private fun parseOwnerOnly(bytes: ByteArray, type: Int): ContractFields {
        val reader = ProtoReader(bytes)
        var owner = ""
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> owner = Hashes.bytesToHex(reader.readBytes())
                else -> throw DappDecodeException("TRON ${contractName(type)} 含未知字段 ${tag.first}")
            }
        }
        return emptyFields(type).copy(owner = owner)
    }

    /** DelegateResource / UnDelegateResource：owner(1)、resource(2)、balance(3)、receiver(4)。 */
    private fun parseDelegate(bytes: ByteArray, type: Int, withLock: Boolean): ContractFields {
        val reader = ProtoReader(bytes)
        var owner = ""
        var resource = 0
        var balance = 0L
        var receiver = ""
        var lock = false
        var lockPeriod = 0L
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> owner = Hashes.bytesToHex(reader.readBytes())
                2 -> resource = reader.readVarint().toInt()
                3 -> balance = reader.readVarint()
                4 -> receiver = Hashes.bytesToHex(reader.readBytes())
                5 -> lock = reader.readVarint() != 0L
                6 -> lockPeriod = reader.readVarint()
                else -> throw DappDecodeException(
                    "TRON ${contractName(type)} 含未知字段 ${tag.first}"
                )
            }
        }
        if (!withLock && (lock || lockPeriod != 0L)) {
            throw DappDecodeException("TRON ${contractName(type)} 含未知字段")
        }
        return emptyFields(type).copy(
            owner = owner,
            to = receiver,
            amount = balance,
            resource = resource,
            lock = lock,
            lockPeriod = lockPeriod
        )
    }

    /** VoteWitnessContract：owner(1)、votes(2)、support(3)。 */
    private fun parseVoteWitness(bytes: ByteArray): ContractFields {
        val reader = ProtoReader(bytes)
        var owner = ""
        val votes = ArrayList<VoteEntry>()
        var support = false
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> owner = Hashes.bytesToHex(reader.readBytes())
                2 -> votes += parseVote(reader.readBytes())
                3 -> support = reader.readVarint() != 0L
                else -> throw DappDecodeException("TRON 投票含未知字段 ${tag.first}")
            }
        }
        return emptyFields(TYPE_VOTE_WITNESS).copy(owner = owner, votes = votes, support = support)
    }

    private fun parseVote(bytes: ByteArray): VoteEntry {
        val reader = ProtoReader(bytes)
        var address = ""
        var count = 0L
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> address = Hashes.bytesToHex(reader.readBytes())
                2 -> count = reader.readVarint()
                else -> throw DappDecodeException("TRON 投票条目含未知字段 ${tag.first}")
            }
        }
        return VoteEntry(address, count)
    }

    /** AccountPermissionUpdate：owner(1)、owner 权限(2)、witness 权限(3)、actives(4)。 */
    private fun parsePermissionUpdate(bytes: ByteArray): ContractFields {
        val reader = ProtoReader(bytes)
        var owner = ""
        var ownerPermission: PermissionEntry? = null
        var witnessPermission: PermissionEntry? = null
        val actives = ArrayList<PermissionEntry>()
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> owner = Hashes.bytesToHex(reader.readBytes())
                2 -> ownerPermission = parsePermission(reader.readBytes())
                3 -> witnessPermission = parsePermission(reader.readBytes())
                4 -> actives += parsePermission(reader.readBytes())
                else -> throw DappDecodeException("TRON 权限更新含未知字段 ${tag.first}")
            }
        }
        return emptyFields(TYPE_PERMISSION_UPDATE).copy(
            owner = owner,
            ownerPermission = ownerPermission,
            witnessPermission = witnessPermission,
            activePermissions = actives
        )
    }

    /** Permission：type(1)、id(2)、name(3)、threshold(4)、parent_id(5)、operations(6)、keys(7)。 */
    private fun parsePermission(bytes: ByteArray): PermissionEntry {
        val reader = ProtoReader(bytes)
        var typeValue = 0
        var id = 0
        var name = ""
        var threshold = 0L
        var parentId = 0
        var operations = ""
        val keys = ArrayList<VoteEntry>()
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> typeValue = reader.readVarint().toInt()
                2 -> id = reader.readVarint().toInt()
                3 -> name = String(reader.readBytes(), Charsets.UTF_8)
                4 -> threshold = reader.readVarint()
                5 -> parentId = reader.readVarint().toInt()
                6 -> operations = Hashes.bytesToHex(reader.readBytes())
                7 -> keys += parseKey(reader.readBytes())
                else -> throw DappDecodeException("TRON 权限结构含未知字段 ${tag.first}")
            }
        }
        val typeName = when (typeValue) {
            0 -> "Owner"
            1 -> "Witness"
            2 -> "Active"
            else -> "未知类型 $typeValue"
        }
        return PermissionEntry(typeName, id, name, threshold, parentId, operations, keys)
    }

    private fun parseKey(bytes: ByteArray): VoteEntry {
        val reader = ProtoReader(bytes)
        var address = ""
        var weight = 0L
        while (true) {
            val tag = reader.readTag() ?: break
            when (tag.first) {
                1 -> address = Hashes.bytesToHex(reader.readBytes())
                2 -> weight = reader.readVarint()
                else -> throw DappDecodeException("TRON 权限密钥含未知字段 ${tag.first}")
            }
        }
        return VoteEntry(address, weight)
    }

    private class ProtoReader(private val bytes: ByteArray) {
        private var offset = 0

        fun readTag(): Pair<Int, Int>? {
            if (offset >= bytes.size) return null
            val tag = readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7).toInt()
            if (field <= 0) throw DappDecodeException("TRON 原始数据字段非法")
            return field to wire
        }

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (shift < 64) {
                if (offset >= bytes.size) throw DappDecodeException("TRON 原始数据截断")
                val byte = bytes[offset++].toInt() and 0xff
                result = result or ((byte and 0x7f).toLong() shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
            }
            throw DappDecodeException("TRON 变长整数非法")
        }

        fun readBytes(): ByteArray {
            val size = readVarint()
            if (size < 0 || size > bytes.size - offset) {
                throw DappDecodeException("TRON 原始数据长度非法")
            }
            val value = bytes.copyOfRange(offset, offset + size.toInt())
            offset += size.toInt()
            return value
        }

        fun skip(wire: Int) {
            when (wire) {
                0 -> readVarint()
                1 -> advance(8)
                2 -> advance(readVarint().toInt())
                5 -> advance(4)
                else -> throw DappDecodeException("TRON 字段类型不支持")
            }
        }

        private fun advance(count: Int) {
            if (count < 0 || count > bytes.size - offset) {
                throw DappDecodeException("TRON 原始数据截断")
            }
            offset += count
        }
    }
}
