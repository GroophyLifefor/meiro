package com.muratkirazkaya.meiro.applog

/**
 * Takes the secrets out of a log line before it is written: the desktop's rules (internal/applog/applog.go `Redact`)
 * and what only the phone's lines can carry (signed audio addresses, e-mail addresses).
 */
object Redact {
    /** What stands in for a secret. */
    const val REDACTED = "<redacted>"

    private class Rule(pattern: String, private val with: String, vararg options: RegexOption) {
        private val re = Regex(pattern, options.toSet())
        fun apply(s: String) = re.replace(s, with)
    }

    private val rules = listOf(
        // Cookie and authorization headers, whole.
        Rule("""\b((?:set-)?cookie|(?:proxy-)?authorization)(["']?\s*[:=]\s*)[^\r\n]*""", "$1$2$REDACTED", RegexOption.IGNORE_CASE),
        // The signed addresses the audio is read from: all after the host, as some carry the signature and the listener's IP address in the path.
        Rule("""((?:googlevideo|sndcdn)\.com(?::\d+)?)(/|%2F)[^\s"'<>]+""", "$1$2$REDACTED", RegexOption.IGNORE_CASE),
        // The session cookies YouTube uses, by name.
        Rule("""\b((?:__Secure-|__Host-)?(?:[1-3]P)?(?:SAPISID|APISID|SID|HSID|SSID|SIDCC|SIDTS|LOGIN_INFO|PSID|PSIDCC|PSIDTS|PAPISID))(=)[^;\s"']+""", "$1$2$REDACTED"),
        Rule("""\b(SAPISIDHASH|SAPISID1PHASH|SAPISID3PHASH|Bearer)(\s+)[^\s,;"']+""", "$1$2$REDACTED", RegexOption.IGNORE_CASE),
        // key=value, key: value and "key":"value" pairs that name a token or a password.
        Rule(
            """\b(SAPISIDHASH|[\w-]*(?:token|secret|password|passwd|api[_-]?key))(["']?\s*[:=]\s*)(?:"[^"\r\n]*"|'[^'\r\n]*'|[^\s,;"'&]+)""",
            "$1$2$REDACTED", RegexOption.IGNORE_CASE,
        ),
        Rule("""[\p{L}\p{N}._%+-]+(?:@|%40)[\p{L}\p{N}-]+(?:\.[\p{L}\p{N}-]+)*\.\p{L}{2,}""", REDACTED),
    )

    fun line(s: String): String = rules.fold(s) { acc, r -> r.apply(acc) }
}
