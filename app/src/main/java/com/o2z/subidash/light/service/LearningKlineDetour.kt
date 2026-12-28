package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.EcuCaps
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.ElmCanTransport
import com.o2z.subidash.light.ssm.LearnedValues
import com.o2z.subidash.light.ssm.Op2CanTransport
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTransport
import com.o2z.subidash.light.ssm.SsmTrace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Runs the temporary CAN → K-line Learning retry; the surrounding SSM loop remains the session owner. */
internal class LearningKlineDetour(
    private val lineShared: () -> Boolean,
    private val detachCanClient: suspend (SsmClient, EcuLink.LearningRecoveryRequest) -> Boolean,
    private val onDetourStarted: () -> Unit,
    private val openKline: () -> SsmTransport,
    private val syncListenOnly: (SsmTransport) -> Unit,
    private val beforeKlineInit: suspend (SsmTransport) -> Unit,
    private val initializeKline: suspend (SsmClient, EcuLink.LearningRecoveryRequest) -> EcuInit?,
    private val onKlineReady: () -> Unit,
    private val publishAndReadLearning: suspend (SsmClient, EcuInit, EcuLink.LearningRecoveryRequest) -> LearnedValues.Result?,
    private val retireTemporary: suspend (SsmClient?, SsmTransport?) -> Unit,
    private val finishDetour: () -> Unit,
) {
    suspend fun retry(
        currentClient: SsmClient,
        currentInit: EcuInit,
        currentTransport: SsmTransport,
        request: EcuLink.LearningRecoveryRequest,
        sessionTransport: SsmSessionTransportState,
    ): Pair<Boolean, LearnedValues.Result?> {
        if (!currentTransport.isCan ||
            (currentTransport !is Op2CanTransport && currentTransport !is ElmCanTransport) ||
            currentTransport.retired || sessionTransport.buses.none { it } || lineShared() ||
            !sameLearningEcu(request.init, currentInit)) {
            return false to null
        }

        val originalBusIdx = sessionTransport.busIndex
        var detourStarted = false
        var temporaryTransport: SsmTransport? = null
        var temporaryClient: SsmClient? = null
        try {
            request.result.ensureActive()
            val ownsClient = detachCanClient(currentClient, request)
            if (!ownsClient) return false to null
            sessionTransport.clearTransport()
            detourStarted = true
            onDetourStarted()

            request.result.ensureActive()
            if (lineShared()) return true to null
            val openedKline = openLearningRecoveryResource(request.result, openKline) { it.close() }
            temporaryTransport = openedKline
            sessionTransport.setTransport(openedKline, true)
            syncListenOnly(openedKline)
            if (openedKline.isCan || openedKline.passive ||
                (openedKline !is com.o2z.subidash.light.ssm.KLineTransport && lineShared())) return true to null
            beforeKlineInit(openedKline)

            val klineClient = SsmClient(openedKline)
            temporaryClient = klineClient
            request.result.ensureActive()
            val rawInit = initializeKline(klineClient, request)
            request.result.ensureActive()
            onKlineReady()
            val retryInit = rawInit?.let(EcuCaps::apply) ?: return true to null
            if (!sameLearningEcu(currentInit, retryInit)) {
                SsmTrace.log("learning: K-line retry saw a different ECU identity; keeping the CAN snapshot", keep = true)
                return true to null
            }
            val recovered = publishAndReadLearning(klineClient, retryInit, request)
            SsmTrace.log("learning: K-line retry finished", keep = true)
            return true to recovered
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (request.result.isCancelled) return detourStarted to null
            throw cancelled
        } catch (failure: Exception) {
            SsmTrace.log("learning K-line retry failed: ${failure.javaClass.simpleName}")
            return detourStarted to null
        } finally {
            try {
                withContext(NonCancellable) {
                    retireTemporary(temporaryClient, temporaryTransport)
                }
            } finally {
                if (detourStarted) {
                    sessionTransport.finishLearningDetour(temporaryTransport, originalBusIdx)
                    finishDetour()
                }
            }
        }
    }
}
