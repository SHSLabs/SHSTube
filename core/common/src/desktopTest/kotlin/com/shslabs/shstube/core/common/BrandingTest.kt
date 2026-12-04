package com.shslabs.shstube.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandingTest {
    @Test
    fun suffixIsAddedOnceAndSafeEverywhere() {
        assertEquals("Song(720p) - SHS Tube", Branding.fileName("Song(720p)"))
        assertEquals("Song - SHS Tube", Branding.fileName(Branding.fileName("Song")))
        // Nothing FAT32, Windows or Android forbids in a name.
        assertTrue(Branding.FILE_SUFFIX.none { it in "\\/:*?\"<>|" || it.code < 32 })
    }

    @Test
    fun mediaMetadataDoesNotAdvertiseThePreviousDeveloper() {
        assertEquals("Downloaded with SHS Tube", Branding.DESCRIPTION)
        assertEquals("SHS Tube", Branding.ENCODER)
        assertTrue(Branding.DOMAIN.isBlank())
        assertTrue(Branding.URL.isBlank())
        assertTrue(Branding.KEYWORDS.none { it.contains("edureminder", ignoreCase = true) })
    }
}
