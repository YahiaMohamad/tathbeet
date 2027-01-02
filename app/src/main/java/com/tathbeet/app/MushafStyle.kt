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
        val MAROON = MushafStyle(4, "أحمر وردي", 2, Color(0xFF55555A), Color(0xFFC2294B), Color(0xFFFFFFFF), Color(0xFF1C1C1E), AyahMarker.HEXAGON, headerInfo = true, boldText = true)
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

private val Sage = Color(0xFF8FA396)
private val Blush = Color(0xFFF6DDE1)

/** شريط ورد: حافة مقوّسة، وقوس فيه زهرة حمرا وقوس فيه وردة صغيرة بالتبادل، وجواه خطين */
private fun DrawScope.scallopFrame(color: Color, style: MushafStyle) {
    val w = size.width; val h = size.height; val line = 1.dp.toPx()
    val depth = 12.dp.toPx()
    val red = style.gold

    // ضلع واحد: p(along, inward) بتحوّل مكان على الضلع لنقطة على الصفحة
    fun side(length: Float, p: (Float, Float) -> Offset) {
        val count = ((length - 2 * depth) / (19.dp.toPx())).toInt().coerceAtLeast(1)
        val step = (length - 2 * depth) / count
        for (i in 0 until count) {
            val from = depth + i * step
            fun at(u: Float, d: Float) = p(from + u * step, d * depth)
            fun Path.move(u: Float, d: Float) = at(u, d).let { moveTo(it.x, it.y) }
            fun Path.curve(u1: Float, d1: Float, u2: Float, d2: Float, u: Float, d: Float) {
                val a = at(u1, d1); val b = at(u2, d2); val c = at(u, d)
                cubicTo(a.x, a.y, b.x, b.y, c.x, c.y)
            }
            val bump = Path().apply {
                move(0f, 1f)
                curve(0f, 0.3f, 0.36f, 0.32f, 0.5f, 0.04f)
                curve(0.64f, 0.32f, 1f, 0.3f, 1f, 1f)
                close()
            }
            if (i % 2 == 0) {
                drawPath(bump, Blush)
                // زهرة من تلات بتلات
                for ((u, d) in listOf(0.5f to 0.34f, 0.28f to 0.52f, 0.72f to 0.52f)) {
                    val petal = Path().apply {
                        move(0.5f, 0.94f)
                        curve(u - 0.16f, d + 0.3f, u - 0.08f, d + 0.06f, u, d)
                        curve(u + 0.08f, d + 0.06f, u + 0.16f, d + 0.3f, 0.5f, 0.94f)
                        close()
                    }
                    drawPath(petal, red)
                }
            } else {
                drawPath(bump, Color.White)
                for ((u, d) in listOf(0.32f to 0.66f, 0.68f to 0.66f, 0.5f to 0.48f, 0.5f to 0.82f)) drawCircle(color, depth * 0.11f, at(u, d))
                drawCircle(red, depth * 0.09f, at(0.5f, 0.66f))
            }
            drawCircle(Sage, depth * 0.08f, at(0.1f, 0.82f))
            drawCircle(Sage, depth * 0.08f, at(0.9f, 0.82f))
            drawPath(bump, color, style = Stroke(line * 1.1f))
        }
    }
    side(w) { a, d -> Offset(a, d) }
    side(w) { a, d -> Offset(a, h - d) }
    side(h) { a, d -> Offset(d, a) }
    side(h) { a, d -> Offset(w - d, a) }
    for ((cx, cy) in listOf(0f to 0f, w - depth to 0f, 0f to h - depth, w - depth to h - depth)) {
        val c = Offset(cx + depth / 2, cy + depth / 2)
        drawCircle(Blush, depth * 0.55f, c)
        drawCircle(color, depth * 0.55f, c, style = Stroke(line * 1.2f))
        for ((dx, dy) in listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f)) drawCircle(red, depth * 0.14f, Offset(c.x + dx * depth * 0.2f, c.y + dy * depth * 0.2f))
        drawCircle(color, depth * 0.08f, c)
    }
    val in1 = depth + line * 0.5f
    drawRect(color, Offset(in1, in1), Size(w - 2 * in1, h - 2 * in1), style = Stroke(line * 1.8f))
}

/** مكان مركز دايرتي الترتيب وعدد الآيات، كنسبة من عرض مربع السورة */
internal const val MEDAL_AT = 0.215f

/**
 * مربع اسم السورة زي المصاحف المطبوعة: زخرفة نباتية على الطرفين، وبعدها دايرة
 * (الترتيب وعدد الآيات)، وخانة فاتحة بأطراف مقوّسة في النص للاسم.
 */
internal fun DrawScope.surahBand(style: MushafStyle) {
    val color = style.frame ?: return
    val red = style.gold
    val w = size.width; val h = size.height; val line = 1.dp.toPx()
    drawRect(Color.White)
    drawRect(color, style = Stroke(line * 1.8f))
    drawRect(color, Offset(line * 3, line * 3), Size(w - line * 6, h - line * 6), style = Stroke(line * 0.8f))
    val medal = h * 0.8f
    val panel = w * MEDAL_AT - medal / 2
    // الزخرفة النباتية: وردة حمرا وحواليها ورق
    for (dir in listOf(1f, -1f)) {
        fun x(v: Float) = if (dir > 0) v else w - v
        val c = Offset(x(panel * 0.5f + line * 2), h / 2)
        val r = minOf(h * 0.17f, panel * 0.2f)
        for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
            val tip = Offset(c.x + sx * panel * 0.42f, c.y + sy * h * 0.33f)
            val leaf = Path().apply {
                moveTo(c.x + sx * r * 0.8f, c.y + sy * r * 0.5f)
                quadraticBezierTo(c.x + sx * panel * 0.44f, c.y + sy * h * 0.02f, tip.x, tip.y)
                quadraticBezierTo(c.x + sx * panel * 0.1f, c.y + sy * h * 0.4f, c.x + sx * r * 0.8f, c.y + sy * r * 0.5f)
                close()
            }
            drawPath(leaf, if (sy < 0) Sage else red)
        }
        for (k in 0 until 8) {
            val t = k * Math.PI / 4
            drawCircle(red, r * 0.45f, Offset(c.x + (r * Math.cos(t)).toFloat(), c.y + (r * Math.sin(t)).toFloat()))
        }
        drawCircle(Blush, r * 0.6f, c)
        drawCircle(color, r * 0.22f, c)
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
    drawPath(plate, red, style = Stroke(line * 2.2f))
    for (cx in listOf(w * MEDAL_AT, w * (1 - MEDAL_AT))) {
        val c = Offset(cx, h / 2)
        drawCircle(red, medal / 2 + line, c)
        drawCircle(Color.White, medal / 2 - line * 2.5f, c)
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
