package com.example.c001apk.diagnostics

import android.content.res.Resources
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.util.SparseArray
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.TextInputLayout
import org.json.JSONArray
import org.json.JSONObject

/** Reads the supplied window only. No hierarchy dumps, accessibility data, bindings or view strings. */
internal object ViewProbe {
    private const val MAX_NODES = 300
    private const val MAX_DEPTH = 40
    private const val MAX_HOLDERS = 4

    fun capture(
        root: View,
        detailed: Boolean,
        onRecycler: (RecyclerView) -> Unit,
        budgetMs: Long = if (detailed) 6L else 3L
    ): ViewSnapshot {
        val start = SystemClock.elapsedRealtimeNanos()
        val budgetNs = budgetMs.coerceIn(1L, 20L) * 1_000_000L
        val attachedWindow = Looper.myLooper() == Looper.getMainLooper() && runCatching {
            root.isAttachedToWindow && root.isShown && root.getGlobalVisibleRect(Rect())
        }.getOrDefault(false)
        return Traversal(detailed, start + budgetNs, onRecycler, attachedWindow).capture(root, start)
    }

    // Only this short-lived object owns the callback and scratch space, never the snapshot.
    private class Traversal(
        detailed: Boolean,
        private val deadline: Long,
        private val onRecycler: (RecyclerView) -> Unit,
        private val attachedWindow: Boolean
    ) {
        private val nodes = if (detailed) ArrayList<ViewSnapshot.Node>(64) else null
        private val lists = ArrayList<ViewSnapshot.ListInfo>(4)
        private val ids = SparseArray<String>()
        private val bounds = Rect()
        private var count = 0
        private var maxDepth = 0
        private var pendingLayout = 0
        private var images = 0
        private var truncated = false

        fun capture(root: View, start: Long): ViewSnapshot {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                try {
                    visit(root, -1, 0, false)
                } catch (_: Exception) {
                    // A custom View/Adapter may throw while being detached. Never export its error.
                    truncated = true
                }
            } else {
                truncated = true
            }
            return ViewSnapshot(count, maxDepth, pendingLayout, images, truncated,
                (SystemClock.elapsedRealtimeNanos() - start) / 1_000L, nodes, lists)
        }

        private fun exhausted(): Boolean {
            if (count < MAX_NODES && SystemClock.elapsedRealtimeNanos() < deadline) return false
            truncated = true
            return true
        }

        private fun visit(view: View, parent: Int, depth: Int, listChild: Boolean) {
            val index = count
            val opaque = view is WebView || view is EditText || view is TextInputLayout
            val group = if (opaque) null else view as? ViewGroup
            val children = group?.childCount ?: 0
            val visible = view.visibility == View.VISIBLE && view.alpha > 0f
            // ViewPager2 also uses a RecyclerView: don't spend the budget inside off-screen pages.
            val inView = visible && (!attachedWindow || !listChild || view.getGlobalVisibleRect(bounds))
            val requested = view.isLayoutRequested
            nodes?.add(ViewSnapshot.Node(view, idName(view), parent, depth, requested, children, opaque))
            count++
            maxDepth = maxOf(depth, maxDepth)
            if (requested) pendingLayout++
            if (view is ImageView) images++
            if (!inView || group == null) return
            if (view is RecyclerView) {
                if (attachedWindow && (!view.isShown || view.windowVisibility != View.VISIBLE ||
                    !view.getGlobalVisibleRect(bounds))) return
                try {
                    onRecycler(view)
                } catch (_: Exception) {
                    truncated = true
                }
                lists.add(ViewSnapshot.ListInfo(view, idName(view), index,
                    if (nodes != null) MAX_HOLDERS else 0))
            }
            if (children == 0) return
            if (depth >= MAX_DEPTH) {
                truncated = true
                return
            }
            for (i in 0 until children) {
                if (exhausted()) return
                val child = group.getChildAt(i) ?: run {
                    truncated = true
                    return
                }
                visit(child, index, depth + 1, view is RecyclerView)
            }
        }

