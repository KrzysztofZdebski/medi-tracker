package pl.agh.meditracker.feature.scanner

private const val GS = '\u001D'

// Z kodu na pudełku potrzebny jest tylko GTIN. W DataMatrix (GS1) stoi on obok daty ważności, serii i numeru
// seryjnego, więc te pola trzeba umieć przeskoczyć. Długości AI o stałej długości; pozostałe kończą się znakiem GS
// albo końcem danych.
private val FIXED = mapOf("01" to 14, "17" to 6)
private val VARIABLE = listOf("10", "21", "710", "711", "712", "713", "714")
private val BRACKETED_AI = Regex("\\((\\d{2,4})\\)")

/** GTIN-14 z zeskanowanego kodu (EAN/UPC albo GS1 DataMatrix); null, gdy go tam nie ma. */
fun parseScan(raw: String): String? {
    // zapis z nawiasami, (01)…(17)…, traktujemy jak separatory GS; nawiasy w danych zostają
    val s = raw.removePrefix("]d2").removePrefix("]C1").removePrefix("]Q3")
        .let { if (it.startsWith("(")) BRACKETED_AI.replace(it) { m -> GS + m.groupValues[1] } else it }
        .trimStart(GS)
    if (s.matches(Regex("\\d{8}|\\d{12,14}"))) return s.padStart(14, '0')

    var i = 0
    while (i < s.length) {
        val fixed = FIXED.keys.firstOrNull { s.startsWith(it, i) }
        if (fixed != null) {
            val end = i + 2 + FIXED.getValue(fixed)
            if (end > s.length) break
            if (fixed == "01") return s.substring(i + 2, end).takeIf { it.all(Char::isDigit) }
            i = if (end < s.length && s[end] == GS) end + 1 else end
            continue
        }
        // nieznanego AI nie da się przeskoczyć
        if (VARIABLE.none { s.startsWith(it, i) }) break
        i = s.indexOf(GS, i).let { if (it < 0) s.length else it } + 1
    }
    return null
}

// GTIN-14 → kod spod kreski, jak w formularzu: EAN-8 albo EAN-13; GTIN-14 z cyfrą wskaźnika zostaje bez zmian
fun eanOf(gtin: String): String {
    val gtin14 = gtin.padStart(14, '0')
    return when {
        gtin14.startsWith("000000") -> gtin14.takeLast(8)
        gtin14.startsWith("0") -> gtin14.drop(1)
        else -> gtin14
    }
}
