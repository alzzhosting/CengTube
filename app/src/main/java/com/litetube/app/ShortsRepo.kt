package com.litetube.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

object ShortsRepo {

    private fun isShortLike(v: Row.Video, maxSec: Long): Boolean =
        v.url.contains("/shorts/") || v.duration in 1L..maxSec

    suspend fun feed(): Paged = withContext(Dispatchers.IO) {
        val yt = ServiceList.YouTube
        val queries = listOf("#shorts", "shorts indonesia", "shorts lucu", "shorts musik", "shorts viral")
        var lastError: Exception? = null

        val all: List<InfoItem> = coroutineScope {
            queries.map { q ->
                async {
                    try {
                        val h = yt.searchQHFactory.fromQuery(q, listOf("videos"), "")
                        val first = SearchInfo.getInfo(yt, h)
                        var items: List<InfoItem> = first.relatedItems
                        val next = first.nextPage
                        if (next != null) {
                            try {
                                items = items + SearchInfo.getMoreItems(yt, h, next).items
                            } catch (e: Exception) {
                            }
                        }
                        items
                    } catch (e: Exception) {
                        lastError = e
                        emptyList<InfoItem>()
                    }
                }
            }.awaitAll().flatten()
        }

        val err = lastError
        if (all.isEmpty() && err != null) throw err

        val flagged = Repo.rows(all.filter { it is StreamInfoItem && it.isShortFormContent })
            .filterIsInstance<Row.Video>()
        val everything = Repo.rows(all).filterIsInstance<Row.Video>()
        var list = (flagged + everything.filter { isShortLike(it, 90L) }).distinctBy { it.url }
        if (list.isEmpty()) {
            list = everything.filter { isShortLike(it, 180L) }.distinctBy { it.url }
        }
        Paged(list.shuffled())
    }
}
