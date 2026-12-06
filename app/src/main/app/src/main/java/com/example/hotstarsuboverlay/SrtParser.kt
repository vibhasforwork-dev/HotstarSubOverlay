package com.example.hotstarsuboverlay

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object SubtitleRepository {
    var cues: List<SubtitleCue> = emptyList()
    var isOverlayEnabled: Boolean = false
    var timeOffsetMs: Long = 0L
    var bottomMarginDp: Int = 42
    var onStatusChanged: ((String) -> Unit)? = null
}

object SrtParser {
    private val timeRegex = Regex("""(\d{2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{2}):(\d{2}):(\d{2})[,.](\d{3})""")

    fun parse(inputStream: InputStream): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8))
        val lines = reader.readLines()

        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            val match = timeRegex.find(line)
            if (match != null) {
                val startMs = toMillis(
                    match.groupValues[1], match.groupValues[2],
                    match.groupValues[3], match.groupValues[4]
                )
                val endMs = toMillis(
                    match.groupValues[5], match.groupValues[6],
                    match.groupValues[7], match.groupValues[8]
                )

                val textBuilder = StringBuilder()
                i++
                while (i < lines.size && lines[i].isNotBlank()) {
                    if (textBuilder.isNotEmpty()) textBuilder.append("\n")
                    // Strip basic HTML tags like <i> or <b>
                    textBuilder.append(lines[i].trim().replace(Regex("<[^>]*>"), ""))
                    i++
                }
                if (textBuilder.isNotEmpty()) {
                    cues.add(SubtitleCue(startMs, endMs, textBuilder.toString()))
                }
            }
            i++
        }
        return cues
    }

    private fun toMillis(h: String, m: String, s: String, ms: String): Long {
        return h.toLong() * 3_600_000L +
               m.toLong() * 60_000L +
               s.toLong() * 1_000L +
               ms.toLong()
    }
}
