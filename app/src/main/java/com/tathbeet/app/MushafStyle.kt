package com.tathbeet.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** علامة رقم الآية: زي المطبوع (من خط الصفحة)، أو دايرة، أو نجمة تمانية */
enum class AyahMarker { PRINT, CIRCLE, STAR, HEXAGON }

/**
 * شكل المصحف: لون الورق والإطار وشريط اسم السورة ورقم الآية. الرسومات بتاعتنا،
 * ونص الصفحة وخطها وتوزيع سطورها زي ما هم في كل الأشكال.
 */
class MushafStyle(
    val id: Int,
    val label: String,
    /** لون الورق المقترح، بنفس أرقام paperStyle */
    val paper: Int,
    /** null = من غير إطار */
    val frame: Color?,
    val gold: Color,
    val headerFill: Color,
    val headerText: Color,
    val marker: AyahMarker,
    /** مربع اسم السورة فيه ترتيبها وعدد آياتها */
    val headerInfo: Boolean = false,
    /** خط الآيات أتقل شوية، من غير ما السطور تتغيّر */
    val boldText: Boolean = false,
) {
    companion object {
        private val Gold = Color(0xFFB59F5B)
        val PLAIN = MushafStyle(0, "سادة", 1, null, Gold, Color(0xFFF3EBD2), Color(0xFF1B6B55), AyahMarker.PRINT)
        val GREEN = MushafStyle(1, "أخضر مذهّب", 2, Color(0xFF1F6B4F), Color(0xFFC9A44C), Color(0xFFDDEBD9), Color(0xFF14523C), AyahMarker.PRINT)
        val BLUE = MushafStyle(2, "أزرق مذهّب", 0, Color(0xFF1F4E79), Color(0xFFC9A44C), Color(0xFFDCE8F2), Color(0xFF1F4E79), AyahMarker.CIRCLE)
        val BROWN = MushafStyle(3, "بني تراثي", 1, Color(0xFF7A4B2A), Color(0xFFC79A4A), Color(0xFFEFDDBB), Color(0xFF6A3D20), AyahMarker.STAR)
        val MAROON = MushafStyle(4, "نبيتي", 1, Color(0xFF6E1B2D), Color(0xFFD9B8A0), Color(0xFFF3E3DC), Color(0xFF4A0E1C), AyahMarker.HEXAGON, headerInfo = true, boldText = true)
        val ALL = listOf(PLAIN, GREEN, MAROON, BLUE, BROWN)
        fun of(id: Int) = ALL.firstOrNull { it.id == id } ?: PLAIN
    }
}

internal val LocalMushafStyle = staticCompositionLocalOf { MushafStyle.PLAIN }

/** إطار الصفحة: شريط ملوّن بخطين دهبي ونقط صغيرة، ومربع في كل ركن */
internal fun Modifier.mushafFrame(style: MushafStyle): Modifier {
    val color = style.frame ?: return this
    // الشكل النبيتي له إطار مقوّس زي المصاحف المطبوعة
    if (style.headerInfo) return drawBehind { scallopFrame(color, style) }
    return drawBehind {
        val band = 7.dp.toPx()
        val line = 1.dp.toPx()
        drawRect(color, Offset(band / 2, band / 2), Size(size.width - band, size.height - band), style = Stroke(band))
        drawRect(style.gold, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), style = Stroke(line))
        val inner = band + line
        drawRect(style.gold, Offset(inner, inner), Size(size.width - 2 * inner, size.height - 2 * inner), style = Stroke(line))
        val step = 14.dp.toPx()
        val dot = 1.6.dp.toPx()
        var x = band * 2
        while (x < size.width - band * 2) {
            diamond(Offset(x, band / 2), dot, style.gold); diamond(Offset(x, size.height - band / 2), dot, style.gold); x += step
        }
        var y = band * 2
        while (y < size.height - band * 2) {
            diamond(Offset(band / 2, y), dot, style.gold); diamond(Offset(size.width - band / 2, y), dot, style.gold); y += step
        }
        val c = band * 1.6f
        for (p in listOf(Offset(0f, 0f), Offset(size.width - c, 0f), Offset(0f, size.height - c), Offset(size.width - c, size.height - c))) {
            drawRect(color, p, Size(c, c))
            drawRect(style.gold, p, Size(c, c), style = Stroke(line))
            diamond(Offset(p.x + c / 2, p.y + c / 2), c * 0.3f, style.gold)
        }
    }
}

