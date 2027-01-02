package com.o2z.subidash.light.ecuflash

import org.junit.Assert.*
import org.junit.Test

class FirmwareSimulatorTest {
    private val unit = SimulatedUnit()
    private val profile = unit.profile
    private val store = MemoryBackupStore()
    // Only these in-module tests opt into simulated memory changes.
    private fun fullSimulator(backups: BackupStore = store) = FirmwareSimulator(unit, backups, Capability.entries.toSet())
    private val sim = fullSimulator()
    private val original = SimulatedUnit.fixture(0)
    private val target = SimulatedUnit.fixture(7)

    private fun refused(reason: Refusal, action: () -> Unit) =
        assertEquals(reason, assertThrows(FirmwareRefusal::class.java) { action() }.reason)

    @Test fun compatibilityRequiresEveryProfileFieldAndTheRequestedCapability() {
        val mismatches = listOf(
            profile.copy(controller = "TCU"),
            profile.copy(romId = "SIM-0002"),
            profile.copy(family = "other"),
            profile.copy(revision = "2"),
            profile.copy(protocol = "other"),
            profile.copy(adapter = "other"),
            profile.copy(hardware = "2"),
            profile.copy(adapterFirmware = "2"),
            profile.copy(component = "2"),
            profile.copy(definitions = "fixture-v2"),
            profile.copy(length = profile.length + 1),
            profile.copy(originalSha256 = "0".repeat(64)),
        )
        for (capability in Capability.entries) {
            assertFalse(NoFirmwareTransport.supports(profile, capability))
            for (other in mismatches) {
                assertFalse("$capability for $other", sim.supports(other, capability))
            }
            val limited = FirmwareSimulator(unit, store, setOf(capability))
            assertEquals(listOf(capability), Capability.entries.filter { limited.supports(profile, it) })
        }
    }

    @Test fun noPhysicalProfileOrImplicitCapabilities() {
        refused(Refusal.UNSUPPORTED) { NoFirmwareTransport.identify() }
        refused(Refusal.DIFFERENT_PROFILE) { sim.read(profile.copy(controller = "TCU")) }
        refused(Refusal.DIFFERENT_PROFILE) { sim.backup(profile.copy(adapterFirmware = "2")) }
        val limited = FirmwareSimulator(unit, store, setOf(Capability.IDENTIFY, Capability.READ))
        assertArrayEquals(original, limited.read(profile))
        refused(Refusal.UNSUPPORTED) { limited.backup(profile) }
        refused(Refusal.BACKUP) { sim.trial(profile, target) }
    }

    @Test fun applicationSimulatorCannotChangeMemoryEvenWithAValidTrial() {
        val reader = FirmwareSimulator(unit, store)
        assertEquals(listOf(Capability.IDENTIFY, Capability.READ, Capability.BACKUP),
            Capability.entries.filter { reader.supports(profile, it) })
        val id = reader.backup(profile)
        assertArrayEquals(original, store.load(id))
        refused(Refusal.UNSUPPORTED) { reader.trial(profile, target) }
        val trial = sim.trial(profile, target)
        refused(Refusal.UNSUPPORTED) { reader.program(trial, target, true) }
        refused(Refusal.UNSUPPORTED) { reader.recover(profile, true) }
        assertEquals(Phase.TRIED, reader.phase)
        assertArrayEquals(original, reader.read(profile))
    }

    @Test fun profileTransportAndReferenceMustBeKnownBeforeFirstReply() {
        // A timeout would be the first observable result if the exchange were attempted.
        sim.fault = FirmwareSimulator.Fault.TIMEOUT
        refused(Refusal.DIFFERENT_PROFILE) { sim.backup(profile.copy(protocol = "CAN")) }
        for (permission in listOf(false, null)) {
            unit.permitted = permission
            refused(Refusal.TRANSPORT) { sim.backup(profile) }
        }
        unit.permitted = true
        for (link in listOf(null, profile.copy(adapter = "other"), profile.copy(adapterFirmware = "2"))) {
            unit.connected = link
            refused(Refusal.TRANSPORT) { sim.backup(profile) }
        }
        unit.connected = profile
        for (data in listOf(null, original.copyOf(255), target)) {
            unit.reference = data
            refused(Refusal.RESOURCE) { sim.backup(profile) }
        }
        unit.reference = original
        refused(Refusal.TIMEOUT) { sim.backup(profile) }
        sim.fault = FirmwareSimulator.Fault.NONE
        for (reply in listOf(profile.copy(romId = "SIM-0002"), profile.copy(controller = "TCU"))) {
            unit.reply = reply
            refused(Refusal.DIFFERENT_PROFILE) { sim.backup(profile) }
        }
        assertEquals(Phase.IDLE, sim.phase)
        assertNull(store.load(BackupId(profile, profile.originalSha256)))
    }

    @Test fun storageIsCheckedBeforeIdentificationAndTheLinkIsRecheckedAfterwards() {
        fun denied(destination: BackupStore, reason: Refusal) {
            val reader = FirmwareSimulator(unit, destination)
            reader.fault = FirmwareSimulator.Fault.TIMEOUT
            refused(reason) { reader.backup(profile) }
            assertEquals(Phase.IDLE, reader.phase)
            assertNull(destination.load(BackupId(profile, profile.originalSha256)))
        }
        for (space in listOf(null, 255L)) denied(MemoryBackupStore(capacityBytes = space), Refusal.SPACE)
        for (access in listOf(null, false)) denied(MemoryBackupStore(writable = access), Refusal.STORAGE)
        denied(object : BackupStore by store {
            override fun checkWritable(id: BackupId) { unit.connected = null }
        }, Refusal.TRANSPORT)
    }

