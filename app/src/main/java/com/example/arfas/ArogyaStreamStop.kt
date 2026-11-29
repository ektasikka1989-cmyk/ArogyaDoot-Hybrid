package com.example.arfas

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 29 Nov 2026 (project owner, phone tests: MCP card reading and "Explain in Hindi" each took about 3 minutes; wanted
 * seconds). Pure helpers, host-tested (StreamStopTest), for when a streamed Gemini reply is finished and what of a reply
 * cut by a time limit can still be used. The reply's expected shape comes from the app's own prompt (JSON, fixed lines
 * or free text); nothing here looks at medical words.
 */
object ArogyaStreamStop {
    enum class Format { TEXT, LINES, JSON }

    /** True once the first JSON object or array in [s] is closed (text after it, such as an explanation, is not waited for). */
    fun jsonDone(s: CharSequence): Boolean {
        val start = jsonStart(s)
        if (start < 0) return false
        var depth = 0; var inStr = false; var esc = false
        for (i in start until s.length) {
            val c = s[i]
            if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false; continue }
            when (c) {
                '"' -> inStr = true
                '{', '[' -> depth++
                '}', ']' -> { depth--; if (depth == 0) return true }
            }
        }
        return false
    }

    /** Where the JSON starts: the first '{', or a '[' that is not a citation marker such as "[1]" (regression review). */
    private fun jsonStart(s: CharSequence): Int {
        for (i in s.indices) {
            val c = s[i]
            if (c == '{') return i
            if (c == '[') { var j = i + 1; while (j < s.length && s[j] == ' ') j++; if (j < s.length && !s[j].isDigit()) return i }
        }
        return -1
    }

    /** True once a line that starts with [label] (the last line the prompt asks for) has ended with a line break. */
    fun lineDone(s: CharSequence, label: String): Boolean {
        if (label.isBlank()) return false
        return Regex("(?im)^[\\s*#>-]*" + Regex.escape(label.trim()) + "[^\\n]*\\n").containsMatchIn(s)
    }

    /** The stop rule for a streamed reply: JSON ends when complete, fixed lines after [endLabel], text at a repetition loop. */
    fun done(s: CharSequence, format: Format, endLabel: String = ""): Boolean = when (format) {
        Format.JSON -> jsonDone(s)
        Format.LINES -> lineDone(s, endLabel) || SopRagAnswer.loopCut(s) >= 0
        Format.TEXT -> SopRagAnswer.loopCut(s) >= 0
    }

    /**
     * What of a reply cut off by a time limit can be used: JSON keeps its complete elements (valid JSON, every still-open
     * bracket closed, no half-written value); LINES keeps the complete lines; TEXT gives null (a half sentence is not shown).
     */
    fun salvage(s: String, format: Format): String? = when (format) {
        Format.TEXT -> null
        Format.LINES -> s.substringBeforeLast('\n', "").trim().takeIf { it.isNotBlank() }
        Format.JSON -> salvageJson(s)
    }

    fun salvageJson(raw: String): String? {
        val t = raw.replace("```json", "").replace("```", "")
        val start = jsonStart(t)
        if (start < 0) return null
        val body = t.substring(start)
        var end = body.length - 1
        var tries = 0
        while (end >= 0 && tries < 80) {
            val c = body[end]
            // Cut only right after a closing bracket: a value at the very end may be half-written ("qty":12 of 120).
            if (c == '}' || c == ']') {
                tries++
                val prefix = body.substring(0, end + 1)
                val stack = ArrayDeque<Char>(); var inStr = false; var esc = false
                for (ch in prefix) {
                    if (inStr) { if (esc) esc = false else if (ch == '\\') esc = true else if (ch == '"') inStr = false; continue }
                    when (ch) { '"' -> inStr = true; '{' -> stack.addLast('}'); '[' -> stack.addLast(']'); '}', ']' -> if (stack.isNotEmpty()) stack.removeLast() }
                }
                if (!inStr) {
                    val candidate = prefix.trimEnd().trimEnd(',') + stack.reversed().joinToString("")
                    val v = runCatching { JSONTokener(candidate).nextValue() }.getOrNull()
                    if (v is JSONObject || v is JSONArray) return v.toString()
                }
            }
            end--
        }
        return null
    }
}
