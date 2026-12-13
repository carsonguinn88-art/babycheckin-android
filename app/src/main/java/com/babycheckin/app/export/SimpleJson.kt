package com.babycheckin.app.export

/**
 * 轻量纯 Kotlin RFC 8259 JSON 读写工具：
 * 零第三方库依赖，且规避 Android testDebugUnitTest 下 org.json Stub 异常。
 */
internal object SimpleJson {

    fun parseObject(text: String): Map<String, Any?> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("JSON 内容为空")
        val parser = Parser(trimmed)
        val root = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.isAtEnd()) {
            throw IllegalArgumentException("JSON 末尾存在多余字符 @${parser.index}")
        }
        @Suppress("UNCHECKED_CAST")
        return root as? Map<String, Any?>
            ?: throw IllegalArgumentException("JSON 根节点必须是对象")
    }

    fun stringify(value: Any?, indentSpaces: Int = 2): String {
        val sb = StringBuilder()
        writeValue(sb, value, indentSpaces, depth = 0)
        return sb.toString()
    }

    private fun writeValue(sb: StringBuilder, value: Any?, indent: Int, depth: Int) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Int, is Long -> sb.append(value.toString())
            is Float -> {
                if (value.isNaN() || value.isInfinite()) sb.append("null") else sb.append(value.toString())
            }
            is Double -> {
                if (value.isNaN() || value.isInfinite()) sb.append("null") else sb.append(value.toString())
            }
            is Number -> sb.append(value.toString())
            is String -> writeString(sb, value)
            is Map<*, *> -> {
                if (value.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append("{\n")
                val entries = value.entries.toList()
                entries.forEachIndexed { idx, entry ->
                    appendIndent(sb, indent, depth + 1)
                    writeString(sb, entry.key.toString())
                    sb.append(": ")
                    writeValue(sb, entry.value, indent, depth + 1)
                    if (idx < entries.lastIndex) sb.append(',')
                    sb.append('\n')
                }
                appendIndent(sb, indent, depth)
                sb.append('}')
            }
            is List<*> -> {
                if (value.isEmpty()) {
                    sb.append("[]")
                    return
                }
                sb.append("[\n")
                value.forEachIndexed { idx, item ->
                    appendIndent(sb, indent, depth + 1)
                    writeValue(sb, item, indent, depth + 1)
                    if (idx < value.lastIndex) sb.append(',')
                    sb.append('\n')
                }
                appendIndent(sb, indent, depth)
                sb.append(']')
            }
            else -> writeString(sb, value.toString())
        }
    }

    private fun appendIndent(sb: StringBuilder, indent: Int, depth: Int) {
        repeat(indent * depth) { sb.append(' ') }
    }

    private fun writeString(sb: StringBuilder, text: String) {
        sb.append('"')
        for (ch in text) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u%04x".format(ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    private class Parser(private val input: String) {
        var index: Int = 0
            private set

        fun isAtEnd(): Boolean = index >= input.length

        fun skipWhitespace() {
            while (index < input.length && input[index].isWhitespace()) {
                index++
            }
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (isAtEnd()) throw IllegalArgumentException("意外的 JSON 结束")
            return when (val ch = input[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("非法字符 '$ch' @ $index")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val result = linkedMapOf<String, Any?>()
            if (peek('}')) {
                index++
                return result
            }
            while (true) {
                skipWhitespace()
                if (!peek('"')) throw IllegalArgumentException("对象键必须为字符串 @ $index")
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                result[key] = value
                skipWhitespace()
                if (peek(',')) {
                    index++
                } else if (peek('}')) {
                    index++
                    return result
                } else {
                    throw IllegalArgumentException("对象期望 ',' 或 '}' @ $index")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            skipWhitespace()
            val result = mutableListOf<Any?>()
            if (peek(']')) {
                index++
                return result
            }
            while (true) {
                result.add(parseValue())
                skipWhitespace()
                if (peek(',')) {
                    index++
                } else if (peek(']')) {
                    index++
                    return result
                } else {
                    throw IllegalArgumentException("数组期望 ',' 或 ']' @ $index")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (!isAtEnd()) {
                val ch = input[index++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (isAtEnd()) throw IllegalArgumentException("字符串转义未闭合")
                        val esc = input[index++]
                        when (esc) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (index + 4 > input.length) {
                                    throw IllegalArgumentException("Unicode 转义不完整")
                                }
                                val hex = input.substring(index, index + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw IllegalArgumentException("非法 Unicode 转义: $hex")
                                sb.append(code.toChar())
                                index += 4
                            }
                            else -> throw IllegalArgumentException("非法转义符 \\$esc")
                        }
                    }
                    else -> {
                        if (ch.code < 0x20) {
                            throw IllegalArgumentException("字符串中包含未转义控制字符")
                        }
                        sb.append(ch)
                    }
                }
            }
            throw IllegalArgumentException("字符串未闭合")
        }

        private fun parseBoolean(): Boolean {
            return if (input.startsWith("true", index)) {
                index += 4
                true
            } else if (input.startsWith("false", index)) {
                index += 5
                false
            } else {
                throw IllegalArgumentException("非法布尔值 @ $index")
            }
        }

        private fun parseNull(): Any? {
            if (input.startsWith("null", index)) {
                index += 4
                return null
            }
            throw IllegalArgumentException("非法 null 值 @ $index")
        }

        private fun parseNumber(): Number {
            val start = index
            if (peek('-')) index++
            if (isAtEnd() || !input[index].isDigit()) {
                throw IllegalArgumentException("非法数字 @ $start")
            }
            if (input[index] == '0') {
                index++
            } else {
                while (!isAtEnd() && input[index].isDigit()) index++
            }
            var isFloat = false
            if (peek('.')) {
                isFloat = true
                index++
                if (isAtEnd() || !input[index].isDigit()) {
                    throw IllegalArgumentException("小数点后缺少数字 @ $index")
                }
                while (!isAtEnd() && input[index].isDigit()) index++
            }
            if (peek('e') || peek('E')) {
                isFloat = true
                index++
                if (peek('+') || peek('-')) index++
                if (isAtEnd() || !input[index].isDigit()) {
                    throw IllegalArgumentException("指数部分缺少数字 @ $index")
                }
                while (!isAtEnd() && input[index].isDigit()) index++
            }
            val token = input.substring(start, index)
            return if (isFloat) {
                token.toDoubleOrNull() ?: throw IllegalArgumentException("无法解析浮点数: $token")
            } else {
                token.toLongOrNull() ?: token.toDoubleOrNull()
                    ?: throw IllegalArgumentException("无法解析整数: $token")
            }
        }

        private fun peek(expected: Char): Boolean = index < input.length && input[index] == expected

        private fun expect(expected: Char) {
            if (index >= input.length || input[index] != expected) {
                throw IllegalArgumentException("期望 '$expected' @ $index")
            }
            index++
        }
    }
}
