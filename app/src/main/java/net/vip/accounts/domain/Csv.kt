package net.vip.accounts.domain

object Csv {
    private fun q(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** يبدأ بـ BOM كي يعرض Excel العربية بشكل صحيح. */
    fun build(headers: List<String>, rows: List<List<String>>): String {
        val sb = StringBuilder("﻿")
        sb.append(headers.joinToString(",") { q(it) }).append("\r\n")
        rows.forEach { r -> sb.append(r.joinToString(",") { q(it) }).append("\r\n") }
        return sb.toString()
    }
}
