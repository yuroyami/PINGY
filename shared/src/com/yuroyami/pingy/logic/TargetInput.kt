package com.yuroyami.pingy.logic

import com.yuroyami.pingy.i18n.Strings

/**
 * Turning whatever the user typed into a target we are willing to resolve.
 *
 * This is a trust boundary. The old version stripped four exact scheme prefixes
 * and split on `/`, which let `admin:hunter2@10.0.0.1` through intact, to be
 * persisted to disk and passed to the resolver. It also accepted anything else
 * without complaint, so a typo produced a permanent panel that could only ever
 * report failure.
 */

/**
 * Why a typed target was refused.
 *
 * The reason is a value, not a sentence: the wording lives in the translation
 * catalogue so this stays usable from non-UI code and from tests.
 */
enum class TargetRejection {
    EMPTY,
    CREDENTIALS,
    HAS_PORT,
    IPV6,
    TOO_LONG,
    ILLEGAL_CHARACTERS,
    NOT_A_HOST;

    /** The localized sentence to show for this rejection. */
    fun message(s: Strings): String = when (this) {
        EMPTY -> s.rejectEmpty
        CREDENTIALS -> s.rejectCredentials
        HAS_PORT -> s.rejectPort
        IPV6 -> s.rejectIpv6
        TOO_LONG -> s.rejectTooLong
        ILLEGAL_CHARACTERS -> s.rejectIllegalCharacters
        NOT_A_HOST -> s.rejectNotAHost
    }
}

sealed interface TargetParse {
    data class Valid(val host: String) : TargetParse
    data class Invalid(val reason: TargetRejection) : TargetParse
}

private const val MAX_HOST_LEN = 253

/** The full stops of Chinese and Japanese keyboards. DNS treats each of them as a dot. */
private const val OTHER_DOTS = "\u3002\uFF0E\uFF61"

/**
 * Parse and canonicalize user input into a bare host.
 *
 * Accepts `example.com`, `https://example.com/path?q=1`, `1.1.1.1`, and
 * surrounding whitespace. Rejects credentials, ports, IPv6 literals, control
 * characters and anything that is not a plausible host.
 *
 * An IPv4 address comes back in its plain form, so `010.0.0.1` and an address
 * typed with Arabic digits give the same host as `10.0.0.1`.
 */
fun parseTarget(raw: String): TargetParse {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return TargetParse.Invalid(TargetRejection.EMPTY)
    if (trimmed.any { it.isISOControl() }) {
        return TargetParse.Invalid(TargetRejection.ILLEGAL_CHARACTERS)
    }

    // Strip any scheme, case-insensitively. Matching a fixed list of exact
    // spellings instead lets "Https://" through, glued onto the host name.
    val schemeEnd = trimmed.indexOf("://")
    var rest = if (schemeEnd in 1..10) trimmed.substring(schemeEnd + 3) else trimmed

    // Drop path, query and fragment.
    rest = rest.substringBefore('/').substringBefore('?').substringBefore('#')
    if (rest.isEmpty()) return TargetParse.Invalid(TargetRejection.NOT_A_HOST)

    // Credentials must never reach the resolver, the store or a log line.
    if (rest.contains('@')) return TargetParse.Invalid(TargetRejection.CREDENTIALS)

    // Bracketed IPv6, or a bare address with multiple colons.
    if (rest.startsWith("[") || rest.count { it == ':' } > 1) {
        return TargetParse.Invalid(TargetRejection.IPV6)
    }
    if (rest.contains(':')) return TargetParse.Invalid(TargetRejection.HAS_PORT)

    // "example.com." is the same host
    val host = rest.map { if (it in OTHER_DOTS) '.' else it }.joinToString("").removeSuffix(".")
    if (host.isEmpty()) return TargetParse.Invalid(TargetRejection.NOT_A_HOST)
    if (host.length > MAX_HOST_LEN) return TargetParse.Invalid(TargetRejection.TOO_LONG)

    // An all-numeric dotted form is only ever an IPv4 attempt, so `999.1.1.1` and `1.1.1` are refused
    // here. DNS would take them as names, and the panel could only ever fail.
    val labels = host.split('.')
    if (labels.all { it.isNotEmpty() && it.all(Char::isDigit) }) {
        return plainIpv4(labels)?.let(TargetParse::Valid) ?: TargetParse.Invalid(TargetRejection.NOT_A_HOST)
    }
    if (!isDnsName(labels)) return TargetParse.Invalid(TargetRejection.NOT_A_HOST)
    return TargetParse.Valid(host)
}

/**
 * Stable identity for duplicate detection.
 *
 * Case and a trailing dot do not make a different host, and two panels on one
 * address open two sockets to the same peer. That is the exact condition under
 * which a reply can be attributed to the wrong panel, so collapsing spellings
 * here is a correctness measure, not a convenience.
 */
fun canonicalTargetKey(raw: String): String =
    (parseTarget(raw) as? TargetParse.Valid)?.host?.lowercase()
        ?: raw.trim().lowercase()

/**
 * The plain form of an IPv4 address, or null.
 *
 * [Char.isDigit] is true for the digits of every script, and system resolvers only know the ASCII ones.
 * Some of them also read a leading zero as octal, so `010.0.0.1` would probe 8.0.0.1.
 */
private fun plainIpv4(parts: List<String>): String? {
    if (parts.size != 4 || parts.any { it.length > 3 }) return null
    val octets = parts.map { part -> part.fold(0) { value, digit -> value * 10 + digit.digitToInt() } }
    return if (octets.all { it <= 255 }) octets.joinToString(".") else null
}

/** True for an IPv4 address in its plain form. */
internal fun isIpv4Literal(host: String): Boolean {
    val parts = host.split('.')
    return parts.all { part -> part.isNotEmpty() && part.all(Char::isDigit) } && plainIpv4(parts) == host
}

private fun isDnsName(labels: List<String>): Boolean {
    // A name with no dot is still valid on a local network ("router"), so the
    // requirement is per-label validity rather than a mandatory TLD.
    if (labels.any { it.isEmpty() || it.length > 63 }) return false
    return labels.all { label ->
        label.first().isLetterOrDigit() && label.last().isLetterOrDigit() &&
            label.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    }
}
