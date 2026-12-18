package com.o2z.subidash.light.service

/**
 * Takes what is private out of a log before it leaves the unit (the upload and the preview before it, one text for
 * both). By default VINs, Bluetooth MACs, IPs, names, places and user paths are hidden. ROM IDs, capability bytes,
 * SSM frames, errors and versions stay. A manual preview may explicitly opt in to VIN and the configured adapter MACs;
 * other MACs, IPs and USB serials stay hidden even then.
 *
 * Two ways at once, since the log is free text: the values the app knows are private ([known]: the car's name, the
 * adapter's name) are cut out wherever they are, and the shapes of private things (an IP address, coordinates, what
 * was said, track names, street names) go by pattern. A pattern is a net, not a proof: a new log line with a new
 * private thing has to be added here (see the SsmTrace.log audit of Task 16).
 */
object LogScrub {
    const val HIDDEN = "[скрыто]"

    private val rules: List<Pair<Regex, String>> = listOf(
        // the car's name in the header
        Regex("Машина: «[^»\\n]*»") to "Машина: «$HIDDEN»",
        // IPv4 of a Wi-Fi adapter or a router
        Regex("\\b\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d{1,5})?\\b") to "[IP]",
        // IPv6 endpoints may be bracketed (with a port) or include a zone suffix; avoid matching ordinary HH:mm:ss.
        Regex("(?i)(?<![0-9a-f:])(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}(?:%[a-z0-9_.-]+)?(?![0-9a-f:])") to "IPV6",
        Regex("(?i)(?<![0-9a-f:])(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?::(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?(?:%[a-z0-9_.-]+)?(?![0-9a-f:])") to "IPV6",
        // Keep the USB bridge VID:PID useful for diagnosis, but never its per-device serial number.
        Regex("(?i)\\b([0-9a-f]{4}:[0-9a-f]{4})/[^\\s,;]+") to "$1/[USB_SERIAL]",
        // places
        Regex("-?\\d{1,3}[.,]\\d{4,}(?:\\s*[;,]\\s*|\\s+)-?\\d{1,3}[.,]\\d{4,}") to "[GPS]",
        Regex("(?i)\\b(lat|lon|lng|latitude|longitude)\\b[\"']?\\s*[=:]?\\s*-?\\d+(?:[.,]\\d+)?") to "$1=[GPS]",
        // what was said to the voice control or recognised
        Regex("(?im)^([ \\t]*\\S+ (?:voice|speech|asr|stt|голос)[^:\\n]*\\b(?:heard|text|said|phrase|result|recogni[sz]ed|transcript|сказал\\w*|услышал\\w*)[^:\\n]*:).*$") to "$1 $HIDDEN",
        // tracks: a player error keeps its code, the media id goes; the music index errors carry file names
        Regex("(?m)^([ \\t]*\\S+ player: \\S+) .*$") to "$1 [трек скрыт]",
        Regex("(?m)^([ \\t]*\\S+ music (?:search )?index:).*$") to "$1 $HIDDEN",
        Regex("(?im)^([ \\t]*\\S+ (?:now playing|track|title|artist|album|трек|исполнитель)[^:\\n]*:).*$") to "$1 $HIDDEN",
        // the navigator's wording of a manoeuvre has street names; the icon's name stays
        Regex("(?m)^([ \\t]*\\S+ 2GIS (?:manoeuvre icon|barrier) «[^»\\n]*»):.*$") to "$1: [описание скрыто]",
        // the chip id of an ESP32 screen is the unit's own number
        Regex("(?m)^([ \\t]*\\S+ screen: .*\\bid )\\S*$") to "$1[ид платы скрыт]",
        // files of the user
        Regex("(?:/storage|/sdcard|/mnt|/data/media)/.*") to "[путь]",
    )

    private val keysOnly = Regex("([^,=\\s][^,=]*)=[^,\\n]*")
    private val vin = Regex("(?i)\\b[A-HJ-NPR-Z0-9]{17}\\b")
    private val mac = Regex("(?i)\\b(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}\\b")

    /** [known]: exact private values; [allowedMacs] is the narrow opt-in allowlist for adapter addresses. */
    fun scrub(
        text: String,
        known: Set<String> = emptySet(),
        allowedMacs: Set<String> = emptySet(),
        redactVin: Boolean = true,
    ): String {
        var s = text
        // the long ones first, so a part of a long value does not leave the rest behind
        for (k in known.map { it.trim() }.filter { it.length >= 3 }.sortedByDescending { it.length }) {
            s = Regex(Regex.escape(k), RegexOption.IGNORE_CASE).replace(s, Regex.escapeReplacement(HIDDEN))
        }
        if (redactVin) s = vin.replace(s, HIDDEN)
        s = mac.replace(s) { match ->
            if (allowedMacs.any { it.equals(match.value, ignoreCase = true) }) match.value else "[MAC]"
        }
        // broadcasts of players carry titles in their extras: the keys stay, the values go
        s = broadcast.replace(s) { m -> m.groupValues[1] + keysOnly.findAll(m.groupValues[2]).joinToString(",") { it.groupValues[1].trim() + "=…" } }
        for ((re, to) in rules) s = re.replace(s, to)
        return s
    }

    private val broadcast = Regex("(?m)^([ \\t]*\\S+ bt: broadcast \\S+ )(.*)$")
}