    @Test fun badReadCannotReplaceTheVerifiedCopy() {
        val reader = FirmwareSimulator(unit, store)
        val copy = reader.backup(profile)
        unit.memory[255] = 1
        refused(Refusal.IMAGE) { reader.backup(profile) }
        assertArrayEquals(original, store.load(copy))
    }

    @Test fun reportsOnlyContiguousBlocksAndNeverSavesAGapOrDuplicate() {
        val progress = mutableListOf<ReadProgress>()
        val id = sim.backup(profile, progress = { progress += it })
        assertEquals((32..256 step 32).map { ReadProgress(ReadStage.READING, it) } +
            listOf(ReadProgress(ReadStage.SAVING, 256), ReadProgress(ReadStage.VERIFYING, 256)), progress)
        val receive = unit.receive
        for (at in listOf(0, 128, 224)) {
            for (delta in listOf(-32, 0, 32)) {
                progress.clear()
                unit.receive = { offset, size ->
                    if (offset != at) receive(offset, size)
                    else if (delta == 0) receive(offset, size - 1)
                    else receive(offset, size).copy(offset = offset + delta)
                }
                refused(Refusal.INCOMPLETE) { sim.backup(profile, progress = { progress += it }) }
                assertEquals(at, progress.lastOrNull()?.received ?: 0)
                assertArrayEquals(original, store.load(id))
            }
        }
    }

    @Test fun staleConditionsOrAChangedIdentityDuringReadPreventSaving() {
        for (status in listOf(SimulationConditions(fresh = false), SimulationConditions(parked = null),
                SimulationConditions(engineOff = false), SimulationConditions(supplyOk = null),
                SimulationConditions(chargeOk = false))) {
            unit.conditions = SimulationConditions()
            refused(Refusal.CONDITIONS) {
                sim.backup(profile, progress = { if (it.received == 128) unit.conditions = status })
            }
        }
        unit.conditions = SimulationConditions()
        refused(Refusal.DIFFERENT_PROFILE) {
            sim.backup(profile, progress = { if (it.received == 256) unit.reply = profile.copy(romId = "SIM-0002") })
        }
        assertEquals(Phase.IDLE, sim.phase)
        assertNull(store.load(BackupId(profile, profile.originalSha256)))
    }

    @Test fun incompleteReadOrUnverifiedBackupNeverAdvances() {
        sim.fault = FirmwareSimulator.Fault.SHORT_READ
        refused(Refusal.INCOMPLETE) { sim.backup(profile) }
        val broken = FirmwareSimulator(unit, object : BackupStore {
            override fun checkWritable(id: BackupId) = Unit
            override fun save(id: BackupId, bytes: ByteArray) = Unit
            override fun load(id: BackupId) = ByteArray(1)
        })
        refused(Refusal.BACKUP) { broken.backup(profile) }
        assertEquals(Phase.IDLE, sim.phase)
        assertNull(store.load(BackupId(profile, profile.originalSha256)))
    }

    @Test fun trialIsReadOnlyAndBoundToExactBytesAndExplicitConfirmation() {
        val copy = sim.backup(profile)
        store.load(copy)!!.fill(2)
        assertArrayEquals(original, store.load(copy))
        refused(Refusal.IMAGE) { sim.trial(profile, ByteArray(target.size)) }
        val old = sim.trial(profile, target)
        val current = sim.trial(profile, target)
        refused(Refusal.STALE) { sim.program(old, target, true) }
        refused(Refusal.STALE) { sim.program(current, SimulatedUnit.fixture(9), true) }
        refused(Refusal.CONFIRMATION) { sim.program(current, target, false) }
        assertArrayEquals(original, sim.read(profile))
        sim.program(current, target, true)
        assertArrayEquals(target, sim.read(profile))
        assertEquals(Phase.VERIFIED, sim.phase)
        refused(Refusal.STALE) { sim.program(current, target, true) }
        assertArrayEquals(original, store.load(copy))
    }

    @Test fun interruptionAndVerificationFailureRequireExplicitRecovery() {
        for (fault in listOf(FirmwareSimulator.Fault.INTERRUPT, FirmwareSimulator.Fault.VERIFY)) {
            sim.backup(profile)
            val trial = sim.trial(profile, target)
            sim.fault = fault
            refused(Refusal.INTERRUPTED) { sim.program(trial, target, true) }
            val reopened = fullSimulator()
            assertEquals(Phase.RECOVERY_REQUIRED, reopened.phase)
            refused(Refusal.RECOVERY) { reopened.backup(profile) }
            refused(Refusal.CONFIRMATION) { reopened.recover(profile, false) }
            refused(Refusal.DIFFERENT_PROFILE) { reopened.recover(profile.copy(romId = "OTHER"), true) }
            refused(Refusal.BACKUP) { fullSimulator(MemoryBackupStore()).recover(profile, true) }
            assertEquals(Phase.RECOVERY_REQUIRED, reopened.phase)
            reopened.recover(profile, true)
            assertEquals(Phase.RESTORED, reopened.phase)
            assertArrayEquals(original, reopened.read(profile))
            refused(Refusal.RECOVERY) { reopened.recover(profile, true) }
        }
    }
}
