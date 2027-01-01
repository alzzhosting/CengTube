package com.litetube.app

import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.litetube.app.databinding.ItemChannelBinding
import com.litetube.app.databinding.ItemVideoBinding

class RowAdapter(
    private val onVideo: (Row.Video) -> Unit,
    private val onChannel: (Row.Channel) -> Unit
) : ListAdapter<Row, RecyclerView.ViewHolder>(DIFF) {

    companion object {
        val DIFF = object : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(a: Row, b: Row) = a.key == b.key
            override fun areContentsTheSame(a: Row, b: Row) = a == b
        }
        private const val T_VIDEO = 0
        private const val T_CHANNEL = 1
    }

    override fun getItemViewType(position: Int) =
        if (getItem(position) is Row.Video) T_VIDEO else T_CHANNEL

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inf = LayoutInflater.from(parent.context)
        return if (viewType == T_VIDEO) VideoVH(ItemVideoBinding.inflate(inf, parent, false))
        else ChannelVH(ItemChannelBinding.inflate(inf, parent, false))
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        when (val r = getItem(position)) {
            is Row.Video -> (h as VideoVH).bind(r)
            is Row.Channel -> (h as ChannelVH).bind(r)
        }
    }

    inner class VideoVH(private val b: ItemVideoBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(r: Row.Video) {
            b.thumb.load(r.thumb) { placeholder(ColorDrawable(0xFF272727.toInt())) }
            val d = if (r.live) "LIVE" else Fmt.dur(r.duration)
            b.duration.text = d
            b.duration.visibility = if (d.isEmpty()) View.GONE else View.VISIBLE
            b.title.text = r.title
            b.meta.text = Fmt.meta(r)
            b.root.setOnClickListener { onVideo(r) }
        }
    }

    inner class ChannelVH(private val b: ItemChannelBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(r: Row.Channel) {
            b.avatar.load(r.avatar) { placeholder(ColorDrawable(0xFF272727.toInt())) }
            b.name.text = r.name
            b.info.text = listOf(Fmt.subs(r.subs), r.desc).filter { it.isNotBlank() }
                .joinToString(" \u2022 ")
            Ui.styleSub(b.sub, Store.isSub(r.url))
            b.sub.setOnClickListener {
                Ui.styleSub(b.sub, Store.toggleSub(Store.Sub(r.name, r.url, r.avatar)))
            }
            b.root.setOnClickListener { onChannel(r) }
        }
    }
}
