package com.litetube.app

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream

class ShortsActivity : AppCompatActivity() {

    private class Opt(
        val label: String,
        val video: VideoStream?,
        val audio: AudioStream?,
        val hls: String? = null
    )

    private lateinit var playerView: PlayerView
    private lateinit var pager: RecyclerView
    private lateinit var titleView: TextView
    private lateinit var uploaderView: TextView
    private lateinit var loading: ProgressBar
    private lateinit var errorView: TextView
    private lateinit var qualityButton: MaterialButton

    private lateinit var player: ExoPlayer
    private val http by lazy {
        OkHttpDataSource.Factory(Net.client).setUserAgent(Net.UA)
    }
    private val prefs by lazy { getSharedPreferences("litetube_shorts", MODE_PRIVATE) }

    private var videos: List<Row.Video> = emptyList()
    private var opts: List<Opt> = emptyList()
    private var current = -1
    private var currentOption = 0
    private var generation = 0
    private val tried = mutableSetOf<Int>()

    /** Kualitas pilihan pengguna (tinggi piksel). 0 = Auto. Disimpan & dipakai di SEMUA Shorts. */
    private var prefHeight = 0

    /** Stream video berikutnya diambil lebih awal supaya geser antar Shorts tidak menunggu. */
    private val prefetched = LinkedHashMap<String, StreamInfo>()
    private val prefetching = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.decorView.systemUiVisibility =
            (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)

        setContentView(R.layout.activity_shorts)

        playerView = findViewById(R.id.shortsPlayer)
        pager = findViewById(R.id.shortsPager)
        titleView = findViewById(R.id.shortsTitle)
        uploaderView = findViewById(R.id.shortsUploader)
        loading = findViewById(R.id.shortsLoading)
        errorView = findViewById(R.id.shortsError)
        qualityButton = findViewById(R.id.shortsQuality)

        prefHeight = prefs.getInt("height", 0)
        qualityButton.text = qualityLabel()

