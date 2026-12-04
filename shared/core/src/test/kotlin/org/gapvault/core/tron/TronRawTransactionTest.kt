package org.gapvault.core.tron

import com.google.gson.Gson
import com.google.gson.JsonParser
import org.gapvault.core.chain.Hashes
import org.gapvault.core.dapp.DappDecodeException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TronRawTransactionTest {

    private val owner = "41" + "11".repeat(20)
    private val to = "41" + "22".repeat(20)

    @Test
    fun `parse and verify transfer`() {
        val raw = envelope(transfer(owner, to, 1_000_000L))
        val parsed = TronRawTransaction.parse(raw)
        assertEquals(1, parsed.type)
        assertEquals(owner, parsed.ownerAddress)
        assertEquals(to, parsed.toAddress)
        assertEquals(1_000_000L, parsed.amount)

        val json = json(
            contract(
                "TransferContract",
                mapOf(
                    "owner_address" to owner,
                    "to_address" to to,
                    "amount" to 1_000_000
                )
            )
        )
        TronRawTransaction.verify(raw, json)
    }

    @Test
    fun `mismatch rejected`() {
        val raw = envelope(transfer(owner, to, 1_000_000L))
        val json = json(
            contract(
                "TransferContract",
                mapOf(
                    "owner_address" to owner,
                    "to_address" to to,
                    "amount" to 2_000_000
                )
            )
        )
        assertFailsWith<DappDecodeException> {
            TronRawTransaction.verify(raw, json)
        }
    }

    @Test
    fun `verify freeze balance v2`() {
        val raw = envelope(freezeV2(owner, 5_000_000L, resource = 1))
        val parsed = TronRawTransaction.parse(raw)
        assertEquals(54, parsed.type)
        assertEquals(5_000_000L, parsed.amount)
        assertEquals(1, parsed.resource)

        val json = json(
            contract(
                "FreezeBalanceV2Contract",
                mapOf(
                    "owner_address" to owner,
                    "frozen_balance" to 5_000_000,
                    "resource" to "ENERGY"
                )
            )
        )
        TronRawTransaction.verify(raw, json)
    }

    @Test
    fun `verify delegate resource with lock`() {
        val raw = envelope(delegate(owner, to, 2_000_000L, resource = 0, lock = true, lockPeriod = 100L))
        val parsed = TronRawTransaction.parse(raw)
        assertEquals(57, parsed.type)
        assertEquals(to, parsed.toAddress)
        assertEquals(2_000_000L, parsed.amount)
        assertEquals(0, parsed.resource)
        assertTrue(parsed.lock)
        assertEquals(100L, parsed.lockPeriod)

        val json = json(
            contract(
                "DelegateResourceContract",
                mapOf(
                    "owner_address" to owner,
                    "receiver_address" to to,
                    "balance" to 2_000_000,
                    "resource" to "BANDWIDTH",
                    "lock" to true,
                    "lock_period" to 100
                )
            )
        )
        TronRawTransaction.verify(raw, json)
    }

    @Test
    fun `verify undelegate resource`() {
        val raw = envelope(undelegate(owner, to, 2_000_000L, resource = 1))
        val parsed = TronRawTransaction.parse(raw)
        assertEquals(58, parsed.type)
        assertEquals(1, parsed.resource)

        val json = json(
            contract(
                "UnDelegateResourceContract",
                mapOf(
                    "owner_address" to owner,
                    "receiver_address" to to,
                    "balance" to 2_000_000,
                    "resource" to "ENERGY"
                )
            )
        )
        TronRawTransaction.verify(raw, json)
    }

    @Test
    fun `verify withdraw expire and cancel all unfreeze`() {
        val withdraw = envelope(ownerOnly(owner, 56))
        assertEquals(56, TronRawTransaction.parse(withdraw).type)
        TronRawTransaction.verify(
            withdraw,
            json(contract("WithdrawExpireUnfreezeContract", mapOf("owner_address" to owner)))
        )

        val cancel = envelope(ownerOnly(owner, 59))
        assertEquals(59, TronRawTransaction.parse(cancel).type)
        TronRawTransaction.verify(
            cancel,
            json(contract("CancelAllUnfreezeV2Contract", mapOf("owner_address" to owner)))
        )
    }

    @Test
    fun `verify vote witness`() {
        val raw = envelope(voteWitness(owner, listOf(to to 4L), support = true))
        val parsed = TronRawTransaction.parse(raw)
        assertEquals(4, parsed.type)
        assertEquals(1, parsed.votes.size)
        assertEquals(to, parsed.votes[0].address)
        assertEquals(4L, parsed.votes[0].count)
        assertTrue(parsed.support)

        val json = json(
            contract(
                "VoteWitnessContract",
                mapOf(
                    "owner_address" to owner,
                    "votes" to listOf(
                        mapOf("vote_address" to to, "vote_count" to 4)
                    ),
                    "support" to true
                )
            )
        )
        TronRawTransaction.verify(raw, json)
    }

    @Test
    fun `verify account permission update`() {
        val operations = "7f".repeat(32)
        val raw = envelope(
            permissionUpdate(
                owner = owner,
                ownerPermission = permission(
                    typeName = "Owner",
                    id = 0,
                    name = "owner",
                    threshold = 1,
                    keys = listOf(owner to 1L)
                ),
                actives = listOf(
                    permission(
                        typeName = "Active",
                        id = 2,
                        name = "active",
                        threshold = 2,
                        operations = operations,
                        keys = listOf(owner to 1L, to to 1L)
                    )
                )
            )
        )
        val parsed = TronRawTransaction.parse(raw)
        assertEquals(46, parsed.type)
        assertEquals(1, parsed.ownerPermission?.threshold)
        assertEquals(1, parsed.activePermissions.size)
        assertEquals(operations, parsed.activePermissions[0].operationsHex)

        val json = json(
            contract(
                "AccountPermissionUpdateContract",
                mapOf(
                    "owner_address" to owner,
                    "owner" to permissionJson(
                        "Owner", 0, "owner", 1,
                        listOf(mapOf("address" to owner, "weight" to 1))
                    ),
                    "actives" to listOf(
                        permissionJson(
                            "Active", 2, "active", 2,
                            listOf(
                                mapOf("address" to owner, "weight" to 1),
                                mapOf("address" to to, "weight" to 1)
                            ),
                            operations
                        )
                    )
                )
            )
        )
        TronRawTransaction.verify(raw, json)
    }

    @Test
    fun `permission operations mismatch rejected`() {
        val operations = "7f".repeat(32)
        val raw = envelope(
            permissionUpdate(
                owner = owner,
                ownerPermission = permission(
                    typeName = "Owner",
                    id = 0,
                    name = "owner",
                    threshold = 1,
                    keys = listOf(owner to 1L)
                ),
                actives = listOf(
                    permission(
                        typeName = "Active",
                        id = 2,
                        name = "active",
                        threshold = 1,
                        operations = operations,
                        keys = listOf(owner to 1L)
                    )
                )
            )
        )
        val json = json(
            contract(
                "AccountPermissionUpdateContract",
                mapOf(
                    "owner_address" to owner,
                    "owner" to permissionJson(
                        "Owner", 0, "owner", 1,
                        listOf(mapOf("address" to owner, "weight" to 1))
                    ),
                    "actives" to listOf(
                        permissionJson(
                            "Active", 2, "active", 1,
                            listOf(mapOf("address" to owner, "weight" to 1)),
                            "3f".repeat(32)
                        )
                    )
                )
            )
        )
        assertFailsWith<DappDecodeException> {
            TronRawTransaction.verify(raw, json)
        }
    }

    @Test
    fun `permission review exposes owner keys`() {
        val raw = envelope(
            permissionUpdate(
                owner = owner,
                ownerPermission = permission(
                    typeName = "Owner",
                    id = 0,
                    name = "owner",
                    threshold = 2,
                    keys = listOf(owner to 1L, to to 1L)
                ),
                actives = listOf(
                    permission(
                        typeName = "Active",
                        id = 2,
                        name = "active",
                        threshold = 1,
                        operations = "7f".repeat(32),
                        keys = listOf(owner to 1L)
                    )
                )
            )
        )
        val review = TronRawTransaction.permissionReview(raw)
        assertEquals(2L, review?.ownerThreshold)
        assertEquals(listOf(owner, to), review?.ownerKeys?.map { it.address })
        assertEquals(1, review?.actives?.size)

        val transfer = envelope(transfer(owner, to, 1_000_000L))
        assertEquals(null, TronRawTransaction.permissionReview(transfer))
    }

    @Test
    fun `unsupported contract type rejected`() {
        // type 16 ProposalCreateContract 不在白名单
        val value = varintField(1, 16)
        val contractBytes = varintField(1, 16) + bytesField(2, bytesField(2, value))
        val raw = bytesField(11, contractBytes)
        assertFailsWith<DappDecodeException> { TronRawTransaction.parse(raw) }
    }

    // ---- protobuf 构造辅助 ----

    private data class ContractBuilder(val typeNumber: Int, val value: ByteArray)

    private fun transfer(owner: String, to: String, amount: Long): ContractBuilder =
        ContractBuilder(
            1,
            bytesField(1, Hashes.hexToBytes(owner)) +
                bytesField(2, Hashes.hexToBytes(to)) +
                varintField(3, amount)
        )

    private fun freezeV2(owner: String, balance: Long, resource: Int): ContractBuilder =
        ContractBuilder(
            54,
            bytesField(1, Hashes.hexToBytes(owner)) +
                varintField(2, balance) +
                varintField(3, resource.toLong())
        )

    private fun delegate(
        owner: String,
        receiver: String,
        balance: Long,
        resource: Int,
        lock: Boolean,
        lockPeriod: Long
    ): ContractBuilder =
        ContractBuilder(
            57,
            bytesField(1, Hashes.hexToBytes(owner)) +
                varintField(2, resource.toLong()) +
                varintField(3, balance) +
                bytesField(4, Hashes.hexToBytes(receiver)) +
                varintField(5, if (lock) 1L else 0L) +
                varintField(6, lockPeriod)
        )

    private fun undelegate(
        owner: String,
        receiver: String,
        balance: Long,
        resource: Int
    ): ContractBuilder =
        ContractBuilder(
            58,
            bytesField(1, Hashes.hexToBytes(owner)) +
                varintField(2, resource.toLong()) +
                varintField(3, balance) +
                bytesField(4, Hashes.hexToBytes(receiver))
        )

    private fun ownerOnly(owner: String, typeNumber: Int): ContractBuilder =
        ContractBuilder(typeNumber, bytesField(1, Hashes.hexToBytes(owner)))

    private fun voteWitness(
        owner: String,
        votes: List<Pair<String, Long>>,
        support: Boolean
    ): ContractBuilder {
        var payload = bytesField(1, Hashes.hexToBytes(owner))
        votes.forEach { (address, count) ->
            payload += bytesField(
                2,
                bytesField(1, Hashes.hexToBytes(address)) + varintField(2, count)
            )
        }
        payload += varintField(3, if (support) 1L else 0L)
        return ContractBuilder(4, payload)
    }

    private fun permission(
        typeName: String,
        id: Int,
        name: String,
        threshold: Long,
        operations: String = "",
        keys: List<Pair<String, Long>>
    ): ByteArray {
        val typeValue = when (typeName) {
            "Owner" -> 0L
            "Witness" -> 1L
            else -> 2L
        }
        var payload = varintField(1, typeValue) + varintField(2, id.toLong())
        payload += bytesField(3, name.toByteArray(Charsets.UTF_8))
        payload += varintField(4, threshold)
        if (operations.isNotEmpty()) {
            payload += bytesField(6, Hashes.hexToBytes(operations))
        }
        keys.forEach { (address, weight) ->
            payload += bytesField(
                7,
                bytesField(1, Hashes.hexToBytes(address)) + varintField(2, weight)
            )
        }
        return payload
    }

    private fun permissionUpdate(
        owner: String,
        ownerPermission: ByteArray,
        actives: List<ByteArray>
    ): ContractBuilder {
        var payload = bytesField(1, Hashes.hexToBytes(owner)) + bytesField(2, ownerPermission)
        actives.forEach { payload += bytesField(4, it) }
        return ContractBuilder(46, payload)
    }

    @Test
    fun `rewrite expiration keeps other fields`() {
        val raw = envelope(transfer(owner, to, 1_000_000L))
        val before = TronRawTransaction.parse(raw)
        val rewritten = TronRawTransaction.rewriteExpiration(raw, 1_800_000_000_000L)
        val after = TronRawTransaction.parse(rewritten)
        assertEquals(1_800_000_000_000L, after.expiration)
        assertEquals(before.type, after.type)
        assertEquals(before.ownerAddress, after.ownerAddress)
        assertEquals(before.toAddress, after.toAddress)
        assertEquals(before.amount, after.amount)
        assertEquals(before.timestamp, after.timestamp)
        assertEquals(before.refBlockBytes, after.refBlockBytes)
        assertEquals(before.refBlockHash, after.refBlockHash)

        val again = TronRawTransaction.rewriteExpiration(rewritten, 1_800_000_000_000L)
        assertTrue(rewritten.contentEquals(again))
    }

    private fun envelope(contract: ContractBuilder): ByteArray {
        val any = bytesField(2, contract.value)
        val contractBytes = varintField(1, contract.typeNumber.toLong()) + bytesField(2, any)
        return bytesField(1, byteArrayOf(0x00, 0x12)) +
            varintField(2, 100) +
            bytesField(4, byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)) +
            varintField(8, 1_700_000_000_000L) +
            bytesField(11, contractBytes) +
            varintField(14, 1_699_999_999_000L)
    }

    // ---- JSON 构造辅助 ----

    private fun contract(typeName: String, value: Map<String, Any?>): Map<String, Any?> = mapOf(
        "contract" to listOf(
            mapOf(
                "type" to typeName,
                "parameter" to mapOf("value" to value)
            )
        ),
        "ref_block_bytes" to "0012",
        "ref_block_num" to 100,
        "ref_block_hash" to "0102030405060708",
        "expiration" to 1_700_000_000_000,
        "timestamp" to 1_699_999_999_000
    )

    private fun permissionJson(
        typeName: String,
        id: Int,
        name: String,
        threshold: Long,
        keys: List<Map<String, Any?>>,
        operations: String? = null
    ): Map<String, Any?> = buildMap {
        put("type", typeName)
        put("id", id)
        put("permission_name", name)
        put("threshold", threshold)
        if (operations != null) put("operations", operations)
        put("keys", keys)
    }

    private fun json(body: Any?): com.google.gson.JsonObject =
        JsonParser.parseString(Gson().toJson(body)).asJsonObject

    // ---- protobuf 底层 ----

    private fun varintField(field: Int, value: Long): ByteArray =
        varint((field shl 3).toLong()) + varint(value)

    private fun bytesField(field: Int, value: ByteArray): ByteArray =
        varint(((field shl 3) or 2).toLong()) + varint(value.size.toLong()) + value

    private fun varint(value: Long): ByteArray {
        var current = value
        val out = mutableListOf<Byte>()
        while (true) {
            val byte = (current and 0x7f).toInt()
            current = current ushr 7
            if (current == 0L) {
                out += byte.toByte()
                break
            }
            out += (byte or 0x80).toByte()
        }
        return out.toByteArray()
    }
}
