package com.fitness.app.importer

/**
 * RFC-4180 兼容 CSV 解析器：
 * - 自动剥离 UTF-8 BOM (`\uFEFF`)
 * - 完整支持双引号包裹的逗号、换行符 (`\n` / `\r\n`) 及转义双引号 (`""`)
 * - 兼容 CRLF / LF / CR 行尾，自动跳过完全空白的行
 */
object CsvParser {

    fun parse(rawCsv: String): List<List<String>> {
        if (rawCsv.isEmpty()) return emptyList()
        val input = if (rawCsv[0] == '\uFEFF') rawCsv.substring(1) else rawCsv
        if (input.isEmpty()) return emptyList()

        val records = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var fieldHasQuotes = false
        var i = 0
        val n = input.length

        while (i < n) {
            val ch = input[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < n && input[i + 1] == '"') {
                        field.append('"')
                        i += 2
                    } else {
                        inQuotes = false
                        i++
                    }
                } else {
                    field.append(ch)
                    i++
                }
            } else {
                when (ch) {
                    '"' -> {
                        inQuotes = true
                        fieldHasQuotes = true
                        i++
                    }
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        fieldHasQuotes = false
                        i++
                    }
                    '\r' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (fieldHasQuotes || currentRow.any { it.isNotEmpty() }) {
                            records.add(currentRow.toList())
                        }
                        currentRow.clear()
                        fieldHasQuotes = false
                        i += if (i + 1 < n && input[i + 1] == '\n') 2 else 1
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (fieldHasQuotes || currentRow.any { it.isNotEmpty() }) {
                            records.add(currentRow.toList())
                        }
                        currentRow.clear()
                        fieldHasQuotes = false
                        i++
                    }
                    else -> {
                        field.append(ch)
                        i++
                    }
                }
            }
        }

        if (fieldHasQuotes || field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            if (fieldHasQuotes || currentRow.any { it.isNotEmpty() }) {
                records.add(currentRow.toList())
            }
        }
        return records
    }
}
