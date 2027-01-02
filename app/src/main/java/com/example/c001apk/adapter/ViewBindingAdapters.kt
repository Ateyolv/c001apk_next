package com.example.c001apk.adapter

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.text.Html
import android.view.LayoutInflater
import android.widget.ImageView
import android.widget.LinearLayout
import android.view.View
import android.widget.TextView
import com.bumptech.glide.Glide
import androidx.core.text.method.LinkMovementMethodCompat
import androidx.core.view.isVisible
import androidx.databinding.BindingAdapter
import com.example.c001apk.R
import com.example.c001apk.constant.Constants
import com.example.c001apk.diagnostics.WorkProbe
import com.example.c001apk.logic.model.FeedArticleContentBean
import com.example.c001apk.logic.model.HomeFeedResponse
import com.example.c001apk.logic.model.UserProfileResponse
import com.example.c001apk.util.ImageUtil
import com.example.c001apk.util.NetWorkUtil
import com.example.c001apk.util.PrefManager
import com.example.c001apk.util.SpannableStringBuilderUtil
import com.example.c001apk.util.VerifyBadge
import com.example.c001apk.util.dp
import com.example.c001apk.view.LinkTextView
import com.example.c001apk.view.ninegridimageview.NineGridImageView
import com.google.android.material.color.MaterialColors

@BindingAdapter("setExtraPic")
fun setExtraPic(imageView: ImageView, extraPic: String?) {
    if (extraPic.isNullOrEmpty())
        imageView.apply {
            Glide.with(this).clear(this)
            setBackgroundColor(
                MaterialColors.getColor(
                    imageView.context,
                    androidx.appcompat.R.attr.colorPrimary,
                    0
                )
            )
            val link = imageView.context.getDrawable(R.drawable.ic_link)
            link?.setTint(
                MaterialColors.getColor(
                    imageView.context,
                    com.google.android.material.R.attr.colorOnPrimary,
                    0
                )
            )
            setImageDrawable(link)
        }
    else {
        ImageUtil.showIMG(imageView, extraPic)
    }
}

@BindingAdapter("setFeedFooter")
fun setFeedFooter(textView: TextView, data: HomeFeedResponse.Data?) {
    val sb = StringBuilder()
    val loc = data?.ipLocation?.trim().orEmpty()
    if (loc.isNotEmpty()) sb.append("发布于 ").append(loc)

    val read = data?.readNum ?: 0
    if (read > 0) {
        if (sb.isNotEmpty()) sb.append(" · ")
        sb.append(
            when {
                read >= 10000 -> "%.1f万".format(read / 10000f).replace(".0万", "万")
                else -> read.toString()
            }
        ).append("浏览")
    }

    if (data?.isModified == 1) {
        if (sb.isNotEmpty()) sb.append(" · ")
        sb.append("已编辑")
    }

    textView.text = sb.toString()
    textView.visibility = if (sb.isEmpty()) View.GONE else View.VISIBLE
}

@BindingAdapter("followAuthor", "followUid", "followListener")
fun bindAuthorFollow(view: TextView, state: Int, uid: String?, listener: ItemListener?) {
    val target = uid.takeIf { listener?.showAuthorFollow == true }
    val cloudFollowed = if (state == Constants.FOLLOW_AUTHOR_UNKNOWN) null else state == 1
    com.example.c001apk.ui.follow.FollowButton.bind(view, target, cloudFollowed, followedText = "取消关注", tintText = true) {
        target?.let { author -> listener?.onFollowUser(author, if (it) 1 else 0) }
    }
}

@BindingAdapter("followLoading", "followUid", "followListener")
fun followLoading(view: View, state: Int, uid: String?, listener: ItemListener?) {
    view.isVisible = listener?.showAuthorFollow == true && PrefManager.saveFollowToCloud &&
        PrefManager.canFollowUser(uid) && state == Constants.FOLLOW_AUTHOR_UNKNOWN
}

/**
 * 头像右下角的认证角标，没有认证就 GONE。
 *
 * 收拆开的三个字段而不是整个 userInfo：详情页顶栏那一行只有 username / avatar，
 * 手里没有 userInfo 对象可传。
 */
