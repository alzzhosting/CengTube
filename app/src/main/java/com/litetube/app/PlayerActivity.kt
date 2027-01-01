package com.litetube.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import com.litetube.app.databinding.ActivityPlayerBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream

class PlayerActivity : AppCompatActivity() {

    /** Satu pilihan kualitas: video gabungan, video+audio terpisah, atau HLS (live). */
    class Opt(
        val label: String,
        val video: VideoStream?,
        val audio: AudioStream?,
        val hls: String? = null
    )

    private lateinit var b: ActivityPlayerBinding
    private lateinit var http: OkHttpDataSource.Factory
    private var player: ExoPlayer? = null
    private var info: StreamInfo? = null
    private var opts: List<Opt> = emptyList()
    private var cur = 0
    private var gen = 0
    private val tried = HashSet<Int>()
    private var manualQuality = false

    private val header = HeaderAdapter(
        onQuality = { pickQuality() },
        onChannel = { openChannel() }
    )
    private val related = RowAdapter(
        onVideo = { v -> load(v.url) },
        onChannel = { c ->
            startActivity(Intent(this, ChannelActivity::class.java).putExtra("url", c.url))
        }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(b.root)

        http = OkHttpDataSource.Factory(Net.client).setUserAgent(Net.UA)

        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = ConcatAdapter(header, related)

        val p = ExoPlayer.Builder(this).build()
        p.playWhenReady = true
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                tryNext(error)
            }
        })
        b.player.player = p
        player = p

        b.player.setFullscreenButtonClickListener { wantFull -> setFull(wantFull) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    setFull(false)
                } else {
                    finish()
                }
            }
        })

        applyLayout(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)

        val url = intent.getStringExtra("url") ?: intent.dataString
        if (url.isNullOrEmpty()) finish() else load(url)
    }

    // ---------- layar penuh ----------
    private fun setFull(on: Boolean) {
        requestedOrientation =
            if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        if (!on) {
            // kembalikan rotasi otomatis setelah layar kembali portrait
            Handler(Looper.getMainLooper()).postDelayed({
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }, 2500)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLayout(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    private fun applyLayout(land: Boolean) {
        val lp = b.playerBox.layoutParams
        val ctl = WindowInsetsControllerCompat(window, window.decorView)
        if (land) {
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            b.list.visibility = View.GONE
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            lp.height = (resources.displayMetrics.widthPixels * 9f / 16f).toInt()
            b.list.visibility = View.VISIBLE
            ctl.show(WindowInsetsCompat.Type.systemBars())
        }
        b.playerBox.layoutParams = lp
    }

    // ---------- memuat video ----------
    private fun load(url: String) {
        val my = ++gen
        player?.stop()
        tried.clear()
        opts = emptyList()
        manualQuality = false
        b.err.visibility = View.GONE
        b.loading.visibility = View.VISIBLE
        header.clear()
        related.submitList(emptyList())

        lifecycleScope.launch {
            try {
                val si = Repo.stream(url)
                if (my != gen) return@launch
                val o = buildOpts(si)
                if (o.isEmpty()) {
                    throw IllegalStateException(
                        "YouTube tidak memberi stream yang bisa diputar untuk video ini."
                    )
                }
                info = si
                opts = o
                cur = defaultIndex(o)
                header.set(si, o[cur].label)
                related.submitList(Repo.rows(si.relatedItems))
                Store.addHistory(
                    Row.Video(
                        title = si.name ?: "",
                        url = si.url,
                        uploader = si.uploaderName ?: "",
                        uploaderUrl = si.uploaderUrl ?: "",
                        thumb = Repo.thumb(si.thumbnails),
                        duration = si.duration,
                        views = si.viewCount,
                        date = ""
                    )
                )
                b.loading.visibility = View.GONE
                play(cur, 0)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (my == gen) {
                    showError("Gagal memuat video\n${e.javaClass.simpleName}: ${e.message?.take(300) ?: ""}")
                }
            }
        }
    }

    private fun showError(msg: String) {
        b.loading.visibility = View.GONE
        b.err.text = msg
        b.err.visibility = View.VISIBLE
    }

    // ---------- pilihan stream ----------
    private fun isProg(s: Stream) = s.isUrl && s.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP

    private fun hOf(v: VideoStream): Int =
        (v.resolution ?: "").takeWhile { it.isDigit() }.toIntOrNull() ?: 0

    private fun buildOpts(si: StreamInfo): List<Opt> {
        val out = ArrayList<Opt>()

        val audios = si.audioStreams.filter { isProg(it) }
        val audio = audios.filter { it.format?.mimeType?.contains("mp4") == true }
            .maxByOrNull { it.averageBitrate }
            ?: audios.maxByOrNull { it.averageBitrate }

        // video-only + audio terpisah (kualitas tinggi)
        if (audio != null) {
            val byH = si.videoOnlyStreams.filter { isProg(it) }
                .groupBy { hOf(it) }
                .filterKeys { it in 144..1080 }
            for ((hh, list) in byH.toSortedMap(compareByDescending<Int> { it })) {
                val pick = list.firstOrNull { it.format?.mimeType == "video/mp4" } ?: list.first()
                out.add(Opt("${hh}p", pick, audio))
            }
        }

        // video gabungan (1 file; paling stabil)
        si.videoStreams.filter { isProg(it) }
            .sortedByDescending { hOf(it) }
            .forEach { out.add(Opt("${hOf(it)}p (1 file)", it, null)) }

        // live / HLS
        val hls = si.hlsUrl
        if (out.isEmpty() && !hls.isNullOrEmpty()) out.add(Opt("Live (HLS)", null, null, hls))

        return out
    }

    private fun defaultIndex(o: List<Opt>): Int {
        val i = o.indexOfFirst { it.audio != null && it.video != null && hOf(it.video) <= 720 }
        return if (i >= 0) i else 0
    }

    private fun prog(url: String): MediaSource =
        ProgressiveMediaSource.Factory(http).createMediaSource(MediaItem.fromUri(url))

    private fun play(i: Int, pos: Long) {
        val p = player ?: return
        val o = opts.getOrNull(i) ?: return
        cur = i
        val v = o.video
        val a = o.audio
        val h = o.hls
        val src: MediaSource = when {
            h != null -> HlsMediaSource.Factory(http).createMediaSource(MediaItem.fromUri(h))
            v != null && a != null -> MergingMediaSource(prog(v.content), prog(a.content))
            v != null -> prog(v.content)
            else -> return
        }
        b.err.visibility = View.GONE
        p.setMediaSource(src, pos)
        p.prepare()
        p.playWhenReady = true
        header.setQuality(o.label)
    }

    /** Jika satu stream ditolak (mis. 403), otomatis coba yang lain; utamakan stream 1 file. */
    private fun tryNext(e: PlaybackException) {
        if (manualQuality) {
            showError("Kualitas yang dipilih gagal diputar. Coba pilih resolusi lain.")
            return
        }
        tried.add(cur)
        val next = opts.indices.firstOrNull { it !in tried && opts[it].audio == null }
            ?: opts.indices.firstOrNull { it !in tried }
        if (next == null) {
            showError(
                "Gagal memutar (${e.errorCodeName}).\nYouTube menolak semua stream untuk video ini.\n" +
                    "Coba video lain, atau update versi NewPipeExtractor."
            )
            return
        }
        play(next, player?.currentPosition ?: 0L)
    }

    private fun pickQuality() {
        if (opts.isEmpty()) return
        val labels = listOf("Auto") + opts.map { it.label }
        val selected = if (manualQuality) cur + 1 else 0
        AlertDialog.Builder(this)
            .setTitle("Kualitas video")
            .setSingleChoiceItems(labels.toTypedArray(), selected) { d, i ->
                tried.clear()
                if (i == 0) {
                    manualQuality = false
                    play(defaultIndex(opts), player?.currentPosition ?: 0L)
                } else {
                    manualQuality = true
                    play(i - 1, player?.currentPosition ?: 0L)
                }
                d.dismiss()
            }
            .show()
    }

    private fun openChannel() {
        val u = info?.uploaderUrl ?: return
        startActivity(Intent(this, ChannelActivity::class.java).putExtra("url", u))
    }

    // ---------- siklus hidup ----------
    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
    }
}
