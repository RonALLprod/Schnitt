package app.absentmotion.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChinesePhonesTest {
    @Test fun makersAreGroupedIntoTheirFamily() {
        assertEquals("Xiaomi", ChinesePhones.brand("Xiaomi", "Redmi"))
        assertEquals("Xiaomi", ChinesePhones.brand("Xiaomi", "POCO"))
        assertEquals("Huawei", ChinesePhones.brand("HUAWEI", "HONOR"))
        assertEquals("Oppo", ChinesePhones.brand("OnePlus", "OnePlus"))
        assertEquals("Oppo", ChinesePhones.brand("realme", "realme"))
        assertEquals("Vivo", ChinesePhones.brand("vivo", "iQOO"))
        assertEquals("Meizu", ChinesePhones.brand("Meizu", "meizu"))
        assertEquals("Lenovo", ChinesePhones.brand("ZTE", "nubia"))
        assertEquals("Transsion", ChinesePhones.brand("TECNO", "TECNO"))
        assertEquals("Transsion", ChinesePhones.brand("Infinix", "Infinix"))
    }

    @Test fun otherPhonesAreLeftAlone() {
        assertNull(ChinesePhones.brand("Google", "Pixel"))
        assertNull(ChinesePhones.brand("samsung", "SM-S918B"))
        assertNull(ChinesePhones.brand(null, null))
    }
}
