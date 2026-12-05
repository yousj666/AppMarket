package top.app.market.data.remote.googleplay

/**
 * 最小 protobuf 线格式读写：支持 varint / 定长 / 长度前缀 / group（wire type 3/4，
 * Play 图片消息用组装宽高）字段，不依赖 protobuf 运行时。
 * 读取时按需把长度前缀字段当作嵌套消息解析，结构未知的响应也能逐层遍历。
 */
internal class PbMessage private constructor(private val fields: Map<Int, List<Any>>) {
    fun long(number: Int): Long = fields[number]?.firstOrNull() as? Long ?: 0L

    fun str(number: Int): String = (fields[number]?.firstOrNull() as? ByteArray)?.decodeToString().orEmpty()

    fun strs(number: Int): List<String> =
        fields[number].orEmpty().mapNotNull { (it as? ByteArray)?.decodeToString() }

    fun float(number: Int): Float = (fields[number]?.firstOrNull() as? Int)?.let(Float::fromBits) ?: 0f

    /** 长度前缀字段或 group 字段都能当作嵌套消息取。 */
    fun msg(number: Int): PbMessage? = when (val value = fields[number]?.firstOrNull()) {
        is PbMessage -> value
        is ByteArray -> tryParse(value)
        else -> null
    }

    fun msgs(number: Int): List<PbMessage> =
        fields[number].orEmpty().mapNotNull {
            when (it) {
                is PbMessage -> it
                is ByteArray -> tryParse(it)
                else -> null
            }
        }

    /** 所有能解析成消息的非空长度前缀字段与 group 字段，用于遍历结构未知的响应。 */
    fun children(): List<PbMessage> = fields.values.flatten().mapNotNull { value ->
        when (value) {
            is PbMessage -> value
            is ByteArray -> value.takeIf { it.isNotEmpty() }?.let(::tryParse)
            else -> null
        }
    }

    companion object {
        private const val MaxFields = 10_000

        fun tryParse(bytes: ByteArray): PbMessage? = try {
            parse(bytes)
        } catch (_: IllegalArgumentException) {
            null
        }

        fun parse(bytes: ByteArray): PbMessage {
            var pos = 0

            fun varint(): Long {
                var result = 0L
                var shift = 0
                while (true) {
                    require(pos < bytes.size && shift < 64) { "Truncated varint" }
                    val b = bytes[pos++].toInt()
                    result = result or ((b and 0x7f).toLong() shl shift)
                    if (b and 0x80 == 0) return result
                    shift += 7
                }
            }

            /** 解析一组字段；遇到与 [endGroup] 匹配的 end-group 标记时停下并返回。 */
            fun parseFields(endGroup: Int?): Map<Int, List<Any>> {
                val fields = LinkedHashMap<Int, MutableList<Any>>()
                fun add(number: Int, value: Any) {
                    fields.getOrPut(number) { mutableListOf() }.add(value)
                }
                var guard = 0
                while (pos < bytes.size) {
                    require(++guard < MaxFields) { "Too many fields" }
                    val tag = varint()
                    val number = (tag ushr 3).toInt()
                    require(number > 0) { "Bad field number" }
                    when ((tag and 7).toInt()) {
                        0 -> add(number, varint())
                        1 -> {
                            require(pos + 8 <= bytes.size) { "Truncated fixed64" }
                            var v = 0L
                            for (i in 7 downTo 0) v = (v shl 8) or (bytes[pos + i].toLong() and 0xff)
                            pos += 8
                            add(number, v)
                        }
                        2 -> {
                            val length = varint()
                            require(length in 0..(bytes.size - pos).toLong()) { "Bad length" }
                            add(number, bytes.copyOfRange(pos, pos + length.toInt()).also { pos += length.toInt() })
                        }
                        3 -> {
                            // protobuf group（wire type 3/4）：Play 的图片消息用组装宽高，
                            // 不支持会让 tryParse 整个失败、图标与截图全丢。
                            add(number, PbMessage(parseFields(number)))
                        }
                        4 -> {
                            if (endGroup == null || number != endGroup) {
                                throw IllegalArgumentException("Unexpected end group")
                            }
                            return fields
                        }
                        5 -> {
                            require(pos + 4 <= bytes.size) { "Truncated fixed32" }
                            var v = 0
                            for (i in 3 downTo 0) v = (v shl 8) or (bytes[pos + i].toInt() and 0xff)
                            pos += 4
                            add(number, v)
                        }
                        else -> throw IllegalArgumentException("Unsupported wire type")
                    }
                }
                if (endGroup != null) throw IllegalArgumentException("Unterminated group")
                return fields
            }

            return PbMessage(parseFields(null))
        }
    }
}

internal class PbWriter {
    private var buffer = ByteArray(64)
    private var size = 0

    fun string(number: Int, value: String) = bytes(number, value.encodeToByteArray())

    fun bool(number: Int, value: Boolean) = varint(number, if (value) 1L else 0L)

    fun varint(number: Int, value: Long) {
        rawVarint((number.toLong() shl 3))
        rawVarint(value)
    }

    fun bytes(number: Int, value: ByteArray) {
        rawVarint((number.toLong() shl 3) or 2L)
        rawVarint(value.size.toLong())
        value.forEach(::put)
    }

    fun toByteArray(): ByteArray = buffer.copyOf(size)

    private fun rawVarint(value: Long) {
        var v = value
        while (v and 0x7fL.inv() != 0L) {
            put(((v and 0x7f) or 0x80).toInt().toByte())
            v = v ushr 7
        }
        put(v.toByte())
    }

    private fun put(byte: Byte) {
        if (size == buffer.size) buffer = buffer.copyOf(size * 2)
        buffer[size++] = byte
    }
}