@BindingAdapter(value = ["verifyUid", "verifyIcon", "verifyStatus"], requireAll = false)
fun setVerifyBadge(imageView: ImageView, uid: String?, icon: String?, status: Int?) =
    VerifyBadge.applyTo(imageView, uid, icon, status)

/**
 * 用户卡片（搜索用户 / 关注粉丝 / 黑名单共用 item_search_user）的头像角标。
 *
 * 那三处的头像是三个来源，优先级得跟 UserViewHolder 的分支顺序一致：两个 userInfo 都在时
 * 认 userInfo，只有 fUserInfo 时认它，最后才是 Data 自己的扁平字段 —— 用户搜索返回的实体
 * 就是这个形状，verify_* 跟 uid / username 平级。
 */
@BindingAdapter("verifyUserData")
fun setVerifyUserData(imageView: ImageView, data: HomeFeedResponse.Data?) {
    val user = when {
        data?.userInfo != null && data.fUserInfo != null -> data.userInfo
        data?.fUserInfo != null -> data.fUserInfo
        else -> null
    }
    VerifyBadge.applyTo(
        imageView,
        user?.uid ?: data?.uid,
        user?.verifyIcon ?: data?.verifyIcon,
        user?.verifyStatus ?: data?.verifyStatus,
    )
}

/**
 * 个人主页的认证行：角标 + 文字，认证文字只在这里出现（列表 / 详情页只挂头像角标）。
 *
 * 绑整行而不是绑文字：角标要和头像右下角那枚同色，文字又得能顶成本地特例的文案，
 * 两者都吃同一份判定，写在一处省得各判一遍。
 */
@BindingAdapter("verifyTitle")
fun setVerifyTitle(row: View, data: UserProfileResponse.Data?) {
    val title = VerifyBadge.title(data?.uid, data?.verifyTitle)
    row.isVisible = !title.isNullOrEmpty()
    if (title.isNullOrEmpty()) return
    row.findViewById<TextView>(R.id.verifyTitleText)?.text = title
    row.findViewById<ImageView>(R.id.verifyTitleBadge)?.backgroundTintList =
        ColorStateList.valueOf(VerifyBadge.badgeColor(row.context, data?.uid, data?.verifyIcon))
}

@BindingAdapter("setArticleImage")
fun setArticleImage(
    imageView: NineGridImageView,
    setArticleImage: FeedArticleContentBean.Data,
) {
    setNineGridImage(imageView, setArticleImage.url, true)
}

/**
 * 图文详情的封面。列表项里只有一个 messageCover 裸地址，作为整页头图要顶在作者行下面，
 * 所以按原图取（清晰优先），排版宽高仍靠 url 里的 `@WxH` 提示算。
 */
@BindingAdapter("setFeedCover")
fun setFeedCover(imageView: NineGridImageView, cover: String?) {
    setNineGridImage(imageView, cover, false)
}

private fun setNineGridImage(imageView: NineGridImageView, url: String?, thumbnail: Boolean) {
    if (url.isNullOrEmpty()) {
        imageView.setUrlList(emptyList())
        return
    }
    val urlList = listOf(if (thumbnail) "$url.s.jpg" else url)
    imageView.isCompress = true
    imageView.setUrlList(urlList)
}

