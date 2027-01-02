package com.tathbeet.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** كلمات ورا بعض في نفس السطر متعلّمة بنفس العلامة: بتترسم كتلة واحدة */
internal data class MarkRun(val key: String, val words: List<String>)

/** «س» للتحديد وأنت بتسحب، ومجموعة الخطأ المسجّل على كذا كلمة، و«ب» للآية اللي جت من البحث */
internal fun markKey(w: Word, mistakes: List<Mistake>?, selected: Boolean, found: String?): String? {
    val last = mistakes?.lastOrNull()
    return when {
        selected -> "s"
        last != null -> if (last.group.isNotEmpty()) "g:${last.group}" else "m:${w.key}"
        found != null && w.key.startsWith("$found:") -> "f"
        else -> null
    }
}

/** علامة نهاية الآية اللي في نص كتلة واحدة بتدخل فيها، فمتتقطعش */
internal fun markRuns(words: List<Word>, keyOf: (Word) -> String?): List<MarkRun> {
    val keys = words.map(keyOf).toMutableList()
    for (i in 1 until words.size - 1)
        if (keys[i] == null && words[i].isEnd && keys[i - 1] != null && keys[i - 1] == keys[i + 1]) keys[i] = keys[i - 1]
    val runs = mutableListOf<MarkRun>()
    var i = 0
    while (i < words.size) {
        val k = keys[i]
        var j = i + 1
        if (k != null) {
            while (j < words.size && keys[j] == k) j++
            runs += MarkRun(k, words.subList(i, j).map { it.key })
        }
        i = j
    }
    return runs
}

internal fun DrawScope.drawRun(run: MarkRun, rects: Map<String, Rect>, byKey: Map<String, List<Mistake>>, found: Color) {
    val boxes = run.words.mapNotNull { rects[it] }
    if (boxes.isEmpty()) return
    val all = boxes.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
    when (run.key) {
        "s" -> {
            drawRect(SelectColor.copy(alpha = 0.25f), all.topLeft, all.size)
            drawRect(SelectColor, all.topLeft, all.size, style = Stroke(1.5.dp.toPx()))
        }
        "f" -> drawRect(found, all.topLeft, all.size)
        else -> {
            val mistakes = run.words.flatMap { byKey[it].orEmpty() }
            if (mistakes.isEmpty()) return
            drawRect(mistakes.last().type.color.copy(alpha = 0.30f), all.topLeft, all.size)
            // إن كان أكثر من نوع: شريط سفلي بألوان كل الأنواع
            val types = mistakes.map { it.type }.distinct()
            val barH = 3.dp.toPx()
            val segW = all.width / types.size
            types.forEachIndexed { i, t ->
                drawRect(t.color, Offset(all.left + i * segW, all.bottom - barH), androidx.compose.ui.geometry.Size(segW, barH))
            }
        }
    }
}
