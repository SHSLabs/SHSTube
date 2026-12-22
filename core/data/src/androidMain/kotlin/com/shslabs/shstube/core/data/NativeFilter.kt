package com.shslabs.shstube.core.data

/** The process-wide Android browser repository serializes installs on its IO dispatcher. */
internal object NativeFilter {
    private val available by lazy {
        try {
            System.loadLibrary("shs_adblock")
            true
        } catch (_: LinkageError) { false }
    }

    private external fun install(rules: String): Int
    private external fun check(url: String, source: String, kind: String): Int
    private external fun cosmetics(url: String, tokens: String): String?

    fun compile(texts: List<String>): NetworkFilter {
        val count = if (available) try { install(texts.joinToString("\n")) } catch (_: LinkageError) { -1 } else -1
        if (count < 0) return BrowserFilterEngine.parse(texts)
        return object : NetworkFilter {
            override val ruleCount = count
            override val native = true
            override fun pageRules(url: String, tokens: String) = cosmetics(url, tokens)
            override fun shouldBlock(url: String, pageHost: String, type: BrowserResourceType, thirdParty: Boolean): Boolean =
                check(url, "https://$pageHost/", type.name.lowercase()) == 1
        }
    }
}
