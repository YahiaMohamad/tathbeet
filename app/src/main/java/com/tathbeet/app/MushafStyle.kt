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
import kotlin.math.roundToInt
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap

/** علامة رقم الآية: زي المطبوع (من خط الصفحة)، أو دايرة، أو نجمة تمانية، أو زخرفة مصحف المجمع */
enum class AyahMarker { PRINT, CIRCLE, STAR, ORNAMENT }

/**
 * شكل المصحف: لون الورق والإطار وشريط اسم السورة ورقم الآية. زخارف الشكل النبيتي
 * من مصحف مجمع الملك فهد (رواية شعبة) عن طريق github.com/quran-ws/quran-assets. نص الصفحة وخطها وتوزيع سطورها زي ما هم في كل الأشكال.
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
        val MAROON = MushafStyle(4, "أحمر نبيتي", 2, Color(0xFF7E251E), Color(0xFF9B2E26), Color(0xFFFFFFFF), Color(0xFF1C1C1E), AyahMarker.ORNAMENT, headerInfo = true, boldText = true)
        val ALL = listOf(PLAIN, GREEN, MAROON, BLUE, BROWN)
        fun of(id: Int) = ALL.firstOrNull { it.id == id } ?: PLAIN
    }
}

internal val LocalMushafStyle = staticCompositionLocalOf { MushafStyle.PLAIN }

/** سُمك الإطار المزخرف على الشاشة */
private val ORNATE_BAND = 14.dp

/** إطار الصفحة: شريط ملوّن بخطين دهبي ونقط صغيرة، ومربع في كل ركن */
@Composable
internal fun Modifier.mushafFrame(style: MushafStyle): Modifier {
    val color = style.frame ?: return this
    // الشكل النبيتي إطاره مرسوم جاهز: ركن وقطعة ضلع بتتكرر
    if (style.headerInfo) {
        val corner = ImageBitmap.imageResource(R.drawable.frame_corner)
        val edge = ImageBitmap.imageResource(R.drawable.frame_edge)
        return drawBehind { ornateFrame(corner, edge) }
    }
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

/**
 * الركن وقطعة الضلع متقصوصين من نفس الرسمة بنفس المقياس. القطعة بتتكرر عدد صحيح من
 * المرات وبتتمطّ سنة صغيرة عشان توصل من ركن لركن. باقي الأضلاع هي الضلع الفوقاني ملفوف.
 */
private fun DrawScope.ornateFrame(corner: ImageBitmap, edge: ImageBitmap) {
    val k = ORNATE_BAND.toPx() / edge.height
    val c = corner.width * k
    fun side(length: Float) {
        val middle = length - 2 * c
        if (middle <= 0f) return
        val count = (middle / (edge.width * k)).roundToInt().coerceAtLeast(1)
        val tile = middle / count
        for (i in 0 until count) translate(c + i * tile, 0f) {
            // نص بكسل زيادة عشان مايبانش خط بين القطع
            scale((tile + 0.5f) / edge.width, k, Offset.Zero) { drawImage(edge, filterQuality = FilterQuality.High) }
        }
        scale(k, k, Offset.Zero) { drawImage(corner, filterQuality = FilterQuality.High) }
    }
    val w = size.width; val h = size.height
    side(w)
    translate(w, 0f) { rotate(90f, Offset.Zero) { side(h) } }
    translate(w, h) { rotate(180f, Offset.Zero) { side(w) } }
    translate(0f, h) { rotate(270f, Offset.Zero) { side(h) } }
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
