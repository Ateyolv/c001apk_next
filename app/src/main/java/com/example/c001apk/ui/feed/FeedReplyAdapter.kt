package com.example.c001apk.ui.feed

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.example.c001apk.R
import com.example.c001apk.adapter.ItemListener
import com.example.c001apk.databinding.ItemFeedContentReplyItemBinding
import com.example.c001apk.databinding.ItemFeedReplyPreviewBinding
import com.example.c001apk.logic.model.Like
import com.example.c001apk.logic.model.TotalReplyResponse
import com.example.c001apk.util.SpannableStringBuilderUtil
import com.example.c001apk.diagnostics.WorkProbe
import com.example.c001apk.util.dp
import com.example.c001apk.view.SelectableLinkMovementMethod
import com.google.android.material.color.MaterialColors

class FeedReplyAdapter(
    private val listener: ItemListener
) : ListAdapter<TotalReplyResponse.Data, FeedReplyAdapter.ViewHolder>(FeedReplyDiffCallback()) {

    class ViewHolder(val binding: ItemFeedContentReplyItemBinding, private val listener: ItemListener) :
        RecyclerView.ViewHolder(binding.root) {
        private var preview: ItemFeedReplyPreviewBinding? = null
        private var rows: List<TotalReplyResponse.Data> = emptyList()

        init {
            binding.listener = listener
            itemView.setOnClickListener {
                val reply = binding.data ?: return@setOnClickListener
                listener.onReply(
                    reply.id, reply.uid, reply.uid, reply.userInfo.username,
                    bindingAdapterPosition, null
                )
            }
            binding.expand.setOnClickListener {
                val reply = binding.data ?: return@setOnClickListener
                listener.onExpand(it, reply.id, reply.uid, reply.message, bindingAdapterPosition, null)
            }
        }

        // 首次有内容时才把预览卡片加到原 ConstraintLayout，由父布局解析 XML 里的约束。
        private fun createPreview(): ItemFeedReplyPreviewBinding {
            val context = itemView.context
            val card = ItemFeedReplyPreviewBinding.inflate(
                LayoutInflater.from(context), itemView as ViewGroup, true
            )
            if (itemView.layoutParams is StaggeredGridLayoutManager.LayoutParams) {
                card.root.setCardBackgroundColor(
                    MaterialColors.getColor(context, android.R.attr.windowBackground, 0)
                )
            }
            card.totalReply.setOnClickListener {
                val reply = binding.data ?: return@setOnClickListener
                listener.showTotalReply(reply.id, reply.uid, bindingAdapterPosition, null)
            }
            preview = card
            return card
        }

        private fun createRow(parent: ViewGroup, index: Int): TextView {
            val text = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_feed_content_reply_to_reply_item, parent, false) as TextView
            SelectableLinkMovementMethod.applyTo(text)
            text.highlightColor = ColorUtils.setAlphaComponent(
                MaterialColors.getColor(parent.context, androidx.appcompat.R.attr.colorPrimaryDark, 0), 128
            )
            text.setOnClickListener {
                val reply = binding.data ?: return@setOnClickListener
                val row = rows.getOrNull(index) ?: return@setOnClickListener
                listener.onReply(row.id, reply.uid, row.uid, row.username, bindingAdapterPosition, index)
            }
            parent.addView(text, index)
            return text
        }

        @SuppressLint("SetTextI18n")
        fun bindReplyRows(reply: TotalReplyResponse.Data) {
            rows = reply.replyRows.orEmpty()
            val hasMore = (reply.replyRowsMore ?: 0) != 0
            val visible = rows.isNotEmpty() || hasMore
            val card = preview ?: if (visible) createPreview() else return
            card.root.isVisible = visible
            // “查看更多”始终在最后，只有前面的文本行参与复用。
            val container = card.linearLayout
            val oldCount = container.childCount - 1
            if (oldCount > rows.size) container.removeViews(rows.size, oldCount - rows.size)
            rows.forEachIndexed { index, row ->
                val text = if (index < oldCount) container.getChildAt(index) as TextView
                    else createRow(container, index)
                text.text = SpannableStringBuilderUtil.setText(
                    text.context, row.message, text.textSize, row.picArr
                ) {
                    listener.showTotalReply(reply.id, reply.uid, bindingAdapterPosition, null, true)
                }
            }
            card.totalReply.isVisible = hasMore
            if (hasMore) card.totalReply.text = "查看更多回复(${reply.replynum})"
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemFeedContentReplyItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        binding.root.apply {
            if (layoutParams is StaggeredGridLayoutManager.LayoutParams) {
                background = parent.context.getDrawable(R.drawable.text_card_bg)
                foreground = parent.context.getDrawable(R.drawable.selector_bg_12_trans)
                setPadding(10.dp)
            } else {
                foreground = parent.context.getDrawable(R.drawable.selector_bg_trans)
                setPadding(15.dp, 12.dp, 15.dp, 12.dp)
            }
        }
        return ViewHolder(binding, listener)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) =
        WorkProbe.measure("reply.feed.bind") { bindFull(holder, position) }

    private fun bindFull(holder: ViewHolder, position: Int) {
        val reply = getItem(position)
        holder.binding.data = reply
        holder.binding.likeData = Like(reply.likenum, reply.userAction?.like ?: 0)
        holder.bindReplyRows(reply)
        holder.binding.executePendingBindings()
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) =
        WorkProbe.measure("reply.feed.payload") { bindPayload(holder, position, payloads) }

    private fun bindPayload(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) return bindFull(holder, position)
        var likes = false
        var preview = false
        for (payload in payloads) {
            when (payload) {
                ReplyChange.LIKE -> likes = true
                ReplyChange.PREVIEW -> preview = true
                ReplyChange.BOTH -> {
                    likes = true
                    preview = true
                }
                else -> return bindFull(holder, position)
            }
        }
        val reply = getItem(position)
        if (likes) holder.binding.likeData = Like(reply.likenum, reply.userAction?.like ?: 0)
        if (preview) holder.bindReplyRows(reply)
        holder.binding.executePendingBindings()
    }
}

