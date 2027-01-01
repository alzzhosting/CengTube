package com.litetube.app

sealed class Row {
    abstract val key: String

    data class Video(
        val title: String,
        val url: String,
        val uploader: String,
        val uploaderUrl: String,
        val thumb: String?,
        val duration: Long,
        val views: Long,
        val date: String,
        val ts: Long = 0L,
        val live: Boolean = false
    ) : Row() {
        override val key: String get() = url
    }

    data class Channel(
        val name: String,
        val url: String,
        val avatar: String?,
        val subs: Long,
        val desc: String
    ) : Row() {
        override val key: String get() = "c:$url"
    }
}

/** Satu halaman hasil + (opsional) cara memuat halaman berikutnya. */
class Paged(val rows: List<Row>, private val loader: (suspend () -> Paged)? = null) {
    val hasMore: Boolean get() = loader != null
    suspend fun more(): Paged? = loader?.invoke()
}
