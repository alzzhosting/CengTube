package com.litetube.app

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.litetube.app.databinding.ItemChannelHeaderBinding
import com.litetube.app.databinding.ItemPlayerHeaderBinding
import org.schabi.newpipe.extractor.stream.StreamInfo

/** Header halaman pemutar: judul, channel, kualitas, deskripsi. */
class HeaderAdapter(
    private val onQuality: () -> Unit,
    private val onChannel: () -> Unit
) : RecyclerView.Adapter<HeaderAdapter.VH>() {

    class VH(val b: ItemPlayerHeaderBinding) : RecyclerView.ViewHolder(b.root)

    private var si: StreamInfo? = null
    private var quality = ""
    private var expanded = false

    override fun getItemCount() = if (si == null) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemPlayerHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: VH, position: Int) {
        val s = si ?: return
        val b = h.b
        b.title.text = s.name
        b.meta.text = listOf(Fmt.views(s.viewCount), s.textualUploadDate ?: "")
            .filter { it.isNotBlank() }.joinToString(" \u2022 ")
        b.channelName.text = s.uploaderName ?: ""
        b.channelSubs.text = Fmt.subs(s.uploaderSubscriberCount)
        b.avatar.load(Repo.thumb(s.uploaderAvatars))
        b.likes.text = if (s.likeCount >= 0) "\uD83D\uDC4D ${Fmt.compact(s.likeCount)}" else ""
        b.quality.text = "\u2699  $quality"
        b.quality.setOnClickListener { onQuality() }

        val sub = Store.Sub(s.uploaderName ?: "", s.uploaderUrl ?: "", Repo.thumb(s.uploaderAvatars))
        Ui.styleSub(b.subscribe, Store.isSub(sub.url))
        b.subscribe.setOnClickListener { Ui.styleSub(b.subscribe, Store.toggleSub(sub)) }
        b.channelRow.setOnClickListener { onChannel() }

        b.desc.text = Ui.descText(s.description)
        b.desc.maxLines = if (expanded) Int.MAX_VALUE else 3
        b.descCard.setOnClickListener {
            expanded = !expanded
            b.desc.maxLines = if (expanded) Int.MAX_VALUE else 3
        }
    }

    fun set(s: StreamInfo, q: String) {
        val had = si != null
        si = s
        quality = q
        expanded = false
        if (had) notifyItemChanged(0) else notifyItemInserted(0)
    }

    fun setQuality(q: String) {
        quality = q
        if (si != null) notifyItemChanged(0)
    }

    fun clear() {
        if (si != null) {
            si = null
            notifyItemRemoved(0)
        }
    }
}

/** Header halaman channel. */
class ChannelHeaderAdapter : RecyclerView.Adapter<ChannelHeaderAdapter.VH>() {

    class VH(val b: ItemChannelHeaderBinding) : RecyclerView.ViewHolder(b.root)

    private var d: Repo.ChannelData? = null

    override fun getItemCount() = if (d == null) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemChannelHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = d ?: return
        val b = h.b
        b.avatar.load(c.avatar)
        b.name.text = c.name
        b.subs.text = Fmt.subs(c.subs)
        b.desc.text = c.desc
        b.desc.visibility = if (c.desc.isBlank()) android.view.View.GONE else android.view.View.VISIBLE
        val sub = Store.Sub(c.name, c.url, c.avatar)
        Ui.styleSub(b.subscribe, Store.isSub(sub.url))
        b.subscribe.setOnClickListener { Ui.styleSub(b.subscribe, Store.toggleSub(sub)) }
    }

    fun set(data: Repo.ChannelData) {
        val had = d != null
        d = data
        if (had) notifyItemChanged(0) else notifyItemInserted(0)
    }
}