        player = ExoPlayer.Builder(this).build().apply {
            playWhenReady = true
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    tryNext(error)
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        loading.visibility = View.GONE
                    }
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        // vertikal -> penuhi layar, landscape -> jangan dipotong
                        playerView.resizeMode =
                            if (videoSize.width > videoSize.height) AspectRatioFrameLayout.RESIZE_MODE_FIT
                            else AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    }
                }
            })
        }
        playerView.player = player

        pager.layoutManager = LinearLayoutManager(this)
        pager.adapter = object : RecyclerView.Adapter<ShortHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ShortHolder {
                val page = FrameLayout(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(Color.TRANSPARENT)
                }
                return ShortHolder(page)
            }

            override fun onBindViewHolder(holder: ShortHolder, position: Int) {}
            override fun getItemCount(): Int = videos.size
        }

        PagerSnapHelper().attachToRecyclerView(pager)

        pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    val index = (pager.layoutManager as LinearLayoutManager)
                        .findFirstVisibleItemPosition()
                    if (index != RecyclerView.NO_POSITION && index != current) {
                        loadVideo(index)
                    }
                }
            }
        })

        qualityButton.setOnClickListener { pickQuality() }
        errorView.setOnClickListener { loadFeed() }
        findViewById<View>(R.id.shortsBack).setOnClickListener { finish() }

        loadFeed()
    }

    private class ShortHolder(view: View) : RecyclerView.ViewHolder(view)

    private fun qualityLabel(): String = if (prefHeight == 0) "Auto" else "${prefHeight}p"

    private fun loadFeed() {
        current = -1
        prefetched.clear()
        loading.visibility = View.VISIBLE
        errorView.visibility = View.GONE

        lifecycleScope.launch {
            try {
                val result = ShortsRepo.feed()
                videos = result.rows.filterIsInstance<Row.Video>()

                if (videos.isEmpty()) {
                    showError(
                        "Belum ada Shorts publik yang ditemukan.\n" +
                            "Ketuk layar ini untuk memuat ulang."
                    )
                    return@launch
                }

                pager.adapter?.notifyDataSetChanged()
                pager.post { loadVideo(0) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showError(
                    "Gagal memuat Shorts:\n${e.javaClass.simpleName}: " +
                        "${e.message?.take(200) ?: ""}\n\nKetuk layar ini untuk mencoba lagi."
                )
            }
        }
    }

    private fun loadVideo(index: Int) {
        val item = videos.getOrNull(index) ?: return
        current = index
        val my = ++generation

        player.stop()
        tried.clear()
        opts = emptyList()

        titleView.text = item.title
        uploaderView.text = item.uploader
        qualityButton.text = qualityLabel()
        loading.visibility = View.VISIBLE
        errorView.visibility = View.GONE
        qualityButton.isEnabled = false

        lifecycleScope.launch {
            try {
                val info = prefetched.remove(item.url) ?: Repo.stream(item.url)
                if (my != generation) return@launch

                val available = buildOpts(info)
                if (available.isEmpty()) {
                    throw IllegalStateException("Stream video tidak tersedia.")
                }

                opts = available
                qualityButton.isEnabled = true
                play(chooseIndex(available), 0L)
                prefetchNext(index)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (my == generation) {
                    showError("Gagal memutar Shorts: ${e.message ?: e.javaClass.simpleName}")
                }
            }
        }
    }

    private fun prefetchNext(index: Int) {
        val next = videos.getOrNull(index + 1) ?: return
        if (prefetched.containsKey(next.url) || !prefetching.add(next.url)) return
        lifecycleScope.launch {
            try {
                prefetched[next.url] = Repo.stream(next.url)
                while (prefetched.size > 4) {
                    prefetched.remove(prefetched.keys.first())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // prefetch gagal: nanti diambil biasa saat Shorts itu dibuka
            } finally {
                prefetching.remove(next.url)
            }
        }
    }

    private fun showError(message: String) {
        loading.visibility = View.GONE
        errorView.text = message
        errorView.visibility = View.VISIBLE
        qualityButton.isEnabled = false
    }

    private fun isProg(stream: Stream): Boolean =
        stream.isUrl && stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP

    private fun heightOf(stream: VideoStream): Int =
        (stream.resolution ?: "").takeWhile { it.isDigit() }.toIntOrNull() ?: 0

    private fun optHeight(o: Opt): Int = o.video?.let { heightOf(it) } ?: 0

    private fun buildOpts(info: StreamInfo): List<Opt> {
        val result = ArrayList<Opt>()

        val audios = info.audioStreams.filter { isProg(it) }
        val audio = audios.filter {
            it.format?.mimeType?.contains("mp4") == true
        }.maxByOrNull { it.averageBitrate }
            ?: audios.maxByOrNull { it.averageBitrate }

        if (audio != null) {
            val grouped = info.videoOnlyStreams
                .filter { isProg(it) }
                .groupBy { heightOf(it) }
                .filterKeys { it in 144..1080 }

            for ((height, streams) in grouped.toSortedMap(compareByDescending { it })) {
                val video = streams.firstOrNull {
                    it.format?.mimeType == "video/mp4"
                } ?: streams.first()

                result.add(Opt("${height}p", video, audio))
            }
        }

        info.videoStreams
            .filter { isProg(it) }
            .sortedByDescending { heightOf(it) }
            .forEach {
                result.add(Opt("${heightOf(it)}p (1 file)", it, null))
            }

        val hls = info.hlsUrl
        if (result.isEmpty() && !hls.isNullOrEmpty()) {
            result.add(Opt("Live (HLS)", null, null, hls))
        }

        return result
    }

    private fun defaultIndex(list: List<Opt>): Int {
        val index = list.indexOfFirst {
            it.audio != null && it.video != null && heightOf(it.video) <= 720
        }
        return if (index >= 0) index else 0
    }

    /** Pilih opsi yang paling dekat dengan [target], utamakan yang tidak melebihi target. */
    private fun pickFor(list: List<Opt>, target: Int): Int {
        var best = -1
        var bestScore = Int.MAX_VALUE
        for (i in list.indices) {
            val h = optHeight(list[i])
            if (h == 0) continue
            var score = Math.abs(h - target)
            if (h > target) score += 10_000
            score = score * 2 + (if (list[i].audio == null) 1 else 0)
            if (score < bestScore) {
                bestScore = score
                best = i
            }
        }
        return if (best >= 0) best else defaultIndex(list)
    }

    private fun chooseIndex(list: List<Opt>): Int =
        if (prefHeight == 0) defaultIndex(list) else pickFor(list, prefHeight)

    private fun progressive(url: String): MediaSource =
        ProgressiveMediaSource.Factory(http)
            .createMediaSource(MediaItem.fromUri(url))

    private fun play(index: Int, position: Long) {
        val option = opts.getOrNull(index) ?: return
        currentOption = index

        val source: MediaSource = when {
            option.hls != null ->
                HlsMediaSource.Factory(http)
                    .createMediaSource(MediaItem.fromUri(option.hls))

            option.video != null && option.audio != null ->
                MergingMediaSource(
                    progressive(option.video.content),
                    progressive(option.audio.content)
                )

            option.video != null -> progressive(option.video.content)
            else -> return
        }

        loading.visibility = View.VISIBLE
        errorView.visibility = View.GONE
        player.setMediaSource(source, position)
        player.prepare()
        player.playWhenReady = true

        qualityButton.text = when {
            option.hls != null -> "Live"
            prefHeight == 0 -> "Auto"
            else -> "${optHeight(option)}p"
        }
    }

    /** Stream ditolak (mis. 403): coba otomatis yang lain, utamakan stream 1 file. */
    private fun tryNext(error: PlaybackException) {
        tried.add(currentOption)
        val next = opts.indices.firstOrNull {
            it !in tried && opts[it].audio == null
        } ?: opts.indices.firstOrNull { it !in tried }

        if (next == null) {
            showError("Semua stream Shorts ini gagal diputar (${error.errorCodeName}).\nGeser ke Shorts berikutnya.")
            return
        }

        play(next, player.currentPosition)
    }

    private fun pickQuality() {
        if (opts.isEmpty()) return

        val labels = listOf("Auto") + opts.map { it.label }
        val selected = if (prefHeight == 0) 0 else currentOption + 1

        AlertDialog.Builder(this)
            .setTitle("Kualitas Shorts (berlaku untuk semua)")
            .setSingleChoiceItems(labels.toTypedArray(), selected) { dialog, choice ->
                prefHeight = if (choice == 0) 0 else optHeight(opts[choice - 1])
                prefs.edit().putInt("height", prefHeight).apply()
                tried.clear()
                val index = if (choice == 0) defaultIndex(opts) else choice - 1
                play(index, player.currentPosition)
                dialog.dismiss()
            }
            .show()
    }

    override fun onStop() {
        super.onStop()
        player.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::player.isInitialized) {
            player.release()
        }
    }
}
