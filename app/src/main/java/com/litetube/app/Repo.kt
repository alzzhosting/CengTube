package com.litetube.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/** Satu-satunya tempat yang bicara dengan NewPipeExtractor. */
object Repo {

    private val yt get() = ServiceList.YouTube

    class ChannelData(
        val name: String,
        val url: String,
        val avatar: String?,
        val subs: Long,
        val desc: String,
        val videos: Paged
    )

    // ---------- util ----------
    /** Pilih thumbnail berukuran sedang (hemat data), bukan yang terbesar. */
    fun thumb(list: List<Image>?): String? {
        if (list.isNullOrEmpty()) return null
        val s = list.sortedBy { it.height }
        return (s.firstOrNull { it.height >= 180 } ?: s.last()).url
    }

    private fun ts(i: StreamInfoItem): Long = try {
        i.uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() ?: 0L
    } catch (e: Throwable) {
        0L
    }

    fun rows(items: List<InfoItem>, shortsOnly: Boolean = false): List<Row> = items.mapNotNull { i ->
        when (i) {
            is StreamInfoItem -> if (shortsOnly && !i.isShortFormContent) null else Row.Video(
                title = i.name ?: "",
                url = i.url,
                uploader = i.uploaderName ?: "",
                uploaderUrl = i.uploaderUrl ?: "",
                thumb = thumb(i.thumbnails),
                duration = i.duration,
                views = i.viewCount,
                date = i.textualUploadDate ?: "",
                ts = ts(i),
                live = i.streamType == StreamType.LIVE_STREAM
            )
            is ChannelInfoItem -> Row.Channel(
                name = i.name ?: "",
                url = i.url,
                avatar = thumb(i.thumbnails),
                subs = i.subscriberCount,
                desc = i.description ?: ""
            )
            else -> null
        }
    }

    private fun loader(block: suspend () -> Paged): suspend () -> Paged = block

    // ---------- pencarian ----------
    suspend fun search(q: String, filter: String): Paged = withContext(Dispatchers.IO) {
        val h = yt.searchQHFactory.fromQuery(q, listOf(filter), "")
        val info = SearchInfo.getInfo(yt, h)
        searchPaged(h, info.relatedItems, info.nextPage)
    }

    private fun searchPaged(h: SearchQueryHandler, items: List<InfoItem>, next: Page?): Paged =
        Paged(
            rows(items),
            next?.let { n ->
                loader {
                    withContext(Dispatchers.IO) {
                        val p = SearchInfo.getMoreItems(yt, h, n)
                        searchPaged(h, p.items, p.nextPage)
                    }
                }
            }
        )

    // ---------- channel ----------
    suspend fun channel(url: String): ChannelData = withContext(Dispatchers.IO) {
        val info = ChannelInfo.getInfo(yt, url)
        val tab = info.tabs.firstOrNull { it.contentFilters.contains("videos") }
            ?: info.tabs.firstOrNull()
        val first = if (tab != null) {
            val t = ChannelTabInfo.getInfo(yt, tab)
            tabPaged(tab, t.relatedItems, t.nextPage)
        } else {
            Paged(emptyList())
        }
        ChannelData(
            name = info.name ?: "",
            url = info.url,
            avatar = thumb(info.avatars),
            subs = info.subscriberCount,
            desc = info.description ?: "",
            videos = first
        )
    }

    private fun tabPaged(tab: ListLinkHandler, items: List<InfoItem>, next: Page?): Paged =
        Paged(
            rows(items),
            next?.let { n ->
                loader {
                    withContext(Dispatchers.IO) {
                        val p = ChannelTabInfo.getMoreItems(yt, tab, n)
                        tabPaged(tab, p.items, p.nextPage)
                    }
                }
            }
        )

    // ---------- feed langganan ----------
    suspend fun feed(subs: List<Store.Sub>): Paged = withContext(Dispatchers.IO) {
        val sem = Semaphore(4)
        val all = coroutineScope {
            subs.map { s ->
                async {
                    sem.withPermit {
                        try {
                            channel(s.url).videos.rows
                                .filterIsInstance<Row.Video>()
                                .take(12)
                        } catch (e: Exception) {
                            emptyList<Row.Video>()
                        }
                    }
                }
            }.awaitAll().flatten()
        }
        Paged(all.distinctBy { it.url }.sortedByDescending { it.ts })
    }

    // ---------- video ----------
    suspend fun shortsFeed(subs: List<Store.Sub>): Paged = withContext(Dispatchers.IO) {
        if (subs.isEmpty()) return@withContext Paged(emptyList())

        val sem = Semaphore(4)
        val all = coroutineScope {
            subs.map { s ->
                async {
                    sem.withPermit {
                        try {
                            val channel = ChannelInfo.getInfo(yt, s.url)
                            val tab = channel.tabs.firstOrNull {
                                it.contentFilters.contains("shorts")
                            }
                            if (tab == null) {
                                emptyList<Row.Video>()
                            } else {
                                val result = ChannelTabInfo.getInfo(yt, tab)
                                rows(result.relatedItems, shortsOnly = true)
                                    .filterIsInstance<Row.Video>()
                            }
                        } catch (e: Exception) {
                            emptyList<Row.Video>()
                        }
                    }
                }
            }.awaitAll().flatten()
        }

        Paged(all.distinctBy { it.url }.sortedByDescending { it.ts })
    }

    suspend fun stream(url: String): StreamInfo = withContext(Dispatchers.IO) {
        StreamInfo.getInfo(yt, url)
    }
}
