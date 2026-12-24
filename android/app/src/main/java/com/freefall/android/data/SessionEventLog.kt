package com.freefall.android.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class FeedKind {
    USER,
    AGENT,
    COMMAND,
    OVERLAY,
    SAFETY,
    ERROR,
    SYSTEM,
}

data class FeedEntry(
    val id: Long,
    val timestamp: String,
    val kind: FeedKind,
    val title: String,
    val detail: String = "",
)

class SessionEventLog(private val maxEntries: Int = 120) {
    private val seq = AtomicLong(1L)
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _entries = MutableStateFlow<List<FeedEntry>>(emptyList())
    val entries: StateFlow<List<FeedEntry>> = _entries.asStateFlow()

    fun add(kind: FeedKind, title: String, detail: String = "") {
        val entry = FeedEntry(
            id = seq.getAndIncrement(),
            timestamp = synchronized(fmt) { fmt.format(Date()) },
            kind = kind,
            title = title,
            detail = detail,
        )
        val current = _entries.value
        _entries.value = (listOf(entry) + current).take(maxEntries)
    }

    fun clear() {
        _entries.value = emptyList()
    }
}
