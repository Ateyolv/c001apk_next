package com.example.c001apk.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Html
import android.text.Layout
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.AlignmentSpan
import android.text.style.ClickableSpan
import android.text.style.ReplacementSpan
import android.text.style.URLSpan
import android.view.View
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import com.example.c001apk.view.CenteredImageSpan
import com.example.c001apk.view.MyURLSpan
import com.google.android.material.color.MaterialColors
import io.noties.markwon.core.spans.CodeBlockSpan
import com.example.c001apk.diagnostics.WorkProbe

object SpannableStringBuilderUtil {

    fun setText(
        mContext: Context,
        text: String,
        size: Float,
        imgList: List<String>?,
        availWidth: Int = 0,
        linkAsChip: Boolean = false,
        showMoreReply: (() -> Unit)? = null
    ): SpannableStringBuilder = WorkProbe.measure("text.render") {
        renderText(mContext, text, size, imgList, availWidth, linkAsChip, showMoreReply)
    }

    private fun renderText(
        mContext: Context,
        text: String,
        size: Float,
        imgList: List<String>?,
        availWidth: Int,
        linkAsChip: Boolean,
        showMoreReply: (() -> Unit)?
    ): SpannableStringBuilder {
        // 代码块复制按钮的占位符可能在文本被二次渲染时残留，先剔除
        val src = text.replace(PLACEHOLDER, "")
        val markdown = MarkdownUtils.isMarkdown(src)
        val parsed: CharSequence = when {
            markdown -> MarkdownUtils.parse(mContext, src, availWidth)
            canSkipHtml(src) -> src
            else -> Html.fromHtml(src.replace("\n", "<br/>"), Html.FROM_HTML_MODE_COMPACT)
        }
        // 只复用本次解析新建的 builder；链接、图片和回调始终属于当前绑定。
        val builder = parsed as? SpannableStringBuilder ?: SpannableStringBuilder(parsed)
        if (parsed is Spanned) {
            replaceLinks(mContext, builder, imgList, showMoreReply)
            if (linkAsChip) addLinkChips(mContext, builder)
        }
        addEmojiSpans(mContext, builder, size)
        if (markdown) addCodeCopyButtons(mContext, builder)
        return builder
    }

    // Html.fromHtml 会解码实体、折叠行首和重复空格，底层解析器还会规范化控制字符。
    private fun canSkipHtml(text: String): Boolean {
        var previousSpace = true
        for (c in text) {
            if (c == '<' || c == '&' || c < ' ' || c in '\u007F'..'\u009F' || c == '\uFEFF') return false
            if (c == ' ' && previousSpace) return false
            previousSpace = c == ' '
        }
        return true
    }

    private fun replaceLinks(
        context: Context,
        builder: SpannableStringBuilder,
        imgList: List<String>?,
        showMoreReply: (() -> Unit)?
    ) {
        builder.getSpans(0, builder.length, URLSpan::class.java).forEach {
            val raw = it.url
            val url = MarkdownUtils.cleanUrl(raw)
            val start = builder.getSpanStart(it)
            var end = builder.getSpanEnd(it)
            // 仅在 URL 清洗后变短且原标签就是 URL 时收缩；不要为比较复制一份富文本。
            if (url.length < raw.length && end - start == raw.length && builder.startsWith(raw, start))
                end = start + url.length
            val flags = builder.getSpanFlags(it)
            builder.setSpan(MyURLSpan(context, url, imgList, showMoreReply), start, end, flags)
            builder.removeSpan(it)
        }
    }