        // View.generateViewId() and runtime-assigned numbers are not resource names.
        private fun idName(view: View): String? {
            val id = view.id
            if (id ushr 24 != 0x7f && id ushr 24 != 0x01) return null
            ids[id]?.let { return it }
            return try {
                val res = view.resources
                if (res.getResourceTypeName(id) != "id") return null
                res.getResourceEntryName(id).take(96).also { ids.put(id, it) }
            } catch (_: Resources.NotFoundException) {
                null
            }
        }
    }
}

/** Value-only copy. JSON and its nested collections are constructed on the writer thread. */
internal class ViewSnapshot(
    private val count: Int,
    private val maxDepth: Int,
    private val pendingLayout: Int,
    private val images: Int,
    private val truncated: Boolean,
    private val costUs: Long,
    private val nodes: List<Node>?,
    private val lists: List<ListInfo>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("detailed", nodes != null)
        put("nodeCount", count)
        put("maxDepth", maxDepth)
        put("layoutRequestedCount", pendingLayout)
        put("imageCount", images)
        put("truncated", truncated)
        put("costUs", costUs)
        put("recyclers", JSONArray().apply { lists.forEach { put(it.json()) } })
        if (nodes != null) put("nodes", JSONArray().apply { nodes.forEach { put(it.json()) } })
    }

    // Pre-order; parent = -1 for the root. Layout coordinates in px relative to the parent,
    // before translations or scrolling. Hidden/opaque branches end at their boundary node.
    internal class Node(
        view: View,
        private val id: String?,
        private val parent: Int,
        private val depth: Int,
        private val requested: Boolean,
        private val children: Int,
        private val opaque: Boolean
    ) {
        private val type = view.javaClass.name.take(128)
        private val left = view.left
        private val top = view.top
        private val width = view.width
        private val height = view.height
        private val visibility = view.visibility
        private val transparent = view.alpha <= 0f
        private val enabled = view.isEnabled
        private val clickable = view.isClickable
        private val longClickable = view.isLongClickable
        private val laidOut = view.isLaidOut
        private val imageWidth: Int
        private val imageHeight: Int

        init {
            val drawable = (view as? ImageView)?.drawable
            imageWidth = drawable?.intrinsicWidth ?: -1
            imageHeight = drawable?.intrinsicHeight ?: -1
        }

        fun json(): JSONObject = JSONObject().apply {
            put("parent", parent)
            put("depth", depth)
            put("type", type)
            put("id", id)
            put("left", left)
            put("top", top)
            put("width", width)
            put("height", height)
            put("visibility", visibility)
            put("transparent", transparent)
            put("enabled", enabled)
            put("clickable", clickable)
            put("longClickable", longClickable)
            put("laidOut", laidOut)
            put("layoutRequested", requested)
            if (opaque) put("opaque", true) else put("childCount", children)
            if (imageWidth > 0 && imageHeight > 0) {
                put("intrinsicWidth", imageWidth)
                put("intrinsicHeight", imageHeight)
            }
        }
    }

    internal class ListInfo(
        list: RecyclerView,
        private val id: String?,
        private val index: Int,
        holderLimit: Int
    ) {
        private val childCount = list.childCount
        private val itemCount = list.adapter?.itemCount ?: 0
        private val scrollState = list.scrollState
        private val computingLayout = list.isComputingLayout
        private val nestedScrolling = list.isNestedScrollingEnabled
        private val layout = list.layoutManager?.javaClass?.name?.take(128)
        private val adapter = if (holderLimit > 0) list.adapter?.javaClass?.name?.take(128) else null
        private val holders = if (holderLimit > 0) {
            ArrayList<String>(holderLimit).apply {
                for (i in 0 until minOf(childCount, holderLimit)) {
                    val child = list.getChildAt(i) ?: break
                    val holder = list.getChildViewHolder(child) ?: continue
                    add(holder.javaClass.name.take(128))
                }
            }
        } else null

        fun json(): JSONObject = JSONObject().apply {
            put("id", id)
            put("childCount", childCount)
            put("itemCount", itemCount)
            put("scrollState", scrollState)
            put("computingLayout", computingLayout)
            put("nestedScrolling", nestedScrolling)
            put("layout", layout)
            if (holders != null) {
                put("node", index)
                put("adapter", adapter)
                put("holders", JSONArray(holders))
            }
        }
    }
}
