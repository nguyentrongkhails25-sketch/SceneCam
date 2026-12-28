package com.example.scenecam

import java.util.Locale

/**
 * Biến nhãn vật thể (từ ML Kit) + độ sáng khung hình thành
 * một tiêu đề ngắn và một câu mô tả kiểu điện ảnh. Hoàn toàn offline.
 */
object SceneNarrator {

    data class SceneInfo(val title: String, val caption: String)

    private val adjectives = listOf(
        "Wavy", "Golden", "Quiet", "Electric", "Dreamy", "Bold",
        "Soft", "Neon", "Misty", "Rippled", "Gleaming", "Restless"
    )
    private val verbs = listOf(
        "glows", "hums", "drifts", "shimmers", "breathes", "rises", "dances"
    )
    private val templates = listOf(
        "The %1\$s %2\$s %3\$s in %4\$s",
        "%5\$s %1\$s %2\$s that %3\$s in %4\$s",
        "In %4\$s, the %1\$s %2\$s %3\$s"
    )

    /** luma: độ sáng trung bình 0..1 */
    fun describe(label: String, luma: Float): SceneInfo {
        val h = label.lowercase(Locale.ROOT).hashCode() and 0x7fffffff
        val adj = adjectives[h % adjectives.size]
        val verb = verbs[(h / 7) % verbs.size]
        val template = templates[(h / 13) % templates.size]
        val noun = label.lowercase(Locale.ROOT)

        val article = if (adj.first() in "AEIOU") "An" else "A"

        val caption = String.format(
            Locale.ROOT, template,
            adj.lowercase(Locale.ROOT), noun, verb, lightPhrase(luma), article
        )
        val title = "$adj $label".uppercase(Locale.ROOT)
        return SceneInfo(title, caption)
    }

    private fun lightPhrase(luma: Float): String = when {
        luma < 0.20f -> "the dark"
        luma < 0.40f -> "dim light"
        luma < 0.65f -> "soft light"
        luma < 0.85f -> "bright daylight"
        else -> "golden glare"
    }
}
