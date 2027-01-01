package com.example.c001apk.view

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.style.ImageSpan

class CenteredImageSpan(drawableRes: Drawable, private val size: Int, group: String?) :
    ImageSpan(drawableRes) {

    private val isRoleBadge = group == "[楼主]" || group == "[层主]" || group == "[置顶]"
    private val metrics = Paint.FontMetricsInt()

    override fun getSize(
        paint: Paint,
        text: CharSequence?,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?
    ): Int {
        return if (isRoleBadge)
            super.getSize(paint, text, start, end, fm)
        else size
    }

    override fun draw(
        canvas: Canvas, text: CharSequence,
        start: Int, end: Int, x: Float,
        top: Int, y: Int, bottom: Int, paint: Paint
    ) {
        // image to draw
        val b = drawable
        // font metrics of text to be replaced
        paint.getFontMetricsInt(metrics)
        val transY = ((y + metrics.descent + y + metrics.ascent) / 2
                - b.bounds.bottom / 2)
        canvas.save()
        canvas.translate(x, transY.toFloat())
        b.draw(canvas)
        canvas.restore()
    }
}