package com.example.c001apk.view

import android.content.Context
import android.util.AttributeSet
import android.widget.ViewFlipper

/**
 * From LibChecker
 */
class CustomViewFlipper : ViewFlipper {
    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet) : super(context, attrs)

    private var mOnDisplayedChildChangedListener: OnDisplayedChildChangedListener? = null

    private var pendingChild = 0
    private val updateFooter = Runnable { mOnDisplayedChildChangedListener?.onChanged(pendingChild) }

    override fun setDisplayedChild(whichChild: Int) {
        super.setDisplayedChild(whichChild)
        if (mOnDisplayedChildChangedListener == null) return
        pendingChild = whichChild
        // 只需在最近一次列表更新布局稳定后检查底部留白，避免为每次回填切换两次线程。
        removeCallbacks(updateFooter)
        postDelayed(updateFooter, 250L)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(updateFooter)
        super.onDetachedFromWindow()
    }

    fun getOnDisplayedChildChangedListener() = mOnDisplayedChildChangedListener

    fun setOnDisplayedChildChangedListener(listener: OnDisplayedChildChangedListener) {
        mOnDisplayedChildChangedListener = listener
    }

    fun setOnDisplayedChildChangedListener(onChanged: OnDisplayedChildChangedListener.() -> Unit) {
        mOnDisplayedChildChangedListener = object : OnDisplayedChildChangedListener {
            override fun onChanged(whichChild: Int) {
                onChanged()
            }
        }
    }

    interface OnDisplayedChildChangedListener {
        fun onChanged(whichChild: Int)
    }
}