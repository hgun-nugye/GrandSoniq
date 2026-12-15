package ntu.ntth.grandsoniq.feature.auth.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileNameValidationTest {
    @Test
    fun rejectsNamesShorterThanTwoAfterTrimming() {
        assertNull(validProfileName("   "))
        assertNull(validProfileName(" A "))
        assertEquals("An", validProfileName("An"))
    }

    @Test
    fun capsInputAndRejectsUntrimmedDraftsBeyondTheLimit() {
        val tooLong = "a".repeat(ProfileNameLimit + 1)
        assertNull(validProfileName(tooLong))
        val capped = limitProfileName(tooLong)
        assertEquals(ProfileNameLimit, capped.length)
        assertEquals(capped, validProfileName(capped))
    }

    @Test
    fun neverCutsAnEmojiInHalf() {
        val prefix = "a".repeat(ProfileNameLimit - 1)
        assertEquals(prefix + "🎵", limitProfileName(prefix + "🎵b"))
        assertNull(validProfileName("🎵"))
    }

    @Test
    fun trimsOnlyOuterWhitespaceForValidation() {
        assertEquals("Minh Anh", validProfileName("  Minh Anh  "))
    }
}
