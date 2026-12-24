package com.s1po0.modly.mesh

/**
 * Minimal JSON parser (objects, arrays, strings, numbers, booleans, null).
 * Used for glTF parsing so the mesh pipeline stays pure Kotlin / JVM-testable
 * without pulling org.json (an Android stub in local unit tests).
 */
object MiniJson {
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipWs()
        val v = p.value()
        p.skipWs()
        require(p.i >= p.s.length) { "Trailing characters after JSON value at ${p.i}" }
        return v
    }

    private class Parser(val s: String) {
        var i = 0

        fun skipWs() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
        }

        fun value(): Any? {
            if (i >= s.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> num()
            }
        }

        fun expect(lit: String) {
            require(s.startsWith(lit, i)) { "Invalid JSON literal at $i" }
            i += lit.length
        }

        fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++ // {
            skipWs()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                skipWs()
                val key = str()
                skipWs()
                require(i < s.length && s[i] == ':') { "Expected ':' in JSON object" }
                i++
                skipWs()
                out[key] = value()
                skipWs()
                require(i < s.length) { "Unterminated JSON object" }
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return out }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $i")
                }
            }
        }

        fun arr(): List<Any?> {
            val out = ArrayList<Any?>()
            i++ // [
            skipWs()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                skipWs()
                out.add(value())
                skipWs()
                require(i < s.length) { "Unterminated JSON array" }
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return out }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $i")
                }
            }
        }

        fun str(): String {
            require(i < s.length && s[i] == '"') { "Expected JSON string at $i" }
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(i < s.length) { "Unterminated JSON escape" }
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(i + 4 <= s.length) { "Bad \\u escape" }
                                sb.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> throw IllegalArgumentException("Bad JSON escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        fun num(): Double {
            val start = i
            if (i < s.length && s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            require(i > start) { "Invalid JSON value at $start" }
            return s.substring(start, i).toDouble()
        }
    }
}

// ----- Small typed accessors over MiniJson values -----

@Suppress("UNCHECKED_CAST")
fun Any?.jsonObj(): Map<String, Any?>? = this as? Map<String, Any?>

@Suppress("UNCHECKED_CAST")
fun Any?.jsonArr(): List<Any?>? = this as? List<Any?>

fun Any?.jsonDouble(): Double? = (this as? Number)?.toDouble()
fun Any?.jsonInt(): Int? = (this as? Number)?.toInt()
fun Any?.jsonFloat(): Float? = (this as? Number)?.toFloat()
fun Any?.jsonString(): String? = this as? String
fun Any?.jsonBool(default: Boolean = false): Boolean = (this as? Boolean) ?: default
