package org.gapvault.core.evm

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.math.BigInteger

/**
 * EIP-712 结构化数据摘要。
 *
 * 支持 domain、types、primaryType 与 message，递归处理结构体、数组、bytes 与 string。
 */
internal object Eip712 {

    fun digest(typedDataJson: String): ByteArray {
        val root = JsonParser.parseString(typedDataJson).asJsonObject
        val domain = domainSeparator(root)
        val messageHash = messageHash(root)
        return Keccak.keccak256(byteArrayOf(0x19, 0x01), domain, messageHash)
    }

    fun domainSeparator(typedDataJson: String): ByteArray =
        domainSeparator(JsonParser.parseString(typedDataJson).asJsonObject)

    fun messageHash(typedDataJson: String): ByteArray =
        messageHash(JsonParser.parseString(typedDataJson).asJsonObject)

    private fun domainSeparator(root: JsonObject): ByteArray {
        val types = typesOf(root)
        val domain = root.getAsJsonObject("domain") ?: JsonObject()
        return hashStruct(types, DOMAIN_TYPE, domain, domainFields(types, domain))
    }

    private fun messageHash(root: JsonObject): ByteArray {
        val types = typesOf(root)
        val primaryType = root.get("primaryType")?.takeIf { it.isJsonPrimitive }?.asString
            ?: throw IllegalArgumentException("EIP-712 缺少 primaryType")
        val message = root.getAsJsonObject("message")
            ?: throw IllegalArgumentException("EIP-712 缺少 message")
        if (!types.has(primaryType)) throw IllegalArgumentException("EIP-712 未知主类型 $primaryType")
        return hashStruct(types, primaryType, message)
    }

    private fun typesOf(root: JsonObject): JsonObject =
        root.getAsJsonObject("types") ?: throw IllegalArgumentException("EIP-712 缺少 types")

    /** 优先使用显式 EIP712Domain 类型；缺省时按已知字段构造。 */
    private fun domainFields(types: JsonObject, domain: JsonObject): JsonArray {
        types.getAsJsonArray(DOMAIN_TYPE)?.let { return it }
        val fields = JsonArray()
        DOMAIN_FIELD_TYPES.forEach { (name, type) ->
            if (domain.has(name)) {
                fields.add(JsonObject().apply {
                    addProperty("name", name)
                    addProperty("type", type)
                })
            }
        }
        return fields
    }

    private fun hashStruct(
        types: JsonObject,
        typeName: String,
        data: JsonObject,
        fieldsOverride: JsonArray? = null
    ): ByteArray {
        val typeHash = Keccak.keccak256(encodeType(types, typeName, fieldsOverride).toByteArray(Charsets.UTF_8))
        return Keccak.keccak256(typeHash, encodeData(types, typeName, data, fieldsOverride))
    }

    private fun encodeType(
        types: JsonObject,
        typeName: String,
        fieldsOverride: JsonArray? = null
    ): String {
        val ownFields = fieldsOverride ?: fieldsOf(types, typeName)
        val dependencies = mutableSetOf<String>()
        ownFields.forEach { element ->
            collectType(baseType(element.asJsonObject.get("type").asString), types, dependencies)
        }
        dependencies.remove(typeName)

        val builder = StringBuilder()
        (listOf(typeName) + dependencies.sorted()).forEach { name ->
            val fields = if (name == typeName && fieldsOverride != null) {
                fieldsOverride
            } else {
                fieldsOf(types, name)
            }
            builder.append(name).append('(')
            fields.forEachIndexed { index, element ->
                val field = element.asJsonObject
                if (index > 0) builder.append(',')
                builder.append(field.get("type").asString).append(' ')
                    .append(field.get("name").asString)
            }
            builder.append(')')
        }
        return builder.toString()
    }

    private fun collectType(name: String, types: JsonObject, dependencies: MutableSet<String>) {
        if (!types.has(name) || !dependencies.add(name)) return
        fieldsOf(types, name).forEach { element ->
            collectType(baseType(element.asJsonObject.get("type").asString), types, dependencies)
        }
    }

    private fun encodeData(
        types: JsonObject,
        typeName: String,
        data: JsonObject,
        fieldsOverride: JsonArray? = null
    ): ByteArray {
        val fields = fieldsOverride ?: fieldsOf(types, typeName)
        val out = ByteArrayOutputStream()
        fields.forEach { element ->
            val field = element.asJsonObject
            val name = field.get("name").asString
            val type = field.get("type").asString
            out.write(encodeField(types, type, data.get(name)))
        }
        return out.toByteArray()
    }

    private fun encodeField(types: JsonObject, type: String, value: JsonElement?): ByteArray {
        if (type.endsWith("]")) return encodeArray(types, type, value)
        if (types.has(type)) {
            val obj = value?.takeIf { it.isJsonObject }?.asJsonObject
                ?: throw IllegalArgumentException("EIP-712 字段 $type 必须为对象")
            return hashStruct(types, type, obj)
        }
        val primitive = value?.takeIf { it.isJsonPrimitive }
            ?: throw IllegalArgumentException("EIP-712 字段缺失或类型非法")
        return when {
            type == "string" -> Keccak.keccak256(primitive.asString.toByteArray(Charsets.UTF_8))
            type == "bytes" -> Keccak.keccak256(hexBytes(primitive.asString))
            type.startsWith("bytes") -> fixedBytes(primitive.asString, type.removePrefix("bytes").toInt())
            type == "address" -> addressWord(primitive.asString)
            type == "bool" -> boolWord(primitive)
            type.startsWith("uint") -> uintWord(primitive, bitSize(type.removePrefix("uint")))
            type.startsWith("int") -> intWord(primitive, bitSize(type.removePrefix("int")))
            else -> throw IllegalArgumentException("不支持的 EIP-712 类型 $type")
        }
    }

