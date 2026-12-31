package com.o2z.subidash.light.service

import android.bluetooth.BluetoothSocket
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.ssm.Multitronics
import com.o2z.subidash.light.ssm.MultitronicsBox
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.EcuSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Owns one Multitronics SPP session and its socket; service-specific work is supplied as callbacks. */
internal class MultitronicsSessionRunner(
    private val serviceActive: () -> Boolean,
    private val clearWatches: () -> Unit,
    private val onSilentResponse: (Long) -> Unit,
    private val onSnapshot: (EcuSnapshot, Long) -> Unit,
    private val closeLogger: () -> Unit,
) {
    suspend fun run(sock: BluetoothSocket, name: String): Boolean {
        val box = closeOnFailure(sock) { connected ->
            MultitronicsBox(connected.inputStream, connected.outputStream, cancellationResource = connected)
        }
        val mt = Multitronics
        try {
            Repo.link.value = LinkState.CONNECTING
            Repo.linkMessage.value = "Подключение к $name (Multitronics)…"
            // Its app asks once a second; a box still busy with the noise of an ELM reset gets a few tries.
            var info: Multitronics.Info? = null
            repeat(4) {
                if (info == null) {
                    info = runSuspendCatching { box.request(mt.IDENTIFY, 1200) }.getOrNull()?.let(mt::info)
                }
            }
            val identified = info ?: return false
            SsmTrace.log("Multitronics: ${identified.model}, «${identified.version}», build ${identified.build}")
            // The build its app 02.10.2026 is made for: another may lay the values out otherwise.
            if (identified.build != 83) SsmTrace.log("Multitronics: build ${identified.build}, the values are read as for 83")
            runSuspendCatching { box.request(mt.clock(), 600) }
            Repo.adapterFound.value = "Bluetooth $name → Multitronics ${identified.model}"
            clearWatches()
            Repo.obdMode.value = false
            Repo.vin.value = ""
            Repo.ecuInit.value = null
            Repo.ecuInitRaw.value = null
            Repo.tcuStatus.value = "АКПП: нет (данные Multitronics)"
            mt.active = true
            val seen = HashSet<String>()
            var failures = 0
            while (serviceActive() && failures < 5 && !Repo.settings.demo &&
                Repo.settings.adapter.let { it == "mt_bt" || it == "auto" || it == "elm_bt" }) {
                val now = System.currentTimeMillis()
                val frame = box.request(mt.STATUS, 1000)?.takeIf { mt.isStatus(it) }
                if (frame == null) {
                    failures++
                    onSilentResponse(now)
                    continue
                }
                failures = 0
                val values = mt.values(frame, seen)
                mt.publish(values)
                Repo.link.value = LinkState.CONNECTED
                Repo.linkMessage.value = "Multitronics ${identified.model} · ${identified.version}" +
                    mt.protocol(frame).takeIf { it > 0 }?.let { " · протокол $it" }.orEmpty()
                val params = mt.params(values)
                if (Repo.rrAvailable.value != params) Repo.rrAvailable.value = params
                Repo.rrPolled.value = params
                Repo.rrValues.value = mt.extras(values)
                Repo.pollAddresses.value = values.size
                onSnapshot(mt.snapshot(values, now, Repo.settings.tankL), now)
                delay((200 - (System.currentTimeMillis() - now)).coerceAtLeast(0))
            }
            if (failures >= 5) {
                Repo.link.value = LinkState.NO_ECU
                Repo.linkMessage.value = "Нет данных от Multitronics. Проверьте питание и подключение Bluetooth"
            }
            return true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            SsmTrace.log("Multitronics: $failure")
            Repo.link.value = LinkState.ERROR
            Repo.linkMessage.value = "Ошибка связи с Multitronics. Проверьте подключение Bluetooth"
            return true
        } finally {
            mt.reset()
            Repo.rrAvailable.value = emptyList()
            Repo.rrPolled.value = emptyList()
            Repo.rrValues.value = emptyMap()
            RrValueAge.clear()
            Repo.rrProvenance.value = emptyMap()
            Repo.rrTrustConflicts.value = emptySet()
            closeLogger()
            runCatching { sock.close() }
        }
    }
}