// 主体有变化（包括置顶标记、头像或回复总数）时，不能只更新赞数或预览。
internal fun TotalReplyResponse.Data.sameReplyBody(other: TotalReplyResponse.Data): Boolean =
    id == other.id && uid == other.uid && entityType == other.entityType &&
        username == other.username && userInfo == other.userInfo && userAvatar == other.userAvatar &&
        message == other.message && pic == other.pic && picArr == other.picArr &&
        dateline == other.dateline && replynum == other.replynum

internal fun TotalReplyResponse.Data.sameLikes(other: TotalReplyResponse.Data): Boolean =
    likenum == other.likenum && userAction?.like == other.userAction?.like

private enum class ReplyChange { LIKE, PREVIEW, BOTH }

class FeedReplyDiffCallback : DiffUtil.ItemCallback<TotalReplyResponse.Data>() {
    override fun areItemsTheSame(oldItem: TotalReplyResponse.Data, newItem: TotalReplyResponse.Data) =
        oldItem.id == newItem.id

    private fun samePreview(oldItem: TotalReplyResponse.Data, newItem: TotalReplyResponse.Data) =
        oldItem.replyRowsMore == newItem.replyRowsMore && oldItem.replyRows == newItem.replyRows

    override fun areContentsTheSame(oldItem: TotalReplyResponse.Data, newItem: TotalReplyResponse.Data) =
        oldItem === newItem || (oldItem.sameLikes(newItem) && oldItem.sameReplyBody(newItem) &&
            samePreview(oldItem, newItem))

    override fun getChangePayload(oldItem: TotalReplyResponse.Data, newItem: TotalReplyResponse.Data): Any? {
        if (!oldItem.sameReplyBody(newItem)) return null
        val likes = !oldItem.sameLikes(newItem)
        val preview = !samePreview(oldItem, newItem)
        return when {
            likes && preview -> ReplyChange.BOTH
            likes -> ReplyChange.LIKE
            preview -> ReplyChange.PREVIEW
            else -> null
        }
    }
}
