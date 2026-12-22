package com.shslabs.shstube.core.data

internal interface NetworkFilter {
    val ruleCount: Int
    val native: Boolean get() = false
    fun pageRules(url: String, tokens: String): String? = null
    fun shouldBlock(url: String, pageHost: String, type: BrowserResourceType, thirdParty: Boolean): Boolean
}

/**
 * Independently implemented ABP/uBO network-rule subset for EasyList and EasyPrivacy.
 * Supports URL/domain anchors, separators, wildcards, regexes, exceptions, resource types,
 * domain restrictions, first/third-party, important and badfilter. Cosmetic/scriptlet rules
 * and unknown modifiers are deliberately skipped, never broadened into unconditional blocks.
 */
internal class BrowserFilterEngine private constructor(private val rules: List<Rule>) : NetworkFilter {
    override val ruleCount get() = rules.size
    private val domains = mutableMapOf<String, MutableList<Rule>>()
    private val tokens = mutableMapOf<String, MutableList<Rule>>()
    private val fallback = mutableListOf<Rule>()

    init {
        rules.forEach { rule ->
            when {
                rule.host != null -> domains.getOrPut(rule.host) { mutableListOf() }.add(rule)
                rule.token != null -> tokens.getOrPut(rule.token) { mutableListOf() }.add(rule)
                else -> fallback.add(rule)
            }
        }
    }

    override fun shouldBlock(url: String, pageHost: String, type: BrowserResourceType, thirdParty: Boolean): Boolean {
        val host = browserHost(url) ?: return false
        val lower = url.lowercase()
        var blocked = false
        var allowed = false
        var importantBlock = false
        var importantAllow = false
        fun consider(rule: Rule) {
            if (!rule.matches(url, pageHost, type, thirdParty)) return
            if (rule.exception) {
                allowed = true
                if (rule.important) importantAllow = true
            } else {
                blocked = true
                if (rule.important) importantBlock = true
            }
        }
        var suffix = host
        while (true) {
            domains[suffix]?.forEach(::consider)
            if ('.' !in suffix) break
            suffix = suffix.substringAfter('.')
        }
        val seen = HashSet<String>()
        for (i in 0..lower.length - TOKEN_LENGTH) {
            val token = lower.substring(i, i + TOKEN_LENGTH)
            if (token in tokens && seen.add(token)) tokens[token]?.forEach(::consider)
        }
        fallback.forEach(::consider)
        return !importantAllow && (importantBlock || blocked && !allowed)
    }

    private data class Rule(
        val pattern: String,
        val host: String?,
        val token: String?,
        val exception: Boolean,
        val important: Boolean,
        val matchCase: Boolean,
        val thirdParty: Boolean?,
        val includedTypes: Set<BrowserResourceType>,
        val excludedTypes: Set<BrowserResourceType>,
        val includedDomains: List<String>,
        val excludedDomains: List<String>,
    ) {
        private val expression by lazy(LazyThreadSafetyMode.PUBLICATION) {
            runCatching { Regex(toRegex(pattern), if (matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE)) }.getOrNull()
        }

        fun matches(url: String, pageHost: String, type: BrowserResourceType, thirdParty: Boolean): Boolean {
            if (this.thirdParty != null && this.thirdParty != thirdParty) return false
            if (includedTypes.isNotEmpty() && type !in includedTypes || type in excludedTypes) return false
            if (excludedDomains.any { isDomain(pageHost, it) }) return false
            if (includedDomains.isNotEmpty() && includedDomains.none { isDomain(pageHost, it) }) return false
            // The host index already checked this frequent domain-only form.
            if (host != null && pattern.equals("||$host^", true)) return true
            return expression?.containsMatchIn(url) == true
        }
    }

    companion object {
        private const val TOKEN_LENGTH = 5
        private val domainPrefix = Regex("^\\|\\|([a-zA-Z0-9_-]+(?:\\.[a-zA-Z0-9_-]+)+)(?=[\\^/:]|$)")
        private val tokenPattern = Regex("[a-zA-Z0-9%]{5,}")
        private val types = mapOf(
            "document" to BrowserResourceType.DOCUMENT, "subdocument" to BrowserResourceType.SUBDOCUMENT,
            "frame" to BrowserResourceType.SUBDOCUMENT, "script" to BrowserResourceType.SCRIPT,
            "image" to BrowserResourceType.IMAGE, "stylesheet" to BrowserResourceType.STYLESHEET,
            "font" to BrowserResourceType.FONT, "media" to BrowserResourceType.MEDIA,
            "xmlhttprequest" to BrowserResourceType.XMLHTTPREQUEST, "xhr" to BrowserResourceType.XMLHTTPREQUEST,
            "ping" to BrowserResourceType.PING, "beacon" to BrowserResourceType.PING,
            "object" to BrowserResourceType.OBJECT, "other" to BrowserResourceType.OTHER,
        )

        private fun candidates(text: String) = text.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith('!') && !it.startsWith('[') && '#' !in it }

