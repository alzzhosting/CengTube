package com.litetube.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import com.litetube.app.databinding.ActivityChannelBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class ChannelActivity : AppCompatActivity() {

    private lateinit var b: ActivityChannelBinding
    private val header = ChannelHeaderAdapter()
    private val rows = RowAdapter(
        onVideo = { v ->
            startActivity(Intent(this, PlayerActivity::class.java).putExtra("url", v.url))
        },
        onChannel = { }
    )
    private var paged: Paged? = null
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityChannelBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.back.setOnClickListener { finish() }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = ConcatAdapter(header, rows)
        b.list.onNearEnd { loadMore() }

        val url = intent.getStringExtra("url")
        if (url.isNullOrEmpty()) {
            finish()
            return
        }

        lifecycleScope.launch {
            try {
                val d = Repo.channel(url)
                b.title.text = d.name
                header.set(d)
                paged = d.videos
                rows.submitList(d.videos.rows)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                b.err.text = "Gagal memuat channel.\n${e.javaClass.simpleName}: ${e.message?.take(200) ?: ""}"
                b.err.visibility = View.VISIBLE
            } finally {
                b.progress.visibility = View.GONE
            }
        }
    }

    private fun loadMore() {
        val p = paged ?: return
        if (!p.hasMore || loading) return
        loading = true
        lifecycleScope.launch {
            try {
                val n = p.more()
                if (n != null) {
                    paged = n
                    rows.submitList((rows.currentList + n.rows).distinctBy { it.key })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
            } finally {
                loading = false
            }
        }
    }
}