    private fun encodeArray(types: JsonObject, type: String, value: JsonElement?): ByteArray {
        val bracket = type.lastIndexOf('[')
        val base = type.substring(0, bracket)
        val sizeText = type.substring(bracket + 1, type.length - 1)
        val array = when {
            value == null || value.isJsonNull -> JsonArray()
            value.isJsonArray -> value.asJsonArray
            else -> throw IllegalArgumentException("EIP-712 数组字段格式非法")
        }
        if (sizeText.isNotEmpty()) {
            val expected = sizeText.toIntOrNull()
                ?: throw IllegalArgumentException("EIP-712 数组长度非法")
            require(array.size() == expected) { "EIP-712 定长数组长度不符" }
        }
        val out = ByteArrayOutputStream()
        array.forEach { element -> out.write(encodeField(types, base, element)) }
        return Keccak.keccak256(out.toByteArray())
    }

    private fun fieldsOf(types: JsonObject, typeName: String): JsonArray =
        types.getAsJsonArray(typeName)
            ?: throw IllegalArgumentException("EIP-712 未定义类型 $typeName")

    private fun baseType(type: String): String =
        if (type.endsWith("]")) type.substring(0, type.indexOf('[')) else type

    private fun fixedBytes(value: String, size: Int): ByteArray {
        require(size in 1..32) { "EIP-712 bytes 宽度非法" }
        val bytes = hexBytes(value)
        require(bytes.size <= size) { "EIP-712 bytes$size 数据过长" }
        return ByteArray(32).also { bytes.copyInto(it) }
    }

    private fun addressWord(value: String): ByteArray {
        val bytes = hexBytes(value)
        require(bytes.size == 20) { "EIP-712 地址必须为 20 字节" }
        return ByteArray(32).also { bytes.copyInto(it, 12) }
    }

    private fun boolWord(value: JsonElement): ByteArray {
        val flag = when {
            value.isJsonPrimitive && value.asJsonPrimitive.isBoolean -> value.asBoolean
            value.isJsonPrimitive -> when (value.asString.trim().lowercase()) {
                "true", "1" -> true
                "false", "0" -> false
                else -> throw IllegalArgumentException("EIP-712 布尔值非法")
            }
            else -> throw IllegalArgumentException("EIP-712 布尔值非法")
        }
        return ByteArray(32).also { it[31] = if (flag) 1 else 0 }
    }

    private fun uintWord(value: JsonElement, bits: Int): ByteArray {
        val number = integer(value)
        require(bits in 8..256 && bits % 8 == 0) { "EIP-712 uint 宽度非法" }
        require(number.signum() >= 0 && number.bitLength() <= bits) { "EIP-712 uint$bits 越界" }
        return Secp256k1.toFixed(number)
    }

    private fun intWord(value: JsonElement, bits: Int): ByteArray {
        val number = integer(value)
        require(bits in 8..256 && bits % 8 == 0) { "EIP-712 int 宽度非法" }
        val bound = BigInteger.ONE.shiftLeft(bits - 1)
        require(number >= bound.negate() && number < bound) { "EIP-712 int$bits 越界" }
        val raw = number.toByteArray()
        require(raw.size <= 32) { "EIP-712 int$bits 越界" }
        val fill = if (number.signum() < 0) 0xff.toByte() else 0x00
        return ByteArray(32) { fill }.also { raw.copyInto(it, 32 - raw.size) }
    }

    private fun integer(value: JsonElement): BigInteger {
        val primitive = value.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
            ?: throw IllegalArgumentException("EIP-712 数值字段非法")
        if (primitive.isString) {
            val text = primitive.asString.trim()
            return if (text.startsWith("0x", ignoreCase = true)) {
                BigInteger(text.substring(2).ifEmpty { "0" }, 16)
            } else {
                BigInteger(text)
            }
        }
        val text = primitive.asString
        return if (text.startsWith("0x", ignoreCase = true)) {
            BigInteger(text.substring(2).ifEmpty { "0" }, 16)
        } else {
            BigDecimal(text).toBigInteger()
        }
    }

    private fun bitSize(suffix: String): Int = suffix.ifEmpty { "256" }.toIntOrNull()
        ?: throw IllegalArgumentException("EIP-712 整数宽度非法")

    private fun hexBytes(value: String): ByteArray {
        val text = value.trim().removePrefix("0x").removePrefix("0X")
        require(text.length % 2 == 0) { "EIP-712 十六进制长度非法" }
        return ByteArray(text.length / 2) { index ->
            text.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private const val DOMAIN_TYPE = "EIP712Domain"

    private val DOMAIN_FIELD_TYPES = listOf(
        "name" to "string",
        "version" to "string",
        "chainId" to "uint256",
        "verifyingContract" to "address",
        "salt" to "bytes32"
    )
}