/** إطار عريض بحافة مقوّسة ووردة في كل قوس، وجواه خطين رفيعين */
private fun DrawScope.scallopFrame(color: Color, style: MushafStyle) {
    val w = size.width; val h = size.height; val line = 1.dp.toPx()
    val depth = 10.dp.toPx()

    // ضلع واحد: at(along, inward) بتحوّل مكان على الضلع لنقطة على الصفحة
    fun side(length: Float, at: (Float, Float) -> Offset) {
        val count = ((length - 2 * depth) / (17.dp.toPx())).toInt().coerceAtLeast(1)
        val step = (length - 2 * depth) / count
        fun p(a: Float, d: Float) = at(a, d)
        for (i in 0 until count) {
            val from = depth + i * step
            val big = i % 2 == 0
            val top = if (big) 0f else depth * 0.22f
            val bump = Path().apply {
                moveTo(p(from, depth).x, p(from, depth).y)
                var c1 = p(from, top + depth * 0.25f); var c2 = p(from + step * 0.3f, top + depth * 0.1f); var end = p(from + step / 2, top)
                cubicTo(c1.x, c1.y, c2.x, c2.y, end.x, end.y)
                c1 = p(from + step * 0.7f, top + depth * 0.1f); c2 = p(from + step, top + depth * 0.25f); end = p(from + step, depth)
                cubicTo(c1.x, c1.y, c2.x, c2.y, end.x, end.y)
                close()
            }
            drawPath(bump, color)
            val mid = p(from + step / 2, depth * 0.62f)
            if (big) {
                for ((da, dd) in listOf(-1f to 0f, 1f to 0f, 0f to -1f, 0f to 1f))
                    drawCircle(style.gold, depth * 0.11f, p(from + step / 2 + da * depth * 0.2f, depth * 0.62f + dd * depth * 0.2f))
                drawCircle(style.headerFill, depth * 0.08f, mid)
            } else {
                diamond(mid, depth * 0.2f, style.gold)
            }
        }
    }
    side(w) { a, d -> Offset(a, d) }
    side(w) { a, d -> Offset(a, h - d) }
    side(h) { a, d -> Offset(d, a) }
    side(h) { a, d -> Offset(w - d, a) }
    for (c in listOf(Offset(depth * 0.7f, depth * 0.7f), Offset(w - depth * 0.7f, depth * 0.7f), Offset(depth * 0.7f, h - depth * 0.7f), Offset(w - depth * 0.7f, h - depth * 0.7f))) {
        drawCircle(color, depth * 0.7f, c)
        drawCircle(style.gold, depth * 0.42f, c, style = Stroke(line))
        drawCircle(style.gold, depth * 0.15f, c)
    }
    val in1 = depth - line
    drawRect(color, Offset(in1, in1), Size(w - 2 * in1, h - 2 * in1), style = Stroke(line * 2))
    val in2 = depth + line * 1.8f
    drawRect(color, Offset(in2, in2), Size(w - 2 * in2, h - 2 * in2), style = Stroke(line * 0.6f))
}

/** مكان مركز دايرتي الترتيب وعدد الآيات، كنسبة من عرض مربع السورة */
internal const val MEDAL_AT = 0.215f

/**
 * مربع اسم السورة زي المصاحف المطبوعة: زخرفة نباتية على الطرفين، وبعدها دايرة
 * (الترتيب وعدد الآيات)، وخانة فاتحة بأطراف مقوّسة في النص للاسم.
 */
