package com.o2z.subidash.light.ssm

/** Exact enum values recovered from the ActiveOBD 3.8.6 object pool; these are not Android transport flags. */
enum class ActiveObdConnectivityType(
    val ordinalValue: Int,
    val sourceName: String,
) {
    UNSET(0, "CONNECTIVITY_TYPE_UNSET"),
    WIFI(1, "CONNECTIVITY_TYPE_WIFI"),
    BLE(2, "CONNECTIVITY_TYPE_BLE"),
    BT_RFCOMM(3, "CONNECTIVITY_TYPE_BT_RFCOMM"),
    MFI(4, "CONNECTIVITY_TYPE_MFI");

    companion object {
        private val byOrdinal = entries.associateBy { it.ordinalValue }

        fun fromOrdinal(value: Int): ActiveObdConnectivityType? = byOrdinal[value]
    }
}

/** Static provenance for the five-value connectivity enum list used by the 0x0040FD48 reader. */
object ActiveObdConnectivityTypeEvidence {
    const val SOURCE_BINARY_SHA256 = "e58f58940b7df5e5c7ae73173f594074272a836444c5f2d4c8eed6782d2fb4bc"
    const val SOURCE_LISTING = "evidence/pp.txt"
    const val SOURCE_REFERENCE = "pp+0x60CC..0x6108; reader 0x0040FD48 at evidence/final_pass/f_0x40fd48.txt:46-59"
}
