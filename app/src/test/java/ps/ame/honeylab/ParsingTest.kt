package ps.ame.honeylab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.ui.screens.parseReport
import ps.ame.honeylab.util.Num

class ParsingTest {
    @Test fun numbersInArabicAndLatin() {
        assertEquals(17.5, Num.parse("١٧٫٥")!!, 1e-12)
        assertEquals(17.5, Num.parse("17,5")!!, 1e-12)
        assertEquals(18.0, Num.parse("۱۸")!!, 1e-12)
        assertNull(Num.parse("abc"))
    }

    @Test fun labReportOcrParsing() {
        val r = parseReport("Moisture: 17.8 %\nHMF (mg/kg) 12,4\nDiastase activity 18.2 DN\nSucrose 1.1 g/100 g\npH 3.9\nElectrical conductivity 0.45 mS/cm")
        assertEquals("17.8", r[Parameter.MOISTURE]); assertEquals("12.4", r[Parameter.HMF]); assertEquals("18.2", r[Parameter.DIASTASE])
        assertEquals("1.1", r[Parameter.SUCROSE]); assertEquals("3.9", r[Parameter.PH]); assertEquals("0.45", r[Parameter.ELECTRICAL_CONDUCTIVITY])
    }
}
