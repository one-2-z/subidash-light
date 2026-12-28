package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace
import org.json.JSONObject

/** Reads and caches ROM-specific IAM constants once; regular polling never includes these addresses. */
internal class RomIamReader(
    private val context: Context,
    private val publishRomIam: (EngineGuard.RomIam) -> Unit,
) {
    suspend fun read(client: SsmClient, init: EcuInit) {
        val rom = init.romId.uppercase()
        val settings = Repo.settings
        val cache = runCatching { JSONObject(settings.romIamCache) }.getOrDefault(JSONObject())
        val entry = cache.optJSONObject(rom) ?: JSONObject().also { cache.put(rom, it) }
        val definitions = RomRaider.available(context, init, false)

        suspend fun value(parameter: RrParam): Double? {
            val raw = EcuLink.executeSsmCommandOrThrow(EcuCommandKind.READ, expectedClient = client) {
                markTransportStarted()
                runCatchingExceptCancellation { client.read(parameter.addresses) }.getOrNull()
            } ?: return null
            return RomRaider.decode(listOf(parameter), parameter.addresses, raw, definitions)[parameter.id]
        }

        fun cachedFloat(key: String) = if (entry.has(key)) entry.getDouble(key).toFloat() else null
        val constants = RomRaider.romConstants(rom)
        val now = System.currentTimeMillis()
        if (constants.isNotEmpty() && (entry.has("IAM_INIT") ||
                EngineGuard.shouldReadRomIam(entry.optInt("failures"), entry.optLong("lastTry"), now))) {
            if (!entry.has("IAM_INIT")) {
                val values = LinkedHashMap<String, Float>()
                for (parameter in constants) {
                    values[parameter.id] = value(parameter)?.toFloat() ?: break
                }
                val success = values.size == constants.size
                if (success) {
                    values.forEach { (key, number) -> entry.put(key, number.toDouble()) }
                    entry.remove("failures")
                } else {
                    entry.put("failures", entry.optInt("failures") + 1)
                    entry.put("lastTry", now)
                }
                SsmTrace.log("rom iam $rom: $values" + if (success) "" else " refused (${entry.optInt("failures")})", keep = true)
                settings.romIamCache = cache.toString()
            }
            if (entry.has("IAM_INIT")) {
                publishRomIam(
                    EngineGuard.RomIam(
                        cachedFloat("IAM_INIT"), cachedFloat("IAM_CUT"),
                        cachedFloat("IAM_RESTORE"), cachedFloat("IAM_STEP"),
                    ).checked()
                )
            }
        }
        val compared = listOf("P90", "E31").mapNotNull { id -> definitions.firstOrNull { it.id == id } }
        if (compared.size == 2 && !entry.optBoolean("compared")) {
            val iam = compared.map { parameter ->
                value(parameter)?.toFloat()?.let { EngineGuard.iamOf(it, parameter.units) }
            }
            val iamLeft = iam.getOrNull(0)
            val iamRight = iam.getOrNull(1)
            SsmTrace.log(
                "iam $rom: P90 $iamLeft, E31 $iamRight" +
                    if (iamLeft != null && iamRight != null && kotlin.math.abs(iamLeft - iamRight) >= 0.02f) " DIFFER" else "",
                keep = true,
            )
            entry.put("compared", true)
            settings.romIamCache = cache.toString()
        }
    }
}