    private fun addEmojiSpans(context: Context, builder: SpannableStringBuilder, size: Float) {
        // 在实体解码后查找；没有 '[' 的正文也无需读表情偏好。
        var start = builder.indexOf('[')
        if (start < 0 || !PrefManager.showEmoji) return
        val emojiSize = (size * 1.3).toInt()
        while (start >= 0) {
            val close = builder.indexOf(']', start + 1)
            if (close < 0) break
            if (close > start + 1) {
                val group = TextUtils.substring(builder, start, close + 1)
                EmojiUtils.drawable(context, group)?.let { emoji ->
                    if (group in EmojiUtils.badges && group != "[图片]")
                        emoji.setBounds(0, 0, (size * 2).toInt(), size.toInt())
                    else
                        emoji.setBounds(0, 0, emojiSize, emojiSize)
                    builder.setSpan(
                        CenteredImageSpan(emoji, emojiSize, group),
                        start, close + 1,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }
            start = builder.indexOf('[', close + 1)
        }
    }

    // ---------------- 代码块复制按钮 ----------------

    /**
     * 在每个 markdown 代码块内部最前插入一行「复制」按钮（右对齐），
     * 按钮显示在代码块背景内的右上角，点击把代码内容写入剪贴板。
     */
    private fun addCodeCopyButtons(
        context: Context,
        builder: SpannableStringBuilder
    ) {
        val blocks = builder.getSpans(
            0, builder.length,
            CodeBlockSpan::class.java
        )
        if (blocks.isEmpty()) return
        blocks.map { builder.getSpanStart(it) to builder.getSpanEnd(it) }
            .filter { it.first >= 0 && it.second > it.first }
            .sortedByDescending { it.first } // 从后往前插入，避免下标偏移
            .forEach { (start, end) ->
                val code = builder.subSequence(start, end).toString().trim('\n')
                // 跳过代码块前导换行，把按钮行放进 CodeBlockSpan 内部（背景内）
                var bodyStart = start
                while (bodyStart < end && builder[bodyStart] == '\n') bodyStart++
                builder.insert(bodyStart, PLACEHOLDER + "\n")
                builder.setSpan(
                    CopyCodeButtonSpan(),
                    bodyStart, bodyStart + 1,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                builder.setSpan(
                    object : ClickableSpan() {
                        override fun onClick(widget: View) {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                    as? ClipboardManager ?: return
                            cm.setPrimaryClip(ClipData.newPlainText("code", code))
                            Toast.makeText(context, "代码已复制", Toast.LENGTH_SHORT).show()
                        }

                        override fun updateDrawState(ds: TextPaint) {
                            // 保持原样式，不做任何装饰
                        }
                    },
                    bodyStart, bodyStart + 1,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                // 按钮行整行右对齐 → 显示在右上角
                // 注：Layout.Alignment.ALIGN_RIGHT 是隐藏 API，LTR 下右对齐用 ALIGN_OPPOSITE
                builder.setSpan(
                    AlignmentSpan.Standard(Layout.Alignment.ALIGN_OPPOSITE),
                    bodyStart, bodyStart + 2,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
    }

    private const val PLACEHOLDER = "\uFFFC"

    /** 绘制成一个小圆角「复制」按钮，颜色跟随正文颜色 */
    private class CopyCodeButtonSpan : ReplacementSpan() {

        private val label = "复制"

        override fun getSize(
            paint: Paint,
            text: CharSequence,
            start: Int,
            end: Int,
            fm: Paint.FontMetricsInt?
        ): Int {
            val p = Paint(paint)
            p.textSize = paint.textSize * 0.72f
            return (p.measureText(label) + p.textSize).toInt()
        }

        override fun draw(
            canvas: Canvas,
            text: CharSequence,
            start: Int,
            end: Int,
            x: Float,
            top: Int,
            y: Int,
            bottom: Int,
            paint: Paint
        ) {
            val p = Paint(paint)
            p.textSize = paint.textSize * 0.72f
            val width = p.measureText(label) + p.textSize
            val height = p.textSize * 1.7f
            val centerY = (top + bottom) / 2f
            val rect = RectF(x, centerY - height / 2f, x + width, centerY + height / 2f)
            val radius = height / 2f
            val textColor = paint.color

            p.style = Paint.Style.FILL
            p.color = ColorUtils.setAlphaComponent(textColor, 30)
            canvas.drawRoundRect(rect, radius, radius, p)

            p.style = Paint.Style.STROKE
            p.strokeWidth = 1f
            p.color = ColorUtils.setAlphaComponent(textColor, 120)
            canvas.drawRoundRect(rect, radius, radius, p)

            p.style = Paint.Style.FILL
            p.textAlign = Paint.Align.CENTER
            p.color = ColorUtils.setAlphaComponent(textColor, 190)
            canvas.drawText(
                label,
                x + width / 2f,
                centerY - (p.descent() + p.ascent()) / 2f,
                p
            )
        }
    }

    // ---------------- 「查看链接」胶囊按钮 ----------------

    /** 服务端把纯文本消息里的链接下发成 `<a class="feed-link-url">查看链接</a>` */
    private const val LINK_CHIP_LABEL = "查看链接"

    /**
     * 给正文里的「查看链接」套一层胶囊底色。
     * 这个锚点是服务端生成的可点元素，但降级成纯文本后跟正文一模一样，
     * 完全看不出它能点，所以这里把它画成一颗按钮（点击仍由同区间的 MyURLSpan 负责）。
     */
    private fun addLinkChips(context: Context, builder: SpannableStringBuilder) {
        builder.getSpans(0, builder.length, MyURLSpan::class.java)
            .forEach { span ->
                val start = builder.getSpanStart(span)
                val end = builder.getSpanEnd(span)
                if (start < 0 || end <= start) return@forEach
                if (end - start != LINK_CHIP_LABEL.length || !builder.startsWith(LINK_CHIP_LABEL, start)) return@forEach
                builder.setSpan(
                    LinkChipSpan(context),
                    start, end,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
    }

    /** 画成一颗主题色胶囊，颜色取主题 colorPrimary，深浅色主题都跟着走 */
    private class LinkChipSpan(private val context: Context) : ReplacementSpan() {

        override fun getSize(
            paint: Paint,
            text: CharSequence,
            start: Int,
            end: Int,
            fm: Paint.FontMetricsInt?
        ): Int {
            val label = text.subSequence(start, end).toString()
            return (paint.measureText(label) + dp(9f) * 2).toInt()
        }

        override fun draw(
            canvas: Canvas,
            text: CharSequence,
            start: Int,
            end: Int,
            x: Float,
            top: Int,
            y: Int,
            bottom: Int,
            paint: Paint
        ) {
            val label = text.subSequence(start, end).toString()
            val p = Paint(paint)
            val accent = MaterialColors.getColor(
                context,
                androidx.appcompat.R.attr.colorPrimary,
                p.color
            )
            val padding = dp(9f)
            val width = p.measureText(label) + padding * 2
            val height = p.textSize * 1.55f
            val centerY = (top + bottom) / 2f
            val rect = RectF(x, centerY - height / 2f, x + width, centerY + height / 2f)
            val radius = height / 2f

            p.style = Paint.Style.FILL
            p.color = ColorUtils.setAlphaComponent(accent, 38)
            canvas.drawRoundRect(rect, radius, radius, p)

            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(1f)
            p.color = ColorUtils.setAlphaComponent(accent, 130)
            canvas.drawRoundRect(rect, radius, radius, p)

            p.style = Paint.Style.FILL
            p.textAlign = Paint.Align.LEFT
            p.color = accent
            canvas.drawText(label, x + padding, centerY - (p.descent() + p.ascent()) / 2f, p)
        }

        private fun dp(v: Float) = v * context.resources.displayMetrics.density
    }

}