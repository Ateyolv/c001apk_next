package com.example.c001apk.diagnostics

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.c001apk.BuildConfig
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reports are never written until the user explicitly requests an export. */
class DiagnosticsActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var state: TextView
    private lateinit var stats: TextView
    private lateinit var marker: MaterialSwitch
    private lateinit var start: MaterialButton
    private lateinit var stop: MaterialButton
    private lateinit var export: MaterialButton
    private lateinit var choose: MaterialButton
    private lateinit var clear: MaterialButton
    private lateinit var saved: TextView
    private var saving = false
    private val create = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) save(uri)
    }
    private val update = Runnable { refresh() }
    private fun dp(x: Int) = (resources.displayMetrics.density * x).toInt()

    override fun onCreate(stateIn: Bundle?) {
        super.onCreate(stateIn)
        if (!BuildConfig.UI_DIAGNOSTICS) { finish(); return }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface))
        }
        val toolbar = MaterialToolbar(this).apply {
            title = "界面诊断"
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            setNavigationOnClickListener { finish() }
        }
        layout.addView(toolbar, -1, dp(56))
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(30))
        }
        val scroll = ScrollView(this).apply { addView(body, -1, -2) }
        layout.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(layout)
        fun label(parent: LinearLayout, value: String, size: Float = 14f) = TextView(this).apply {
            text = value
            textSize = size
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(6), 0, dp(6))
            parent.addView(this, -1, -2)
        }
        fun button(value: String, action: () -> Unit) = MaterialButton(this).apply {
            text = value
            isAllCaps = false
            setOnClickListener { action() }
            body.addView(this, -1, -2)
        }
        val summaryBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        body.addView(MaterialCardView(this).apply {
            radius = dp(18).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainer))
            addView(summaryBox, -1, -2)
        }, -1, -2)
        state = label(summaryBox, "", 21f)
        state.setTextColor(MaterialColors.getColor(state, androidx.appcompat.R.attr.colorPrimary))
        stats = label(summaryBox, "")
        label(body, "先开始录制，再回到要测试的页面。复现卡顿时点屏幕右侧的「标记」，长按它可停止并查看报告。也可返回本页停止。")
        marker = MaterialSwitch(this).apply {
            text = "显示应用内标记按钮"
            isChecked = true
            setPadding(0, dp(8), 0, dp(8))
            body.addView(this, -1, -2)
        }
        start = button("开始录制 · 最长 120 秒") {
            if (UiDiagnostics.start(application, marker.isChecked)) {
                Toast.makeText(this, "录制中 · 回到要测试的页面", Toast.LENGTH_SHORT).show()
                finish()
            } else refresh()
        }
        stop = button("停止并整理报告") { UiDiagnostics.stop("manual") }
        export = button("保存到下载 / DSH-Go") { save(null) }
        choose = button("选择保存位置…") {
            runCatching { create.launch(reportName()) }.onFailure { saved.text = "系统文件选择器不可用" }
        }
        saved = label(body, stateIn?.getString("result").orEmpty())
        clear = button("清空本次记录") {
            MaterialAlertDialogBuilder(this).setTitle("清空内存中的报告？")
                .setMessage("未导出的记录将丢失。已导出的文件不受影响。")
                .setNegativeButton("取消", null).setPositiveButton("清空") { _, _ ->
                    UiDiagnostics.clear(); saved.text = ""; refresh()
                }.show()
        }
        label(body, "记录范围", 17f)
        label(body, "仅限本应用前台。采集帧阶段、滚动、控件结构、绑定耗时、进程资源和卡顿时的代码栈。跳过登录、账号、受保护窗口和网页内部。不记录截图、正文、输入、链接、账号或网络报文。")
        label(body, "切到后台即暂停，约 3 秒后结束。报告只在内存中保留一份，退出进程会丢失。导出后请检查再分享，不会自动上传。无需开启日志或无障碍权限。")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::saved.isInitialized) outState.putString("result", saved.text.toString())
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (::state.isInitialized) refresh()
    }

    override fun onPause() {
        handler.removeCallbacks(update)
        super.onPause()
    }

    private fun refresh() {
        handler.removeCallbacks(update)
        val ready = UiDiagnostics.report != null
        val waiting = UiDiagnostics.busy || UiDiagnostics.recording
        state.text = when {
            waiting -> "正在整理记录"
            ready -> "本次录制完成"
            else -> "准备录制"
        }
        stats.text = if (!waiting && !ready && UiDiagnostics.status == "尚未录制")
            "建议录制 20–60 秒，每次只复现一个场景。" else UiDiagnostics.summary()
        marker.visibility = if (ready || waiting) View.GONE else View.VISIBLE
        start.visibility = if (ready || waiting) View.GONE else View.VISIBLE
        stop.visibility = if (UiDiagnostics.recording) View.VISIBLE else View.GONE
        export.visibility = if (ready && Build.VERSION.SDK_INT >= 29) View.VISIBLE else View.GONE
        choose.visibility = if (ready) View.VISIBLE else View.GONE
        clear.visibility = choose.visibility
        export.isEnabled = !saving
        choose.isEnabled = !saving
        clear.isEnabled = !saving
        if (waiting) handler.postDelayed(update, 300)
    }

    private fun save(uri: Uri?) {
        val data = UiDiagnostics.report ?: return
        if (saving) return
        saving = true
        saved.text = "正在写入…"
        refresh()
        val ctx = applicationContext
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (uri != null) {
                        writeReport(ctx.contentResolver, uri, data)
                        "报告已保存到所选位置。"
                    } else {
                        check(Build.VERSION.SDK_INT >= 29)
                        val file = exportDownloads(ctx, data)
                        "已保存到 下载/DSH-Go/$file\n返回助手，发送「分析最新界面报告」即可。"
                    }
                }.getOrDefault("未能保存，报告仍在内存中。请尝试选择其他位置。")
            }
            saving = false
            saved.text = result
            refresh()
        }
    }
}

private fun reportName() = "c001apk-ui-${System.currentTimeMillis()}.json"

internal fun writeReport(resolver: ContentResolver, uri: Uri, data: String) {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    requireNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use { it.write(data) }
}

@RequiresApi(29)
private fun exportDownloads(ctx: Context, data: String): String {
    val name = reportName()
    val resolver = ctx.contentResolver
    val target = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DSH-Go/")
        put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }))
    try {
        writeReport(resolver, target, data)
        check(resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 1)
        return name
    } catch (e: Exception) {
        // Only undo this call's new pending entry. Never touch a pre-existing document.
        runCatching { resolver.delete(target, null, null) }
        throw e
    }
}
