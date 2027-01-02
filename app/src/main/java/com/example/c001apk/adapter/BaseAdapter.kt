package com.example.c001apk.adapter

import androidx.databinding.ViewDataBinding
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import com.example.c001apk.logic.model.HomeFeedResponse
import com.example.c001apk.diagnostics.WorkProbe

abstract class BaseAdapter<T : ViewDataBinding> :
    ListAdapter<HomeFeedResponse.Data, BaseViewHolder<T>>(HomeFeedDiffCallback()) {

    override fun onBindViewHolder(holder: BaseViewHolder<T>, position: Int) {
        WorkProbe.measure("feed.list.bind") {
            holder.bind(currentList[position])
            holder.dataBinding.executePendingBindings()
        }
    }
}

class HomeFeedDiffCallback : DiffUtil.ItemCallback<HomeFeedResponse.Data>() {
    override fun areItemsTheSame(
        oldItem: HomeFeedResponse.Data,
        newItem: HomeFeedResponse.Data
    ): Boolean {
        // 版本历史（/v6/apk/downloadVersionList）的条目不带 entityId，
        // 不退回 versionId 的话 DiffUtil 会把整列视为同一条，列表只会剩一行
        return (oldItem.entityId ?: oldItem.versionId) == (newItem.entityId ?: newItem.versionId)
    }

    override fun areContentsTheSame(
        oldItem: HomeFeedResponse.Data,
        newItem: HomeFeedResponse.Data
    ): Boolean {
        if (oldItem === newItem) return true
        // 卡片换标题、子项或排版时不一定带 lastupdate，不能当作仅赞数变化。
        if (oldItem.entityType == "card" || newItem.entityType == "card" ||
            oldItem.entityId == "c001apk-search-sort" || newItem.entityId == "c001apk-search-sort"
        ) return oldItem == newItem
        return oldItem.lastupdate == newItem.lastupdate && oldItem.likenum == newItem.likenum &&
            oldItem.userAction?.like == newItem.userAction?.like &&
            oldItem.isFollow == newItem.isFollow && oldItem.isStickTop == newItem.isStickTop
    }

    override fun getChangePayload(
        oldItem: HomeFeedResponse.Data,
        newItem: HomeFeedResponse.Data
    ): Any? {
        if (oldItem.entityType != newItem.entityType || oldItem.entityTemplate != newItem.entityTemplate ||
            oldItem.lastupdate != newItem.lastupdate || oldItem.isStickTop != newItem.isStickTop
        ) return null
        val like = oldItem.likenum != newItem.likenum || oldItem.userAction?.like != newItem.userAction?.like
        val follow = oldItem.isFollow != newItem.isFollow
        return when (newItem.entityType.orEmpty()) {
            "feed", "feed_reply" -> if (like && !follow) true else null
            "contacts", "user" -> if (follow && !like) true else null
            else -> null
        }
    }

}
