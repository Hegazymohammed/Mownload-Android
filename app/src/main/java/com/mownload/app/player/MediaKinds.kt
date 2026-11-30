package com.mownload.app.player

/** Pure helpers (unit-tested): what kind of file is this, and how to show times. */
object MediaKinds {
    private val audio = setOf("mp3", "m4a", "aac", "opus", "ogg", "flac", "wav")
    private val video = setOf("mp4", "mkv", "webm", "mov", "3gp", "avi")
    private val subtitle = setOf("srt", "vtt", "ass")

    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()

    fun isAudio(name: String) = ext(name) in audio
    fun isVideo(name: String) = ext(name) in video
    fun isSubtitle(name: String) = ext(name) in subtitle
    fun isPlayable(name: String) = isAudio(name) || isVideo(name)

    /** "1:05:03" / "4:07" for the player and the sleep timer */
    fun clock(ms: Long): String {
        if (ms < 0) return "0:00"
        val s = ms / 1000
        val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
    }
}
