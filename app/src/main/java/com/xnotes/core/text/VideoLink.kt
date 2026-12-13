package com.xnotes.core.text

import java.net.URI
import java.util.Locale

/** The information a video address provides without contacting its host. */
data class VideoLink(val host: String, val id: String) {
    val title: String get() = "$host / $id"

    companion object {
        private val youtubeId = Regex("[A-Za-z0-9_-]{11}")
        private val vimeoId = Regex("[0-9]{1,15}")

        fun parse(url: String): VideoLink? {
            val uri = runCatching { URI(url) }.getOrNull() ?: return null
            if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return null
            val host = uri.host?.lowercase(Locale.ROOT) ?: return null
            val path = uri.path.orEmpty().trim('/').split('/')
            val id = when (host) {
                "youtu.be" -> path.singleOrNull()?.takeIf(youtubeId::matches)
                "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com" -> when (path.firstOrNull()) {
                    "watch" -> uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("v=") }
                        ?.removePrefix("v=")?.takeIf(youtubeId::matches)
                    "shorts", "embed", "live" -> path.getOrNull(1)?.takeIf(youtubeId::matches)
                    else -> null
                }
                "vimeo.com", "www.vimeo.com" -> when (path.firstOrNull()) {
                    "channels", "groups", "showcase" -> path.lastOrNull()?.takeIf(vimeoId::matches)
                    else -> path.firstOrNull()?.takeIf(vimeoId::matches)
                }
                "player.vimeo.com" -> path.getOrNull(1)?.takeIf { path.first() == "video" && vimeoId.matches(it) }
                else -> null
            }
            return id?.let { VideoLink(host, it) }
        }
    }
}
