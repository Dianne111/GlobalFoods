package com.globalfoods.project

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private val isoFormats = listOf("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSS", "yyyy-MM-dd'T'HH:mm:ss")

internal actual fun formatEventDateTime(iso: String): String {
    val text = iso.trim()
    for (pattern in isoFormats) {
        val parser = SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val date = runCatching { parser.parse(text) }.getOrNull() ?: continue
        return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale("es", "MX")).format(date)
    }
    return text
}
