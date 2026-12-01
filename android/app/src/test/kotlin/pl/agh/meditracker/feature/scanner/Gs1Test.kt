package pl.agh.meditracker.feature.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Gs1Test {
    @Test
    fun ean13() = assertEquals("05909990296026", parseScan("5909990296026"))

    @Test
    fun dataMatrixWithGs() = assertEquals(
        "05909991389901",
        parseScan("010590999138990117271231" + "10AB123\u001D" + "21SN987654"),
    )

    // GTIN nie musi być pierwszy: wcześniejsze pola (numer seryjny, data, seria) są przeskakiwane
    @Test
    fun gtinAfterPrefix() = assertEquals("05909990296026", parseScan("]d2\u001D0105909990296026" + "21X9\u001D" + "17280600" + "10L1"))

    @Test
    fun gtinAfterSerialExpiryAndBatch() =
        assertEquals("05909990296026", parseScan("21X9\u001D" + "17280600" + "10L1\u001D" + "0105909990296026"))

    @Test
    fun humanReadable() = assertEquals("05909990296026", parseScan("(01)05909990296026(17)270131(10)B7"))

    @Test
    fun humanReadableGtinLast() = assertEquals("05909990296026", parseScan("(10)A(1)B(17)270131(01)05909990296026"))

    @Test
    fun parensInBatchAndSerial() = assertEquals(
        "05909990296026",
        parseScan("0105909990296026" + "10A(1)B\u001D" + "21S(2)"),
    )

    @Test
    fun unknownAiAfterGtin() = assertEquals(
        "05909990296026",
        parseScan("0105909990296026" + "17280630" + "10L1\u001D" + "91ABC"),
    )

    @Test
    fun unknownAiBeforeGtin() = assertNull(parseScan("91ABC\u001D" + "0105909990296026"))

    @Test
    fun truncatedGtin() = assertNull(parseScan("17280630" + "01059099902960"))

    @Test
    fun garbage() = assertNull(parseScan("hello"))
}

class EanOfTest {
    @Test
    fun ean13() = assertEquals("5909990296026", eanOf("05909990296026"))

    @Test
    fun ean8() = assertEquals("59012341", eanOf("00000059012341"))

    @Test
    fun alreadyShort() = assertEquals("5909990296026", eanOf("5909990296026"))

    @Test
    fun gtin14WithIndicator() = assertEquals("15909990296023", eanOf("15909990296023"))
}