@BindingAdapter(value = ["targetRow", "relationRows", "isFeedContent"], requireAll = true)
fun setRows(
    linearLayout: LinearLayout,
    targetRow: HomeFeedResponse.TargetRow?,
    relationRows: ArrayList<HomeFeedResponse.RelationRows>?,
    isFeedContent: Boolean?
) = WorkProbe.measureFeedRowAdapter("feed.row.flush.relatedRows") {
    // 同一位置复用已有胶囊，只补齐/移除差额。绑定时总是更新图片和点击目标。
    val rows = relationRows.orEmpty()
    val target = targetRow?.takeIf { it.id != null && relationRows != null }
    val offset = if (target == null) 0 else 1
    val count = rows.size + offset
    val context = linearLayout.context
    while (linearLayout.childCount > count) {
        val index = linearLayout.childCount - 1
        val icon = linearLayout.getChildAt(index).findViewById<ImageView>(R.id.iconMiniScrollCard)
        Glide.with(icon).clear(icon)
        linearLayout.removeViewAt(index)
    }
    for (index in 0 until count) {
        val row = if (index == 0 && target != null) {
            HomeFeedResponse.RelationRows(
                requireNotNull(target.id), target.logo, target.title, target.url, target.targetType.toString()
            )
        } else rows[index - offset]
        val view = linearLayout.getChildAt(index) ?: LayoutInflater.from(context).inflate(
            R.layout.item_home_icon_mini_scroll_card_item, linearLayout, false
        ).also {
            if (isFeedContent == true) it.setBackgroundResource(R.drawable.round_corners_20)
            if (index > 0) (it.layoutParams as LinearLayout.LayoutParams).marginStart = 5.dp
            linearLayout.addView(it)
        }
        view.findViewById<TextView>(R.id.title).text = row.title
        val icon = view.findViewById<ImageView>(R.id.iconMiniScrollCard)
        if (row.logo.isNullOrEmpty()) {
            Glide.with(icon).clear(icon)
            icon.setImageDrawable(null)
        } else ImageUtil.showIMG(icon, row.logo)
        view.setOnClickListener {
            NetWorkUtil.openLinkDyh(row.entityType, context, row.url, row.id, row.title)
        }
    }
}

@BindingAdapter(value = ["pic", "picArr", "feedType"], requireAll = true)
fun setGridView(
    imageView: NineGridImageView,
    pic: String?,
    picArr: List<String>?,
    feedType: String?
) = WorkProbe.measureFeedRowAdapter("feed.row.flush.grid") {
    if (picArr.isNullOrEmpty()) {
        imageView.setUrlList(emptyList())
        imageView.isVisible = false
        return@measureFeedRowAdapter
    }
    imageView.isVisible = true
    val useCover = feedType == "feedArticle" || feedType == "trade"
    val primary = pic?.takeIf { it.isNotEmpty() } ?: picArr[0]
    val landscapeCover = useCover && ImageUtil.getImageLp(primary).let { it.first > it.second }
    val urls = if (landscapeCover) {
        listOf("$primary.s.jpg")
    } else {
        picArr.map { "$it.s.jpg" }
    }
    imageView.setUrlList(urls)
}

// 每个 TextView 独占自己的 drawable。复用时通常只变数字，不必反复装载矢量图、
// 重设 compound drawables 并请求布局；同一个 View 变更字号或图标时仍要更新尺寸。
private class ActionIcon(val resource: Int, val drawable: Drawable, var color: Int)

private fun TextView.bindActionIcon(resource: Int, active: Boolean) {
    val color = if (active) MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, 0)
        else context.getColor(android.R.color.darker_gray)
    val size = textSize.toInt()
    val old = getTag(R.id.action_icon_binding) as? ActionIcon
    if (old == null || old.resource != resource) {
        val icon = context.getDrawable(resource)?.mutate() ?: return
        icon.setBounds(0, 0, size, size)
        icon.setTint(color)
        setCompoundDrawables(icon, null, null, null)
        setTag(R.id.action_icon_binding, ActionIcon(resource, icon, color))
    } else {
        if (old.color != color) {
            old.drawable.setTint(color)
            old.color = color
        }
        if (old.drawable.bounds.width() != size) {
            old.drawable.setBounds(0, 0, size, size)
            setCompoundDrawables(old.drawable, null, null, null)
        }
    }
    if (currentTextColor != color) setTextColor(color)
}

@BindingAdapter("setLike")
fun setLike(textView: TextView, isLike: Int?) {
    if (isLike != null) textView.bindActionIcon(R.drawable.ic_like, isLike == 1)
}

@BindingAdapter("setFavorite")
fun setFavorite(textView: TextView, isFavorite: Boolean?) {
    textView.bindActionIcon(R.drawable.ic_feed_favorite, isFavorite == true)
}

