package com.litetube.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.chip.Chip
import com.litetube.app.databinding.ActivityMainBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private enum class Mode { HOME, SEARCH, SUBS, LIB }

    private lateinit var b: ActivityMainBinding

    private val cats = listOf(
        "Populer" to "video populer hari ini",
        "Musik" to "musik terbaru",
        "Gaming" to "gameplay gaming",
        "Berita" to "berita terkini",
        "Film" to "trailer film terbaru",
        "Olahraga" to "highlight sepak bola",
        "Teknologi" to "review gadget teknologi",
        "Kuliner" to "resep masakan",
        "Live" to "live streaming"
    )

    private var mode = Mode.HOME
    private var cat = 0
    private var subsTab = 0
    private var paged: Paged? = null
    private var loading = false
    private var gen = 0
    private var job: Job? = null

    private val adapter = RowAdapter(
        onVideo = { v ->
            startActivity(Intent(this, PlayerActivity::class.java).putExtra("url", v.url))
        },
        onChannel = { c ->
            startActivity(Intent(this, ChannelActivity::class.java).putExtra("url", c.url))
        }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.list.setHasFixedSize(true)
        b.list.setItemViewCacheSize(12)
        (b.list.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        b.list.onNearEnd { loadMore() }

        b.swipe.setColorSchemeColors(Color.RED)
        b.swipe.setProgressBackgroundColorSchemeColor(0xFF272727.toInt())
        b.swipe.setOnRefreshListener { reload() }

        b.search.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) {
                doSearch()
                true
            } else false
        }
        b.search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b4: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                b.clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
        })
        b.clear.setOnClickListener {
            b.search.setText("")
            b.search.requestFocus()
        }

        b.nav.setOnItemSelectedListener { item ->
            if (item.itemId == R.id.nav_shorts) {
                // Shorts membuka layar sendiri; jangan ubah tab yang sedang aktif
                startActivity(Intent(this, ShortsActivity::class.java))
                false
            } else {
                when (item.itemId) {
                    R.id.nav_home -> showHome()
                    R.id.nav_subs -> showSubs()
                    R.id.nav_lib -> showLib()
                }
                true
            }
        }
        b.nav.setOnItemReselectedListener { item ->
            if (item.itemId == R.id.nav_home && mode == Mode.SEARCH) showHome()
            else b.list.smoothScrollToPosition(0)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (mode == Mode.SEARCH) {
                    showHome()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        showHome()
    }

    override fun onResume() {
        super.onResume()
        // segarkan daftar lokal setelah kembali dari pemutar/channel
        if (mode == Mode.LIB) {
            adapter.submitList(Store.history())
        } else if (mode == Mode.SUBS && subsTab == 1) {
            adapter.submitList(subRows())
        }
    }

    // ---------- mode ----------
    private fun showHome() {
        mode = Mode.HOME
        b.search.setText("")
        setChips(cats.map { it.first }, cat) { cat = it; loadHome() }
        loadHome()
    }

    private fun loadHome() = start { Repo.search(cats[cat].second, "videos") }

    private fun showSubs() {
        mode = Mode.SUBS
        setChips(listOf("Terbaru", "Channel"), subsTab) { subsTab = it; loadSubs() }
        loadSubs()
    }

    private fun subRows(): List<Row> =
        Store.subs().map { Row.Channel(it.name, it.url, it.avatar, -1, "") }

    private fun loadSubs() = start {
        if (subsTab == 1) Paged(subRows()) else Repo.feed(Store.subs())
    }

    private fun showLib() {
        mode = Mode.LIB
        setChips(listOf("Riwayat", "Hapus riwayat"), 0) { i ->
            if (i == 1) {
                Store.clearHistory()
                showLib()
            }
        }
        start { Paged(Store.history()) }
    }

    private fun doSearch() {
        val q = b.search.text.toString().trim()
        if (q.isEmpty()) return
        Ui.hideKeyboard(this)
        mode = Mode.SEARCH
        setChips(emptyList(), 0) {}
        start { Repo.search(q, "all") }
    }

    private fun reload() {
        when (mode) {
            Mode.HOME -> loadHome()
            Mode.SEARCH -> doSearch()
            Mode.SUBS -> loadSubs()
            Mode.LIB -> showLib()
        }
    }

    // ---------- chip ----------
    private fun setChips(labels: List<String>, sel: Int, onSel: (Int) -> Unit) {
        b.chips.removeAllViews()
        b.chipScroll.visibility = if (labels.isEmpty()) View.GONE else View.VISIBLE
        labels.forEachIndexed { i, t ->
            val c = layoutInflater.inflate(R.layout.chip_cat, b.chips, false) as Chip
            c.id = View.generateViewId()
            c.text = t
            c.isChecked = i == sel
            c.setOnClickListener { onSel(i) }
            b.chips.addView(c)
        }
    }

    // ---------- pemuatan ----------
    private fun emptyText(): String = when (mode) {
        Mode.SUBS ->
            if (subsTab == 0) "Belum ada video.\nBuka sebuah channel lalu tekan Berlangganan."
            else "Belum ada channel yang dilanggan."
        Mode.LIB -> "Riwayat kosong."
        else -> "Tidak ada hasil."
    }

    private fun start(block: suspend () -> Paged) {
        job?.cancel()
        val my = ++gen
        loading = true
        paged = null
        adapter.submitList(emptyList())
        b.empty.visibility = View.GONE
        if (!b.swipe.isRefreshing) b.progress.visibility = View.VISIBLE

        job = lifecycleScope.launch {
            try {
                val p = block()
                if (my != gen) return@launch
                paged = p
                adapter.submitList(p.rows)
                b.empty.text = emptyText()
                b.empty.visibility = if (p.rows.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (my == gen) {
                    b.empty.text = "Gagal memuat.\n${e.javaClass.simpleName}: " +
                        "${e.message?.take(200) ?: ""}\n\nTarik ke bawah untuk mencoba lagi."
                    b.empty.visibility = View.VISIBLE
                }
            } finally {
                if (my == gen) {
                    loading = false
                    b.progress.visibility = View.GONE
                    b.swipe.isRefreshing = false
                }
            }
        }
    }

    private fun loadMore() {
        val p = paged ?: return
        if (!p.hasMore || loading) return
        loading = true
        val my = gen
        lifecycleScope.launch {
            try {
                val n = p.more()
                if (my == gen && n != null) {
                    paged = n
                    adapter.submitList((adapter.currentList + n.rows).distinctBy { it.key })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // abaikan; pengguna bisa scroll lagi
            } finally {
                if (my == gen) loading = false
            }
        }
    }
}