internal fun DrawScope.surahBand(style: MushafStyle) {
    val color = style.frame ?: return
    val w = size.width; val h = size.height; val line = 1.dp.toPx()
    drawRect(color, style = Stroke(line * 1.5f))
    drawRect(color, Offset(line * 3, line * 3), Size(w - line * 6, h - line * 6))
    val medal = h * 0.8f
    val panel = w * MEDAL_AT - medal / 2
    // الزخرفة النباتية: وردة كبيرة وحواليها ورق
    for (dir in listOf(1f, -1f)) {
        fun x(v: Float) = if (dir > 0) v else w - v
        val c = Offset(x(panel * 0.5f + line * 2), h / 2)
        val r = minOf(h * 0.17f, panel * 0.2f)
        for (k in 0 until 8) {
            val t = k * Math.PI / 4
            drawCircle(style.gold, r * 0.45f, Offset(c.x + (r * Math.cos(t)).toFloat(), c.y + (r * Math.sin(t)).toFloat()))
        }
        drawCircle(style.headerFill, r * 0.5f, c)
        for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
            val tip = Offset(c.x + sx * panel * 0.42f, c.y + sy * h * 0.34f)
            val leaf = Path().apply {
                moveTo(c.x + sx * r * 1.3f, c.y + sy * r * 0.5f)
                quadraticBezierTo(c.x + sx * panel * 0.42f, c.y + sy * h * 0.06f, tip.x, tip.y)
                quadraticBezierTo(c.x + sx * panel * 0.14f, c.y + sy * h * 0.38f, c.x + sx * r * 1.3f, c.y + sy * r * 0.5f)
                close()
            }
            drawPath(leaf, style.gold)
        }
    }
    // الخانة اللي في النص
    val from = w * MEDAL_AT + medal * 0.42f; val to = w - from
    val top = line * 5; val bottom = h - line * 5; val bend = h * 0.3f
    val plate = Path().apply {
        moveTo(from + bend, top); lineTo(to - bend, top)
        quadraticBezierTo(to - bend * 0.9f, h * 0.38f, to, h / 2)
        quadraticBezierTo(to - bend * 0.9f, h * 0.62f, to - bend, bottom)
        lineTo(from + bend, bottom)
        quadraticBezierTo(from + bend * 0.9f, h * 0.62f, from, h / 2)
        quadraticBezierTo(from + bend * 0.9f, h * 0.38f, from + bend, top)
        close()
    }
    drawPath(plate, style.headerFill)
    drawPath(plate, style.gold, style = Stroke(line * 1.2f))
    for (cx in listOf(w * MEDAL_AT, w * (1 - MEDAL_AT))) {
        val c = Offset(cx, h / 2)
        drawCircle(color, medal / 2 + line * 2, c)
        drawCircle(style.gold, medal / 2 + line, c, style = Stroke(line))
        drawCircle(style.headerFill, medal / 2 - line * 1.5f, c)
    }
}

private fun DrawScope.diamond(center: Offset, r: Float, color: Color) {
    val p = Path().apply {
        moveTo(center.x, center.y - r); lineTo(center.x + r, center.y); lineTo(center.x, center.y + r); lineTo(center.x - r, center.y); close()
    }
    drawPath(p, color)
}

