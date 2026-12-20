package com.example.storage.backup

import com.example.storage.entity.BackupEnvelope
import com.example.storage.entity.BotCheckpointEntity
import com.example.storage.entity.TradeJournalEntity

/**
 * Pure-Kotlin JSON codec & secret sanitizer for Module 4 backups.
 * Zero external library dependencies and safe for plain JVM unit tests (no org.json stubs).
 */
internal object BackupJsonCodec {

    private val SECRET_VALUE_REGEX = Regex(
        pattern = """(Bearer\s+[A-Za-z0-9\-._~+/]+=*|AIza[0-9A-Za-z\-_]{20,}|sk-[A-Za-z0-9]{16,})""",
        option = RegexOption.IGNORE_CASE
    )

    private val SECRET_FIELD_REGEX = Regex(
        pattern = """"(api[_-]?key|token|bearer|secret|password|authorization)"\s*:\s*"[^"]*"""",
        option = RegexOption.IGNORE_CASE
    )

    /**
     * Explicitly strips API keys, bearer tokens, secrets, and passwords before hashing/writing.
     */
    fun sanitizeSecrets(raw: String): String {
        val scrubbedFields = SECRET_FIELD_REGEX.replace(raw) { match ->
            val key = match.groupValues[1]
            "\"$key\":\"[REDACTED]\""
        }
        return SECRET_VALUE_REGEX.replace(scrubbedFields, "[REDACTED]")
    }

