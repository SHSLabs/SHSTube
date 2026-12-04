package com.shslabs.shstube.core.common

/** What SHS Tube writes into saved filenames and media tags. */
object Branding {
    const val APP = "SHS Tube"
    // No publisher website is configured; callers omit these optional tags when blank.
    const val DOMAIN = ""
    const val URL = ""

    /**
     * Added to the end of every file name, before the extension. Letters, digits, spaces, a dash and dots only, so the
     * name stays valid on every phone, SD card (FAT32/exFAT), computer and cloud drive.
     */
    const val FILE_SUFFIX = " - $APP"

    const val DESCRIPTION = "Downloaded with $APP"
    const val ENCODER = APP

    val KEYWORDS = listOf(
        APP, "SHS Tube downloader", "video downloader", "YouTube downloader", "YouTube to MP3",
        "YouTube to MP4", "Facebook video downloader", "Instagram reels downloader", "TikTok downloader without watermark",
        "4K video downloader", "HD video downloader", "music downloader", "MP3 converter", "offline video player",
        "free video downloader", "status saver",
    )

    /** "Song (720p)" → "Song (720p) - SHS Tube"; a name that already ends with it is left alone. */
    fun fileName(base: String): String = if (base.endsWith(FILE_SUFFIX)) base else base + FILE_SUFFIX
}
