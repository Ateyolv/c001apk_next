package com.example.c001apk.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownDetectionTest {
    @Test fun plainRepliesAndTopicsDoNotTriggerMarkdown() {
        listOf(
            "昵称 [楼主]", "普通的 #[酷安]# 话题", "#[**仅话题**]#",
            "<a class=\"feed-link-uname\" href=\"/u/42\">昵称</a>: 普通回复",
            "- 一\n- 二\n- 三", "|一|\n|二|", "1. 只有有序列表"
        ).forEach { assertFalse(it, MarkdownUtils.isMarkdown(it)) }
    }

    @Test fun strongFeaturesStillMatchAfterTopicRemoval() {
        listOf(
            "```kotlin", "# 标题", "前 `行内`", "~~删除~~", "**粗体**", "__粗体__",
            "[链接](/feed/1)", "![图片](url)", "[详情] \t( <a href=\"/feed/1\">查看链接</a>)",
            "*#[话题]#*中间有话题**"
        ).forEach { assertTrue(it, MarkdownUtils.isMarkdown(it)) }
    }

    @Test fun twoDifferentWeakFeaturesAreEnoughAcrossLineBreaks() {
        listOf("\n", "\r\n", "\r", "\u0085", "\u2028", "\u2029").forEach { separator ->
            assertTrue(MarkdownUtils.isMarkdown("1. 条目${separator}> 引用"))
        }
        assertTrue(MarkdownUtils.isMarkdown("- 一\n- 二\n---"))
        assertTrue(MarkdownUtils.isMarkdown("|一|\n|二|\n---"))
    }
}
