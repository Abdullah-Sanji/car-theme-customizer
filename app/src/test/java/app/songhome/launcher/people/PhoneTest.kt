package app.songhome.launcher.people

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneTest {
    @Test fun dialableKeepsPlusDigitsStarHash() {
        assertEquals("+962791234567", Phone.dialable("+962 7 9123-4567"))
        assertEquals("*123#", Phone.dialable(" *123# "))
        assertEquals("0791234567", Phone.dialable("(079) 123 4567"))
    }

    @Test fun arabicDigitsAreDialedAndWhatsAppedAsAscii() {
        assertEquals("+962791234567", Phone.dialable("+٩٦٢ ٧ ٩١٢٣-٤٥٦٧"))
        assertEquals(12, Phone.digitCount("+٩٦٢٧٩١٢٣٤٥٦٧"))
        assertEquals("962791234567", Phone.whatsappDigits("٠٧٩١٢٣٤٥٦٧"))
        assertEquals("962791234567", Phone.whatsappDigits("+۹۶۲۷۹۱۲۳۴۵۶۷"))
    }

    @Test fun plusOnlyKeptWhenFirst() {
        assertEquals("9627", Phone.dialable("962+7"))
    }

    @Test fun digitCountCountsDigitsOnly() {
        assertEquals(12, Phone.digitCount("+962 7 9123-4567"))
        assertEquals(0, Phone.digitCount("abc *#"))
    }

    @Test fun waStripsPlusAnd00() {
        assertEquals("962791234567", Phone.whatsappDigits("+962791234567"))
        assertEquals("962791234567", Phone.whatsappDigits("00962791234567"))
    }

    @Test fun waJordanLocal() {
        assertEquals("962791234567", Phone.whatsappDigits("0791234567"))
        assertEquals("962791234567", Phone.whatsappDigits("07 9123 4567"))
    }

    @Test fun waTooShortIsNull() {
        assertNull(Phone.whatsappDigits("12345"))
        assertNull(Phone.whatsappDigits("+12345"))
        assertNull(Phone.whatsappDigits(""))
    }

    @Test fun waOtherCountryUnchanged() {
        assertEquals("971501234567", Phone.whatsappDigits("+971501234567"))
    }

    @Test fun waWithoutCountryCodeIsNull() {
        assertNull(Phone.whatsappDigits("501234567")) // could be anywhere: never guess
    }
}
