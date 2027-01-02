package com.tathbeet.app

import org.json.JSONObject

/** فهرس ثابت جوه التطبيق (مصحف المدينة ١٤٤١): صفحة كل آية، وبدايات الأرباع والأجزاء */
class QuranIndex(val ayahPages: List<IntArray>, val rubs: List<Rub>, val juz: List<Pair<Int, Int>>) {
    data class Rub(val surah: Int, val ayah: Int, val page: Int, val words: String)

    fun pageOf(surah: Int, ayah: Int) = ayahPages[surah - 1][ayah - 1]
    fun versesCount(surah: Int) = ayahPages[surah - 1].size

    companion object {
        fun parse(json: String): QuranIndex {
            val o = JSONObject(json)
            val pages = o.getJSONArray("ayahPages")
            val rubs = o.getJSONArray("rubs")
            val juz = o.getJSONArray("juz")
            return QuranIndex(
                (0 until pages.length()).map { i -> pages.getJSONArray(i).let { a -> IntArray(a.length()) { a.getInt(it) } } },
                (0 until rubs.length()).map { i -> rubs.getJSONArray(i).let { Rub(it.getInt(0), it.getInt(1), it.getInt(2), it.getString(3)) } },
                (0 until juz.length()).map { i -> juz.getJSONArray(i).let { it.getInt(0) to it.getInt(1) } },
            )
        }
    }
}

/** نتيجة بحث: دوسة عليها تودّي على الصفحة، ولو آية تتعلّم لحظة */
data class Hit(val title: String, val subtitle: String, val page: Int, val ayah: String? = null)

private val ALIASES = mapOf(
    9 to listOf("براءه"), 17 to listOf("بني اسراييل", "الاسراء"), 40 to listOf("المؤمن"), 41 to listOf("حم السجده"),
    35 to listOf("الملايكه"), 47 to listOf("القتال"), 67 to listOf("تبارك"), 76 to listOf("الدهر"), 78 to listOf("عم"),
    111 to listOf("تبت", "اللهب"), 112 to listOf("التوحيد", "قل هو الله احد"),
)

/** أرقام إنجليزي، ومن غير تشكيل ولا همزات مختلفة */
internal fun normalizeQuery(s: String): String = plainArabic(s)
    .map { if (it in '٠'..'٩') '0' + (it - '٠') else if (it in '۰'..'۹') '0' + (it - '۰') else it }.joinToString("")
    .replace('ئ', 'ي').replace('ؤ', 'و')
    .replace(Regex("[،,.\\-()]"), " ")
    .replace(Regex("(\\d+)"), " $1 ")
    .replace(Regex("\\s+"), " ").trim()

private fun nameKey(name: String) = normalizeQuery(name).removePrefix("سوره ").replace('ء', ' ').replace(" ", "").removePrefix("ال")

/** أرقام السور اللي اسمها يطابق: المطابق تمامًا، وإلا اللي بيبدأ بيه، وإلا اللي فيه */
private fun surahsNamed(q: String, names: Map<Int, String>): List<Int> {
    val key = nameKey(q)
    if (key.isEmpty()) return emptyList()
    val keys = names.mapValues { (id, n) -> listOf(nameKey(n)) + ALIASES[id].orEmpty().map { nameKey(it) } }
    fun match(test: (String) -> Boolean) = keys.filterValues { it.any(test) }.keys.sorted()
    return match { it == key }.ifEmpty { match { it.startsWith(key) } }.ifEmpty { match { it.contains(key) } }
}

private val PART = Regex("(?:^| )(?:ال)?(جزء|جز|ربع|حزب|صفحه|صحفه|ص|ايه)(?= \\d| *$) ?(\\d+)?")

/**
 * بيفهم: «البقرة ١٥٠»، «٢:٢٥٥»، «آية الكرسي»، «الربع ٣٤»، «الجزء ٢٥»، «الحزب ٧ ربع ٢»،
 * «صفحة ٥٠»، اسم سورة أو جزء منه، أو رقم لوحده.
 */