@BindingAdapter(
    value = ["customText", "icon", "isHtml", "isRichText"], requireAll = false
)
fun setCustomText(
    textView: TextView,
    customText: String?,
    icon: Drawable?,
    isHtml: Boolean?,
    isRichText: Boolean?
) = WorkProbe.measureFeedRowAdapter("feed.row.flush.customText") {
    icon?.let {
        val size = textView.textSize.toInt()
        icon.setBounds(0, 0, size, size)
        textView.setCompoundDrawables(icon, null, null, null)
    }

    textView.text =
        if (isHtml == true && !customText.isNullOrEmpty()) Html.fromHtml(
            customText,
            Html.FROM_HTML_MODE_COMPACT
        ) else if (isRichText == true && !customText.isNullOrEmpty()) {
            textView.movementMethod = LinkTextView.LocalLinkMovementMethod.instance
            SpannableStringBuilderUtil.setText(
                textView.context,
                customText,
                textView.textSize,
                null,
                // ★ 给 markdown 表格用的可用宽度：拿得到实际宽度就用实际的 ✓
                //   拿不到（首次 bind 还没布局）就按屏幕宽估一个 ✓
                availWidth = run {
                    val w = textView.width - textView.paddingStart - textView.paddingEnd
                    if (w > 0) w else {
                        val dm = textView.resources.displayMetrics
                        (dm.widthPixels - (dm.density * 56).toInt()).coerceAtLeast(240)
                    }
                }
            )
        } else customText

    com.example.c001apk.view.SelectableLinkMovementMethod.applyTo(textView)
}

@BindingAdapter("setHotReply")
fun setHotReply(hotReply: TextView, replyRow: HomeFeedResponse.ReplyRows?) =
    WorkProbe.measureFeedRowAdapter("feed.row.flush.hotReply") {
        if (replyRow != null) {
            hotReply.isVisible = true
            hotReply.highlightColor = Color.TRANSPARENT
            hotReply.movementMethod = LinkMovementMethodCompat.getInstance()
            hotReply.text = SpannableStringBuilderUtil.setText(
                hotReply.context,
                replyRow.message.toString(),
                hotReply.textSize,
                replyRow.picArr
            )
        } else {
            hotReply.isVisible = false
        }
    }


@BindingAdapter("setImage")
fun setImage(imageView: ImageView, imageUrl: String?) {
    imageView.isVisible = !imageUrl.isNullOrEmpty()
    ImageUtil.showIMG(imageView, imageUrl)
}

@BindingAdapter(value = ["setCover", "coverOverlayColor"], requireAll = false)
fun setCover(imageView: ImageView, imageUrl: String?, coverOverlayColor: Int?) {
    ImageUtil.showIMG(imageView, imageUrl, isCover = true, coverOverlayColor = coverOverlayColor)
}

/**
 * 聊天气泡头像：只负责加载图片，**不碰 visibility**。
 * 用 setImage 的话它会按「url 是否为空」改可见性，和布局里的
 * `android:visibility="@{isMe ? GONE : VISIBLE}"` 抢同一个属性。
 */
@BindingAdapter("avatarImage")
fun avatarImage(imageView: ImageView, imageUrl: String?) {
    ImageUtil.showIMG(imageView, imageUrl)
    if (imageUrl.isNullOrEmpty()) imageView.setImageDrawable(null)
}
/**
 * 实况图片角标（2026-11-13）
 *
 * 只要九宫格里有一张是实况图（URL 命中 livepic）就显示「实况」标签；
 * 全部是普通图 ⇒ GONE（不占位）。
 */
@BindingAdapter("liveBadge")
fun setLiveBadge(textView: TextView, picArr: List<String>?) {
    // 用户关掉「展示实况照片」⇒ 角标也不显示（全局开关）
    val live = com.example.c001apk.util.PrefManager.showLivePhoto &&
            picArr != null && picArr.any { com.example.c001apk.util.LivePhoto.isLive(it) }
    textView.visibility = if (live) android.view.View.VISIBLE else android.view.View.GONE
}
