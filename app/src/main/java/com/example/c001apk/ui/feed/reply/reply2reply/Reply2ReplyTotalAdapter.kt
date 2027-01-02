package com.example.c001apk.ui.feed.reply.reply2reply

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.setPadding
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.example.c001apk.BR
import com.example.c001apk.R
import com.example.c001apk.adapter.ItemListener
import com.example.c001apk.adapter.PopClickListener
import com.example.c001apk.databinding.ItemReplyToReplyItemBinding
import com.example.c001apk.logic.model.Like
import com.example.c001apk.logic.model.TotalReplyResponse
import com.example.c001apk.ui.feed.sameLikes
import com.example.c001apk.ui.feed.sameReplyBody
import com.example.c001apk.util.PrefManager
import com.example.c001apk.util.dp
import com.example.c001apk.diagnostics.WorkProbe


class Reply2ReplyTotalAdapter(
    private val listener: ItemListener
) : ListAdapter<TotalReplyResponse.Data, Reply2ReplyTotalAdapter.ReplyViewHolder>(
    Reply2ReplyDiffCallback()
) {

    class ReplyViewHolder(
        val binding: ItemReplyToReplyItemBinding,
        private val listener: ItemListener
    ) :
        RecyclerView.ViewHolder(binding.root) {
        private var rId: String = ""
        private var rUid: String = ""
        private var username: String = ""

        init {
            itemView.setOnClickListener {
                listener.onReply(
                    rId,
                    rUid,
                    rUid,
                    username,
                    bindingAdapterPosition,
                    null
                )
            }

            binding.expand.setOnClickListener {
                PopupMenu(it.context, it).apply {
                    menuInflater.inflate(R.menu.feed_reply_menu, menu).apply {
                        menu.findItem(R.id.copy)?.isVisible = false
                        menu.findItem(R.id.delete)?.isVisible = PrefManager.uid == rUid
                        menu.findItem(R.id.report)?.isVisible = PrefManager.isLogin
                    }
                    setOnMenuItemClickListener(
                        PopClickListener(
                            listener,
                            it.context,
                            "feed_reply",
                            rId,
                            rUid,
                            bindingAdapterPosition
                        )
                    )
                    show()
                }
            }
        }

        fun bind(reply: TotalReplyResponse.Data) {

            rId = reply.id
            rUid = reply.uid
            username = reply.userInfo.username

            binding.setVariable(
                BR.likeData,
                Like(
                    reply.likenum,
                    reply.userAction?.like ?: 0
                )
            )
            binding.setVariable(BR.data, reply)
            binding.setVariable(BR.listener, listener)
            binding.executePendingBindings()
        }
    }

    // 只有首条原评论的样式不同；按位置分型会让回收池为每一层单独留一组 View。
    private companion object {
        const val ORIGINAL = 0
        const val REPLY = 1
    }

    override fun getItemViewType(position: Int) = if (position == 0) ORIGINAL else REPLY

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ReplyViewHolder {
        val binding = ItemReplyToReplyItemBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        binding.root.apply {
            if (layoutParams is StaggeredGridLayoutManager.LayoutParams) {
                if (viewType == ORIGINAL) {
                    setBackgroundColor(Color.TRANSPARENT)
                } else {
                    background = parent.context.getDrawable(R.drawable.text_card_bg)
                    foreground = parent.context.getDrawable(R.drawable.selector_bg_12_trans)
                    setPadding(10.dp)
                }
            } else {
                if (viewType == ORIGINAL) {
                    setBackgroundColor(Color.TRANSPARENT)
                } else {
                    setBackgroundColor(parent.context.getColor(R.color.home_card_background_color))
                }
                foreground = parent.context.getDrawable(R.drawable.selector_bg_trans)
                setPadding(15.dp, 12.dp, 15.dp, 12.dp)
            }
        }
        return ReplyViewHolder(binding, listener)
    }

    override fun onBindViewHolder(holder: ReplyViewHolder, position: Int) =
        WorkProbe.measure("reply.total.bind") { holder.bind(currentList[position]) }

    override fun onBindViewHolder(
        holder: ReplyViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) = WorkProbe.measure("reply.total.payload") {
        if (payloads.isEmpty() || payloads.any { it != true }) {
            holder.bind(currentList[position])
        } else {
            val reply = getItem(position)
            holder.binding.likeData = Like(reply.likenum, reply.userAction?.like ?: 0)
            holder.binding.executePendingBindings()
        }
    }
}

class Reply2ReplyDiffCallback : DiffUtil.ItemCallback<TotalReplyResponse.Data>() {
    override fun areItemsTheSame(oldItem: TotalReplyResponse.Data, newItem: TotalReplyResponse.Data) =
        oldItem.id == newItem.id

    override fun areContentsTheSame(oldItem: TotalReplyResponse.Data, newItem: TotalReplyResponse.Data) =
        oldItem === newItem || oldItem.sameLikes(newItem) && oldItem.sameReplyBody(newItem)

    override fun getChangePayload(oldItem: TotalReplyResponse.Data, newItem: TotalReplyResponse.Data): Any? =
        if (!oldItem.sameLikes(newItem) && oldItem.sameReplyBody(newItem)) true else null
}

interface ReplyRefreshListener {
    fun onRefreshReply(listType: String)
}