internal fun smartSearch(query: String, index: QuranIndex, names: Map<Int, String>): List<Hit> {
    var q = normalizeQuery(query)
    if (q.isEmpty()) return emptyList()
    fun n(v: Int) = v.toArabicDigits()
    fun surahName(s: Int) = names[s] ?: n(s)

    fun ayahHit(s: Int, a: Int): Hit {
        val count = index.versesCount(s)
        return if (a in 1..count) Hit("سورة ${surahName(s)}، الآية ${n(a)}", "صفحة ${n(index.pageOf(s, a))}", index.pageOf(s, a), "$s:$a")
        else Hit("سورة ${surahName(s)}", "آياتها ${n(count)} بس".let { tr(it, "عدد آياتها ${n(count)} فقط") }, index.pageOf(s, 1))
    }
    fun rubHit(r: Int, title: String? = null): Hit {
        val rub = index.rubs[r - 1]
        val hizb = (r - 1) / 4 + 1
        val inHizb = listOf("أول الحزب", "ربع الحزب", "نصف الحزب", "٣ أرباع الحزب")[(r - 1) % 4]
        return Hit(
            title ?: "الربع ${n(r)} • $inHizb ${n(hizb)}",
            "${rub.words}… (${surahName(rub.surah)} ${n(rub.ayah)}) • صفحة ${n(rub.page)}",
            rub.page, "${rub.surah}:${rub.ayah}",
        )
    }
    fun juzHit(j: Int) = rubHit((j - 1) * 8 + 1, "الجزء ${n(j)}")
    fun hizbHit(h: Int) = rubHit((h - 1) * 4 + 1, "الحزب ${n(h)}")
    fun pageHit(p: Int) = Hit("صفحة ${n(p)}", "", p)

    if (q.contains("الكرسي") || q == "كرسي") return listOf(ayahHit(2, 255).copy(title = "آية الكرسي"))

    Regex("^(\\d+) *[:/] *(\\d+)$").find(q)?.let { m ->
        val s = m.groupValues[1].toInt(); val a = m.groupValues[2].toInt()
        return if (s in 1..114) listOf(ayahHit(s, a)) else emptyList()
    }

    // الكلمات المفتاحية وأرقامها، والباقي اسم سورة
    val parts = LinkedHashMap<String, Int>()
    q = PART.replace(q) { m ->
        val v = m.groupValues[2].toIntOrNull()
        if (v == null) m.value else {
            val k = when (m.groupValues[1]) { "جز" -> "جزء"; "ص", "صحفه" -> "صفحه"; else -> m.groupValues[1] }
            parts[k] = v; " "
        }
    }.replace(Regex("[:/]"), " ").replace(Regex("\\s+"), " ").trim().removePrefix("سوره ").removeSuffix(" سوره")

    val juz = parts["جزء"]?.takeIf { it in 1..30 }
    val hizb = parts["حزب"]
    val rub = parts["ربع"]
    if (q.isEmpty() && parts.isNotEmpty()) {
        parts["صفحه"]?.let { return if (it in 1..QuranRepository.PAGE_COUNT) listOf(pageHit(it)) else emptyList() }
        return when {
            juz != null && hizb != null -> if (hizb in 1..2) listOf(hizbHit((juz - 1) * 2 + hizb)) else emptyList()
            juz != null && rub != null -> if (rub in 1..8) listOf(rubHit((juz - 1) * 8 + rub)) else emptyList()
            juz != null -> listOf(juzHit(juz))
            hizb != null && hizb in 1..60 -> if (rub == null) listOf(hizbHit(hizb)) else if (rub in 1..4) listOf(rubHit((hizb - 1) * 4 + rub)) else emptyList()
            hizb == null && rub != null && rub in 1..240 -> listOf(rubHit(rub))
            else -> emptyList()
        }
    }

    q.toIntOrNull()?.let { v ->
        return buildList {
            if (v in 1..QuranRepository.PAGE_COUNT) add(pageHit(v))
            if (v in 1..30) add(juzHit(v))
            if (v in 1..114) add(Hit("سورة ${surahName(v)}", "السورة رقم ${n(v)}", index.pageOf(v, 1)))
            if (v in 1..240) add(rubHit(v))
        }
    }

    // «البقرة ١٥٠» أو «البقرة آية ١٥٠»
    val tail = Regex("^(.*?) (\\d+)$").find(q)
    val name = tail?.groupValues?.get(1) ?: q
    val ayah = parts["ايه"] ?: tail?.groupValues?.get(2)?.toIntOrNull()
    return surahsNamed(name.removePrefix("سوره "), names).map { s ->
        if (ayah != null) ayahHit(s, ayah)
        else Hit("${n(s)}. سورة ${surahName(s)}", "صفحة ${n(index.pageOf(s, 1))}", index.pageOf(s, 1))
    }
}