/** خلفية رقم الآية في الأشكال اللي بترسمه بنفسها، جوه نفس مساحة العلامة المطبوعة */
internal fun DrawScope.ayahOrnament(style: MushafStyle, radius: Float) {
    val color = style.frame ?: return
    if (style.marker == AyahMarker.CIRCLE) {
        drawCircle(style.headerFill, radius)
        drawCircle(style.gold, radius, style = Stroke(radius * 0.16f))
        drawCircle(color, radius * 0.78f, style = Stroke(radius * 0.08f))
    } else if (style.marker == AyahMarker.HEXAGON) {
        // مسدّس بطرف مدبّب فوق وتحت
        fun hex(r: Float) = Path().apply {
            moveTo(center.x, center.y - r * 1.25f); lineTo(center.x + r, center.y - r * 0.6f); lineTo(center.x + r, center.y + r * 0.6f)
            lineTo(center.x, center.y + r * 1.25f); lineTo(center.x - r, center.y + r * 0.6f); lineTo(center.x - r, center.y - r * 0.6f); close()
        }
        drawPath(hex(radius), style.headerFill)
        drawPath(hex(radius), color, style = Stroke(radius * 0.14f))
        drawPath(hex(radius * 0.76f), color, style = Stroke(radius * 0.06f))
        diamond(Offset(center.x, center.y - radius * 1.38f), radius * 0.14f, color)
        diamond(Offset(center.x, center.y + radius * 1.38f), radius * 0.14f, color)
    } else {
        val side = radius * 1.56f
        val square = Path().apply {
            val h = side / 2
            moveTo(center.x - h, center.y - h); lineTo(center.x + h, center.y - h); lineTo(center.x + h, center.y + h); lineTo(center.x - h, center.y + h); close()
            val d = h * 1.414f
            moveTo(center.x, center.y - d); lineTo(center.x + d, center.y); lineTo(center.x, center.y + d); lineTo(center.x - d, center.y); close()
        }
        drawPath(square, style.headerFill)
        drawPath(square, style.gold, style = Stroke(radius * 0.1f))
        drawCircle(style.headerFill, radius * 0.72f)
    }
}

/** صفحات المعاينة: صفحة عادية، وبداية سورة، وآخر صفحة فيها تلات سور */
internal val PREVIEW_PAGES = listOf(3, 50, 604)

/** اختيار شكل المصحف على صفحات حقيقية. دوسة على الصفحة تفتحها على الشاشة كلها */
@Composable
internal fun StylePicker(vm: AppViewModel, onDone: () -> Unit, download: () -> Unit = vm::downloadMushaf) {
    // التحميل يبدأ وهو بيختار
    LaunchedEffect(Unit) { download() }
    var full by remember { mutableStateOf(false) }
    val style = MushafStyle.of(vm.mushafStyle)
    val pager = rememberPagerState { PREVIEW_PAGES.size }
    Dialog(
        onDismissRequest = { if (full) full = false else onDone() },
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize().testTag("stylePicker"), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(vertical = if (full) 0.dp else 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!full) {
                    Text(tr("تحب المصحف بأنهي شكل؟", "بأي شكل تحب المصحف؟"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(tr("قلّب الصفحات، ودوس على الصفحة تكبّرها.", "قلّب الصفحات، واضغط على الصفحة لتكبيرها."), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                }
                HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().background(Paper)) { i ->
                    Box(Modifier.fillMaxSize()) {
                        CompositionLocalProvider(LocalContentColor provides Ink, LocalMushafStyle provides style) {
                            MushafPage(PREVIEW_PAGES[i], vm, emptyMap(), { _, _ -> }, Modifier.fillMaxSize(), edges = false)
                        }
                        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { full = !full } }.testTag("preview"))
                    }
                }
                if (!full) {
                    Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(PREVIEW_PAGES.size) { k ->
                            Box(Modifier.size(8.dp).background(if (k == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
                        }
                    }
                    CappedFont(1.15f) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                            MushafStyle.ALL.forEach { s ->
                                FilterChip(
                                    selected = s.id == style.id, onClick = { vm.chooseMushafStyle(s.id) },
                                    label = { Text(s.label, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2) },
                                    modifier = Modifier.weight(1f).testTag("style_${s.id}"),
                                )
                            }
                        }
                    }
                    Button(onClick = onDone, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { Text(tr("تمام، الشكل ده", "اعتمد هذا الشكل")) }
                }
            }
        }
    }
}
