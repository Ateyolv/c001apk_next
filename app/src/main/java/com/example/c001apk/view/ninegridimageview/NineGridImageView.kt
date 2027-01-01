package com.example.c001apk.view.ninegridimageview

/*
MIT License

Copyright (c) 2021 Plain

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/


import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.AttributeSet
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.example.c001apk.R
import com.example.c001apk.ui.feed.FeedActivity
import com.example.c001apk.util.ImageUtil
import com.example.c001apk.util.LivePhoto
import com.example.c001apk.util.LivePhotoInline
import com.example.c001apk.util.PrefManager
import com.example.c001apk.util.dp
import com.example.c001apk.view.BadgedImageView
import com.google.android.material.shape.RoundedCornerTreatment
import com.google.android.material.shape.ShapeAppearanceModel
import java.util.BitSet


class NineGridImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ViewGroup(context, attrs, defStyleAttr) {

    var isCompress = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private var urlList: List<String> = emptyList()
    private var dimImages = false
    private var showLive = false
    // A cell may be rebound more than once before the next non-zero layout.
    private val pendingLoads = BitSet()
    private var retryOnBind = false
    private val markFailed = { retryOnBind = true }

    private val isFeedDetail by lazy(LazyThreadSafetyMode.NONE) {
        var host: Context = context
        while (host !is Activity) {
            val wrapper = host as? ContextWrapper ?: break
            host = wrapper.baseContext
        }
        host is FeedActivity
    }
    private val tileShape by lazy(LazyThreadSafetyMode.NONE) {
        ShapeAppearanceModel.builder()
            .setAllCorners(RoundedCornerTreatment())
            .setAllCornerSizes(12.dp.toFloat())
            .build()
    }

    var imgHeight = 1
    var imgWidth = 1

    private var singleWidth = 0
    private var singleHeight = 0

    private var totalWidth = 0

    private var columns: Int = 0
    private var rows: Int = 0

    private val gap: Int = 3.dp

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sizeWidth = MeasureSpec.getSize(widthMeasureSpec)
        if (urlList.isEmpty()) {
            setMeasuredDimension(sizeWidth, 0)
            return
        }
        totalWidth = sizeWidth - paddingLeft - paddingRight
        var defaultWidth = (totalWidth - gap * (3 - 1)) / 3
        val childrenCount = urlList.size
        if (childrenCount == 1) {
            if (isCompress) {
                singleWidth = totalWidth
                singleHeight =
                    if (imgHeight >= imgWidth * 22f / 9f)
                        totalWidth * 22 / 9
                    else totalWidth * imgHeight / imgWidth
            } else if (imgHeight < imgWidth) {
                singleHeight = defaultWidth * 2
                singleWidth = singleHeight * imgWidth / imgHeight
                if (singleWidth > totalWidth) {
                    singleWidth = totalWidth
                    singleHeight = singleWidth * imgHeight / imgWidth
                }
            } else if (imgHeight > imgWidth) {
                if (imgHeight < imgWidth * 1.5) {
                    singleWidth = defaultWidth * 2
                    singleHeight = singleWidth * imgHeight / imgWidth
                } else if (imgHeight <= imgWidth * 22f / 9f) {
                    singleWidth = defaultWidth
                    singleHeight = singleWidth * imgHeight / imgWidth
                } else {
                    singleWidth = defaultWidth
                    singleHeight = singleWidth * 22 / 9
                }
            } else {
                singleWidth = defaultWidth * 2
                singleHeight = defaultWidth * 2
            }
        } else if (childrenCount == 2) {
            defaultWidth = (totalWidth - gap * (2 - 1)) / 2
            singleWidth = defaultWidth
            singleHeight = defaultWidth
        } else {
            singleWidth = defaultWidth
            singleHeight = defaultWidth
        }
        measureChildren(
            MeasureSpec.makeMeasureSpec(singleWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(singleHeight, MeasureSpec.EXACTLY)
        )
        val measureHeight: Int = singleHeight * rows + gap * (rows - 1)
        setMeasuredDimension(sizeWidth, measureHeight)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (singleWidth <= 0 || singleHeight <= 0) return
        for (i in urlList.indices) {
            val left = (singleWidth + gap) * (i % columns) + paddingLeft
            val top = (singleHeight + gap) * (i / columns) + paddingTop
            val image = getChildAt(i) as ImageView
            val resized = image.width != singleWidth || image.height != singleHeight
            // Glide can reuse a completed request for the same URL even after its target
            // changes size. Drop that request, then let Glide read the new cell bounds.
            if (resized && image.width > 0) Glide.with(this).clear(image)
            image.layout(left, top, left + singleWidth, top + singleHeight)
            if (resized || pendingLoads[i]) {
                ImageUtil.showIMG(image, urlList[i], onFail = markFailed)
            }
        }
        pendingLoads.clear()
    }

    private fun generateChildrenLayout(length: Int) {
        if (length <= 3) {
            rows = 1
            columns = length
        } else if (length <= 6) {
            rows = 2
            columns = 3
            if (length == 4) {
                columns = 2
            }
        } else {
            rows = 3
            columns = 3
        }
    }

    fun getImageViews(): List<ImageView> {
        val imageViews = mutableListOf<ImageView>()
        for (i in 0 until childCount) {
            val imageView = getChildAt(i)
            if (imageView is ImageView) {
                imageViews.add(imageView)
            }
        }
        return imageViews
    }

    fun getImageViewAt(position: Int) = getChildAt(position) as? ImageView

    fun setUrlList(urlList: List<String>?) {
        if (urlList == null) return
        val previous = this.urlList
        if (urlList.isEmpty() && previous.isEmpty()) return
        val dim = urlList.isNotEmpty() && ImageUtil.shouldDimImages(this)
        val live = LivePhoto.isLive(urlList) && PrefManager.showLivePhoto
        val liveChanged = live != showLive
        val urlsChanged = previous != urlList
        // Binding adapters may have supplied the enclosing post's dimensions for a forwarded image.
        if (urlList.size == 1) {
            val size = ImageUtil.getImageLp(urlList[0].replace(".s.jpg", ""))
            imgWidth = size.first
            imgHeight = size.second
        }
        val reloadAll = dim != dimImages || retryOnBind
        if (!urlsChanged && !liveChanged && !reloadAll) return

        dimImages = dim
        showLive = live
        retryOnBind = false
        this.urlList = urlList.toList()
        generateChildrenLayout(urlList.size)
        // Only remove the surplus tail. Reusing the other children retains Glide's request
        // identity, the shape paths and the click listener through RecyclerView rebinds.
        for (i in childCount - 1 downTo urlList.size) {
            val image = getChildAt(i) as BadgedImageView
            pendingLoads.clear(i)
            release(image)
            removeViewAt(i)
        }
        for ((i, url) in urlList.withIndex()) {
            val image = getChildAt(i) as? BadgedImageView ?: newImage().also { addView(it) }
            image.scaleType = if (urlList.size == 1) ImageView.ScaleType.FIT_CENTER
                else ImageView.ScaleType.CENTER_CROP
            val changed = previous.getOrNull(i) != url
            if (changed || reloadAll) pendingLoads.set(i)
            if (changed && i < previous.size) {
                release(image)
                image.visibility = VISIBLE
            }
            if (changed || liveChanged) {
                bindBadge(image, url)
                if (LivePhoto.isLive(url) && isFeedDetail) LivePhotoInline.bind(image, url)
            }
        }
        requestLayout()
    }

    private fun release(image: BadgedImageView) {
        Glide.with(this).clear(image)
        LivePhotoInline.unbind(image)
        image.setOnLongClickListener(null)
        image.isLongClickable = false
    }

    private fun newImage() = BadgedImageView(context).apply {
        shapeAppearanceModel = tileShape
        strokeWidth = 1.dp.toFloat()
        strokeColor = ContextCompat.getColorStateList(context, R.color.image_stroke)
        setPadding(1.dp, 1.dp, 1.dp, 1.dp)
        setBackgroundColor(context.getColor(R.color.cover))
        foreground = context.getDrawable(R.drawable.selector_bg_12_trans)
        setOnClickListener {
            val index = indexOfChild(this)
            val url = urlList.getOrNull(index) ?: return@setOnClickListener
            if (LivePhoto.isLive(url)) {
                ImageUtil.startLivePhotoView(this@NineGridImageView, this, urlList, index)
            } else {
                ImageUtil.startBigImgView(this@NineGridImageView, this, urlList, index)
            }
        }
    }

    private fun bindBadge(image: BadgedImageView, url: String) {
        val source = url.replace(".s.jpg", "")
        val label = when {
            source.endsWith("gif") -> "GIF"
            source.contains("-uhdr", ignoreCase = true) -> "HDR"
            showLive && LivePhoto.isLive(source) -> "实况"
            else -> {
                val (width, height) = ImageUtil.getImageLp(source)
                if (height > width * 22f / 9f) "长图" else null
            }
        }
        if (image.badgeText == label) return
        if (label == null) image.clearBadge() else image.setBadge(label)
    }
}