    fun escape(value: String): String {
        val sb = StringBuilder(value.length + 4)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u%04x".format(ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun q(value: String): String = "\"${escape(value)}\""
    private fun qNullable(value: String?): String = if (value == null) "null" else q(value)

    fun encodePayload(
        checkpoint: BotCheckpointEntity?,
        journal: List<TradeJournalEntity>,
        extraNotes: List<String> = emptyList()
    ): String {
        val sb = StringBuilder(256 + journal.size * 160)
        sb.append("{")
        sb.append("\"checkpoint\":")
        if (checkpoint == null) {
            sb.append("null")
        } else {
            sb.append("{")
            sb.append("\"id\":").append(checkpoint.id).append(",")
            sb.append("\"mode\":").append(q(checkpoint.mode)).append(",")
            sb.append("\"isKillSwitchActive\":").append(checkpoint.isKillSwitchActive).append(",")
            sb.append("\"dailyRealizedPnl\":").append(q(checkpoint.dailyRealizedPnl)).append(",")
            sb.append("\"utcDayEpoch\":").append(checkpoint.utcDayEpoch).append(",")
            sb.append("\"lastSequenceId\":").append(checkpoint.lastSequenceId).append(",")
            sb.append("\"updatedAtWallMs\":").append(checkpoint.updatedAtWallMs)
            sb.append("}")
        }
        sb.append(",\"tradeJournal\":[")
        journal.forEachIndexed { idx, row ->
            if (idx > 0) sb.append(",")
            sb.append("{")
            sb.append("\"clientOrderId\":").append(q(row.clientOrderId)).append(",")
            sb.append("\"signalId\":").append(q(row.signalId)).append(",")
            sb.append("\"symbol\":").append(q(row.symbol)).append(",")
            sb.append("\"side\":").append(q(row.side)).append(",")
            sb.append("\"status\":").append(q(row.status)).append(",")
            sb.append("\"requestedQty\":").append(q(row.requestedQty)).append(",")
            sb.append("\"filledQty\":").append(q(row.filledQty)).append(",")
            sb.append("\"avgFillPrice\":").append(qNullable(row.avgFillPrice)).append(",")
            sb.append("\"feePaid\":").append(q(row.feePaid)).append(",")
            sb.append("\"realizedPnl\":").append(q(row.realizedPnl)).append(",")
            sb.append("\"createdAtWallMs\":").append(row.createdAtWallMs).append(",")
            sb.append("\"updatedAtWallMs\":").append(row.updatedAtWallMs)
            sb.append("}")
        }
        sb.append("]")
        if (extraNotes.isNotEmpty()) {
            sb.append(",\"auditNotes\":[")
            extraNotes.forEachIndexed { idx, note ->
                if (idx > 0) sb.append(",")
                sb.append(q(note))
            }
            sb.append("]")
        }
        sb.append("}")
        return sanitizeSecrets(sb.toString())
    }

    fun encodeEnvelope(envelope: BackupEnvelope): String {
        val sb = StringBuilder(envelope.payloadJson.length + 180)
        sb.append("{")
        sb.append("\"schemaVersion\":").append(envelope.schemaVersion).append(",")
        sb.append("\"exportedAtUtcMs\":").append(envelope.exportedAtUtcMs).append(",")
        sb.append("\"sha256Checksum\":").append(q(envelope.sha256Checksum)).append(",")
        sb.append("\"tradeCount\":").append(envelope.tradeCount).append(",")
        sb.append("\"payloadJson\":").append(q(envelope.payloadJson))
        sb.append("}")
        return sb.toString()
    }

    fun decodeEnvelope(raw: String): BackupEnvelope? {
        return runCatching {
            val map = parseFlatObject(raw)
            val schemaVersion = map["schemaVersion"]?.toIntOrNull() ?: return null
            val exportedAt = map["exportedAtUtcMs"]?.toLongOrNull() ?: return null
            val checksum = map["sha256Checksum"] ?: return null
            val tradeCount = map["tradeCount"]?.toIntOrNull() ?: return null
            val payload = map["payloadJson"] ?: return null
            BackupEnvelope(
                schemaVersion = schemaVersion,
                exportedAtUtcMs = exportedAt,
                sha256Checksum = checksum,
                tradeCount = tradeCount,
                payloadJson = payload
            )
        }.getOrNull()
    }

    fun decodeCheckpoint(payloadJson: String): BotCheckpointEntity? {
        return runCatching {
            val idx = payloadJson.indexOf("\"checkpoint\":")
            if (idx < 0) return null
            val afterKey = payloadJson.substring(idx + "\"checkpoint\":".length).trimStart()
            if (afterKey.startsWith("null")) return null
            val objText = extractBalancedBraces(afterKey) ?: return null
            val m = parseFlatObject(objText)
            BotCheckpointEntity(
                id = m["id"]?.toIntOrNull() ?: 1,
                mode = m["mode"] ?: "PAPER",
                isKillSwitchActive = m["isKillSwitchActive"] == "true",
                dailyRealizedPnl = m["dailyRealizedPnl"] ?: "0",
                utcDayEpoch = m["utcDayEpoch"]?.toLongOrNull() ?: 0L,
                lastSequenceId = m["lastSequenceId"]?.toLongOrNull() ?: 0L,
                updatedAtWallMs = m["updatedAtWallMs"]?.toLongOrNull() ?: 0L
            )
        }.getOrNull()
    }

    fun decodeTradeJournal(payloadJson: String): List<TradeJournalEntity> {
        return runCatching {
            val idx = payloadJson.indexOf("\"tradeJournal\":")
            if (idx < 0) return emptyList()
            val afterKey = payloadJson.substring(idx + "\"tradeJournal\":".length).trimStart()
            if (!afterKey.startsWith("[")) return emptyList()
            val arrayText = extractBalancedBrackets(afterKey) ?: return emptyList()
            val items = splitTopLevelObjects(arrayText)
            items.mapNotNull { obj ->
                val m = parseFlatObject(obj)
                val cid = m["clientOrderId"] ?: return@mapNotNull null
                TradeJournalEntity(
                    clientOrderId = cid,
                    signalId = m["signalId"] ?: "",
                    symbol = m["symbol"] ?: "",
                    side = m["side"] ?: "",
                    status = m["status"] ?: "PENDING",
                    requestedQty = m["requestedQty"] ?: "0",
                    filledQty = m["filledQty"] ?: "0",
                    avgFillPrice = m["avgFillPrice"],
                    feePaid = m["feePaid"] ?: "0",
                    realizedPnl = m["realizedPnl"] ?: "0",
                    createdAtWallMs = m["createdAtWallMs"]?.toLongOrNull() ?: 0L,
                    updatedAtWallMs = m["updatedAtWallMs"]?.toLongOrNull() ?: 0L
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun extractBalancedBraces(text: String): String? = extractBalanced(text, '{', '}')
    private fun extractBalancedBrackets(text: String): String? = extractBalanced(text, '[', ']')

    private fun extractBalanced(text: String, open: Char, close: Char): String? {
        if (text.isEmpty() || text[0] != open) return null
        var depth = 0
        var inString = false
        var escape = false
        for (i in text.indices) {
            val c = text[i]
            if (inString) {
                if (escape) {
                    escape = false
                } else if (c == '\\') {
                    escape = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    open -> depth++
                    close -> {
                        depth--
                        if (depth == 0) return text.substring(0, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun splitTopLevelObjects(arrayText: String): List<String> {
        val result = mutableListOf<String>()
        var i = 1
        while (i < arrayText.length - 1) {
            val start = arrayText.indexOf('{', i)
            if (start < 0) break
            val obj = extractBalancedBraces(arrayText.substring(start)) ?: break
            result.add(obj)
            i = start + obj.length
        }
        return result
    }

    private fun parseFlatObject(raw: String): Map<String, String?> {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return emptyMap()
        val result = LinkedHashMap<String, String?>()
        var i = 1
        val end = trimmed.length - 1
        while (i < end) {
            while (i < end && (trimmed[i].isWhitespace() || trimmed[i] == ',')) i++
            if (i >= end || trimmed[i] != '"') break
            val (key, afterKey) = readJsonString(trimmed, i) ?: break
            i = afterKey
            while (i < end && trimmed[i].isWhitespace()) i++
            if (i >= end || trimmed[i] != ':') break
            i++
            while (i < end && trimmed[i].isWhitespace()) i++
            if (i >= end) break

            val value: String?
            if (trimmed[i] == '"') {
                val pair = readJsonString(trimmed, i) ?: break
                value = pair.first
                i = pair.second
            } else if (trimmed.startsWith("null", i)) {
                value = null
                i += 4
            } else if (trimmed.startsWith("true", i)) {
                value = "true"
                i += 4
            } else if (trimmed.startsWith("false", i)) {
                value = "false"
                i += 5
            } else {
                val start = i
                while (i < end && trimmed[i] != ',' && trimmed[i] != '}') i++
                value = trimmed.substring(start, i).trim()
            }
            result[key] = value
        }
        return result
    }

    private fun readJsonString(text: String, startIndex: Int): Pair<String, Int>? {
        if (text[startIndex] != '"') return null
        val sb = StringBuilder()
        var i = startIndex + 1
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                val next = text[i + 1]
                when (next) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'u' -> {
                        if (i + 5 < text.length) {
                            val hex = text.substring(i + 2, i + 6)
                            sb.append(hex.toInt(16).toChar())
                            i += 4
                        }
                    }
                    else -> sb.append(next)
                }
                i += 2
            } else if (c == '"') {
                return sb.toString() to (i + 1)
            } else {
                sb.append(c)
                i++
            }
        }
        return null
    }
}