        // Probe a subscription without allocating a second full matcher before the native install.
        fun hasNetworkRules(text: String, minimum: Int) = candidates(text).distinct()
            .mapNotNull(::parseRule).take(minimum).count() == minimum

        fun parse(texts: List<String>): BrowserFilterEngine {
            val lines = texts.asSequence().flatMap(::candidates).toSet()
            val disabled = lines.filter { it.substringAfterLast('$', "").split(',').contains("badfilter") }
                .map { line ->
                    val options = line.substringAfterLast('$').split(',').filterNot { it == "badfilter" }
                    line.substringBeforeLast('$') + if (options.isEmpty()) "" else "$" + options.joinToString(",")
                }.toSet()
            return BrowserFilterEngine(lines.filterNot { it in disabled }.mapNotNull(::parseRule))
        }

        private fun parseRule(line: String): Rule? {
            val exception = line.startsWith("@@")
            val value = line.removePrefix("@@")
            // A regex may contain '$'; only treat a suffix after its closing slash as modifiers.
            val regexEnd = if (value.startsWith('/')) value.lastIndexOf('/') else -1
            val optionIndex = if (regexEnd > 0) value.indexOf('$', regexEnd + 1) else value.indexOf('$')
            val pattern = if (optionIndex >= 0) value.substring(0, optionIndex) else value
            if (pattern.isBlank()) return null
            val includedTypes = mutableSetOf<BrowserResourceType>()
            val excludedTypes = mutableSetOf<BrowserResourceType>()
            var includedDomains = emptyList<String>()
            var excludedDomains = emptyList<String>()
            var thirdParty: Boolean? = null
            var important = false
            var matchCase = false
            val options = if (optionIndex >= 0) value.substring(optionIndex + 1).split(',') else emptyList()
            options.forEach { raw ->
                val option = raw.lowercase()
                val name = option.removePrefix("~")
                val type = types[name]
                when {
                    type != null -> if (option.startsWith('~')) excludedTypes.add(type) else includedTypes.add(type)
                    option == "third-party" || option == "3p" || option == "~first-party" || option == "~1p" -> thirdParty = true
                    option == "~third-party" || option == "~3p" || option == "first-party" || option == "1p" -> thirdParty = false
                    option == "important" -> important = true
                    option == "match-case" -> matchCase = true
                    option.startsWith("domain=") || option.startsWith("from=") -> {
                        val entries = option.substringAfter('=').split('|')
                        if (entries.any { it.isBlank() || !it.removePrefix("~").matches(Regex("[a-z0-9_.-]+")) }) return null
                        includedDomains = entries.filterNot { it.startsWith('~') }
                        excludedDomains = entries.filter { it.startsWith('~') }.map { it.drop(1) }
                    }
                    // Unsupported modifiers (redirect, removeparam, CSP, cosmetic exceptions, etc.)
                    // must not accidentally become broader network rules.
                    else -> return null
                }
            }
            val host = domainPrefix.find(pattern)?.groupValues?.get(1)?.lowercase()
            val regex = pattern.startsWith('/') && pattern.endsWith('/') && pattern.length > 1
            if (regex && runCatching { Regex(pattern.substring(1, pattern.length - 1)) }.isFailure) return null
            val token = if (host == null && !regex) tokenPattern.findAll(pattern).maxByOrNull { it.value.length }
                ?.value?.take(TOKEN_LENGTH)?.lowercase() else null
            return Rule(pattern, host, token, exception, important, matchCase, thirdParty, includedTypes, excludedTypes, includedDomains, excludedDomains)
        }

        private fun isDomain(host: String, domain: String) = host == domain || host.endsWith(".$domain")

        private fun toRegex(pattern: String): String {
            if (pattern.startsWith('/') && pattern.endsWith('/') && pattern.length > 1) return pattern.substring(1, pattern.length - 1)
            var body = pattern
            val prefix = when {
                body.startsWith("||") -> { body = body.drop(2); "^[a-z][a-z0-9+.-]*://(?:[^/?#]*\\.)?" }
                body.startsWith('|') -> { body = body.drop(1); "^" }
                else -> ""
            }
            val suffix = if (body.endsWith('|')) { body = body.dropLast(1); "$" } else ""
            return prefix + buildString {
                body.forEach { char ->
                    append(when (char) {
                        '*' -> ".*"
                        '^' -> "(?:[^a-zA-Z0-9_%.\\-]|$)"
                        else -> Regex.escape(char.toString())
                    })
                }
            } + suffix
        }
    }
}
