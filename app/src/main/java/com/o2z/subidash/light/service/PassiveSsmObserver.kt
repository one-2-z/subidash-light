package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.CanBroadcast
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.KLineTransport
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.SsmTransport
import kotlinx.coroutines.delay

/** Handles passive line observation and CAN-broadcast-only rounds without owning a client or transport. */
internal class PassiveSsmObserver(
    private val onSnapshot: (EcuSnapshot, Long) -> Unit,
    private val onIdle: (Long) -> Unit,
) {
    private var wasPassive = false
    private var wasShared = false

    /** Only listening to CAN: no diagnostic unit answers; values come from what is broadcast. */
    suspend fun canOnlyRound() {
        Repo.link.value = LinkState.CONNECTED
        Repo.linkMessage.value = "Слушаю CAN без диагностики: видно кадров ${CanBroadcast.idsSeen}"
        val now = System.currentTimeMillis()
        onSnapshot(CanBroadcast.snapshot(now), now)
        delay(250)
    }

    /**
     * Another tester polls the ECU, so we keep quiet and take the values it gets. Only requested addresses arrive;
     * the rest stays empty until the line is ours again.
     */
    suspend fun passiveRound(
        transport: SsmTransport,
        addresses: IntArray,
        skip: Set<Int>,
        afSensor: Boolean = true,
        romId: String? = null,
    ) {
        val shared = (transport as? KLineTransport)?.listenOnly == true
        if (!wasPassive || shared != wasShared) {
            wasPassive = true
            wasShared = shared
            Repo.link.value = LinkState.CONNECTED
            Repo.linkMessage.value = if (shared) {
                "K-линия занята другим прибором: только слушаю, показываю то, что спрашивает он"
            } else {
                "Тихий режим: на K-линии второй диагност (ноутбук). Не мешаю ему, читаю то, что он спрашивает"
            }
            SsmTrace.log(
                if (shared) "passive: listening only (another device on the line, by the setting)"
                else "passive: another tester polls the ECU"
            )
        }
        val received = transport.sniffed(addresses, 1500)
        val now = System.currentTimeMillis()
        if (received != null) {
            var snapshot = EcuParams.decode(received.first, received.second, now, skip, romId = romId)
            if (!afSensor) snapshot = snapshot.copy(lambda = null)
            onSnapshot(snapshot, now)
        } else {
            onIdle(now)
        }
        delay(250)
    }

    /** Restores the ordinary session message exactly once when the other tester stops polling. */
    fun resumedFromPassive(romId: String, transportName: String): Boolean {
        if (!wasPassive) return false
        wasPassive = false
        SsmTrace.log("the other tester went quiet: polling again")
        Repo.linkMessage.value = "ROM $romId · $transportName"
        return true
    }
}
