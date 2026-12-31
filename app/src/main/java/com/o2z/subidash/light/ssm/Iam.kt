package com.o2z.subidash.light.ssm

/** Live ignition advance multiplier. Table layouts and reset constants are separate ROM facts. */
internal object Iam {
    val ids = listOf("P90", "E31", "E96", "E111", "E1", "JECS_IAM")

    // CarPulse v1.0-beta42, RomFacts.iam: read on this ROM. No family or part-number fallback.
    const val JECS_ROM = "1904400505"
    private val scale = checkNotNull(RrExpr.parse("x/16"))
    // A standalone byte. Giving it E1's ID would imply an unverified FLKC table at IAM + 2.
    val jecs = RrParam(
        id = "JECS_IAM", kind = RrParam.Kind.EXT, target = 1, name = "IAM (JECS)", nameEn = "IAM (JECS)",
        desc = "22611AG380 · ROM $JECS_ROM", addr = 0x80224A, len = 1, bit = -1,
        units = "multiplier", format = "0.0000", storage = "", expr = scale, deps = emptyList(),
        conversions = mapOf("multiplier" to scale),
    )

    /** Convert the result of the definition's expression once, irrespective of CPU or storage width. */
    fun multiplier(value: Double, units: String): Double {
        val u = units.lowercase()
        return when {
            "raw" in u -> value / 16.0
            "multiplier" in u -> value
            "%" in u || "percent" in u -> value / 100.0
            else -> if (value > 1.5) value / 16.0 else value
        }
    }
}
