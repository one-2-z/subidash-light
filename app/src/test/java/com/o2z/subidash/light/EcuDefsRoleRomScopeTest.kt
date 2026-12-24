package com.o2z.subidash.light

import com.o2z.subidash.light.data.EcuDefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EcuDefsRoleRomScopeTest {
    @Test fun legacyRolesStayGlobalAndRomAssignmentsOverrideOnlyTheirRom() {
        val original = """{"iam":"P90","fbkc":"E39"}"""
        val for524 = EcuDefs.setRoleJson(original, "iam", "U_IAM", "52421a4007")
        val for620 = EcuDefs.setRoleJson(for524, "iam", "U_OTHER", "6202154007")

        assertEquals(mapOf("iam" to "U_IAM", "fbkc" to "E39"), EcuDefs.rolesFor(for620, "52421A4007"))
        assertEquals(mapOf("iam" to "U_OTHER", "fbkc" to "E39"), EcuDefs.rolesFor(for620, "6202154007"))
        assertEquals(mapOf("iam" to "P90", "fbkc" to "E39"), EcuDefs.rolesFor(for620, null))
    }

    @Test fun removingRoleOnOneRomMasksLegacyGlobalWithoutDeletingIt() {
        val original = """{"iam":"P90"}"""
        val updated = EcuDefs.setRoleJson(original, "iam", null, "52421A4007")

        assertTrue(EcuDefs.rolesFor(updated, "52421A4007").isEmpty())
        assertEquals(mapOf("iam" to "P90"), EcuDefs.rolesFor(updated, "6202154007"))
        assertEquals(mapOf("iam" to "P90"), EcuDefs.rolesFor(updated, null))
    }

    @Test fun removingRomOverrideRestoresLegacyGlobalFallback() {
        val scoped = EcuDefs.setRoleJson("""{"iam":"P90"}""", "iam", "U_IAM", "52421A4007")
        val restored = EcuDefs.setRoleJson(scoped, "iam", null, "52421A4007")

        assertEquals(mapOf("iam" to "P90"), EcuDefs.rolesFor(restored, "52421A4007"))
    }
}
