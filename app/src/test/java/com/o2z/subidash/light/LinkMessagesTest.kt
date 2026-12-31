package com.o2z.subidash.light

import com.hoho.android.usbserial.driver.SerialTimeoutException
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.o2z.subidash.light.data.Failure
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.LinkMessages
import com.o2z.subidash.light.service.UsbAccess
import com.o2z.subidash.light.service.UsbPermissions
import com.o2z.subidash.light.ssm.Elm327
import com.o2z.subidash.light.ssm.ElmTimeout
import com.o2z.subidash.light.ssm.OpenPort2
import com.o2z.subidash.light.ssm.SsmExchangeResult
import com.o2z.subidash.light.ssm.SsmExchangeResult.NoResponseReason
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException

class LinkMessagesTest {
    @Before fun installDictionary() {
        I18n.install(File("src/main/assets/i18n/en.tsv").readLines())
    }

    @After fun resetDictionary() {
        I18n.english = false
        I18n.install(emptyList())
    }

    private fun checkMessage(message: String, ru: String, en: String) {
        I18n.english = false
        assertEquals(ru, tr(message))
        I18n.english = true
        assertEquals(en, tr(message))
    }

    @Test fun realElmPromptTimeoutDoesNotShowTheCommandOrBlameTheEcu() {
        val output = ByteArrayOutputStream()
        val elm = Elm327(byteArrayOf().inputStream(), output, output)
        val timeout = runCatching { elm.cmd("ATZ", timeoutMs = 0) }.exceptionOrNull()
        assertTrue(timeout is ElmTimeout)
        for (error in listOf(timeout!!, IOException("Ошибка обмена", timeout))) {
            checkMessage(Failure.link(error, "Ошибка связи"),
                "Истекло время ожидания ответа ELM327. Проверьте питание адаптера",
                "Timed out waiting for ELM327. Check the adapter power supply.")
        }
    }

    @Test fun bypassFailureHasTheSameAdviceOnRefusalAndOnAnIncompleteResponse() {
        val timeout = ElmTimeout("01BF", ElmTimeout.Reason.BUS_INIT_AFTER_ATBI)
        for (message in listOf(Failure.link(IOException("Ошибка связи", timeout), "fallback"),
            LinkMessages.initFailed(SsmExchangeResult.AdapterRefused(null, "BUS INIT", busInitAfterAtbi = true), "K-Line"))) {
            checkMessage(message, "ELM327 запускает BUS INIT после ATBI. Для SSM по K-Line используйте KKL или OpenPort 2.0",
                "ELM327 starts BUS INIT after ATBI. Use KKL or OpenPort 2.0 for SSM over K-Line.")
        }
    }

    @Test fun permissionRequestErrorIsNotADenialOrAPortOpenFailure() {
        checkMessage(UsbPermissions.message(UsbAccess.ERROR, "waiting"),
            "Не удалось запросить доступ к USB. Переподключите устройство",
            "Could not request USB access. Reconnect the device.")
    }

    private fun missing(kind: String, other: Boolean = false, recent: Boolean = false, shared: Boolean = false) =
        LinkMessages.missingAdapter(kind, other, recent, shared, candleLight = false)

    @Test fun missingDeviceSuggestsOnlyAnAvailableConnection() {
        checkMessage(missing("auto"),
            "Адаптер не найден. Подключите адаптер по USB, Wi-Fi или Bluetooth",
            "Adapter not found. Connect a USB cable, Wi-Fi adapter or Bluetooth adapter.")
        checkMessage(missing("auto", shared = true),
            "USB-адаптер не найден. Подключите кабель", "USB adapter not found. Connect the cable.")
        checkMessage(missing("kkl"),
            "Кабель KKL не найден. Подключите его к USB", "KKL cable not found. Connect it to a USB port.")
        checkMessage(missing("op2"),
            "OpenPort не найден. Подключите его к USB", "OpenPort not found. Connect it to a USB port.")
        checkMessage(missing("elm_usb"),
            "USB-адаптер ELM327 не найден. Подключите его к USB", "USB ELM327 adapter not found. Connect it to a USB port.")
        checkMessage(missing("canable"),
            "CAN-адаптер не найден. Проверьте USB-подключение и выбранный протокол CAN",
            "CAN adapter not found. Check the USB connection and the selected CAN protocol.")
    }

    @Test fun neitherChipTypeNorHeadUnitRestartCanBeInferredFromMissingAdapter() {
        checkMessage(missing("op2", other = true, recent = true),
            "Выбранный адаптер не найден. Проверьте тип адаптера в настройках или выберите «Авто»",
            "Selected adapter not found. Check the adapter type in settings or select “Auto”.")
        checkMessage(missing("auto", recent = true),
            "Адаптер не найден. Переподключите кабель или попробуйте другой USB-порт",
            "Adapter not found. Reconnect the cable or try another USB port.")
        checkMessage(LinkMessages.ELM_PROBE,
            "Не удалось распознать ELM327. Проверьте питание адаптера и его тип в настройках",
            "Could not identify an ELM327. Check the adapter power supply and the adapter type in settings.")
    }

    @Test fun permissionDialogDenialAndDetachHaveDifferentActions() {
        val waiting = LinkMessages.usbAccess(UsbAccess.WAITING)
        val denied = LinkMessages.usbAccess(UsbAccess.DENIED)
        val missing = LinkMessages.usbAccess(UsbAccess.MISSING)
        assertEquals(LinkState.NO_PERMISSION, waiting.first)
        assertEquals(LinkState.NO_PERMISSION, denied.first)
        assertEquals(LinkState.NO_CABLE, missing.first)
        assertEquals(LinkState.ERROR, LinkMessages.usbAccess(UsbAccess.ERROR).first)
        checkMessage(waiting.second,
            "Разрешите доступ к USB в окне Android. Если окно не появилось, переподключите кабель",
            "Allow USB access in the Android dialog. If the dialog does not appear, reconnect the cable.")
        checkMessage(denied.second,
            "Доступ к USB отклонён. Чтобы запросить его снова, отключите и подключите устройство",
            "USB access denied. Unplug and reconnect the device to request access again.")
        checkMessage(missing.second,
            "USB-устройство недоступно. Проверьте подключение кабеля",
            "USB device unavailable. Check the cable connection.")
    }

    @Test fun failedWirelessConnectionsPreserveNamesAddressesAndPorts() {
        for (endpoint in listOf("192.168.0.10:35000", "192.168.4.1:23", "adapter.local:1234")) {
            checkMessage(LinkMessages.canConnecting(endpoint),
                "Подключение к CAN-адаптеру $endpoint…", "Connecting to the CAN adapter $endpoint…")
            checkMessage(LinkMessages.wifiFailed(endpoint),
                "Не удалось подключиться к $endpoint. Проверьте сеть Wi-Fi и адрес адаптера",
                "Could not connect to $endpoint. Check the Wi-Fi network and adapter address.")
        }
        checkMessage(LinkMessages.bluetoothFailed("OBD2"),
            "Не удалось подключиться к OBD2. Проверьте питание адаптера и сопряжение Bluetooth",
            "Could not connect to OBD2. Check the adapter power supply and Bluetooth pairing.")
        checkMessage(LinkMessages.canProbeFailed("USB 0403:6001"),
            "Не удалось определить CAN-протокол (USB 0403:6001). Проверьте зажигание или выберите протокол вручную",
            "Could not identify the CAN protocol (USB 0403:6001). Check the ignition or select the protocol manually.")
    }

    @Test fun onlyExplicitContentionMeansBusy() {
        for (error in listOf(IOException("open failed: EBUSY"), IOException("wrapped", IOException("Device or resource busy")),
            IOException("Port already open"), IOException("USB port is busy"))) {
            val issue = LinkMessages.usbOpen(error, serial = true)
            assertEquals(LinkMessages.UsbOpenIssue.BUSY, issue)
            checkMessage(issue.message, "USB-порт занят. Закройте программу, которая использует адаптер",
                "USB port busy. Close the app using the adapter.")
        }
        assertEquals(LinkMessages.UsbOpenIssue.BUSY, LinkMessages.usbOpen(IOException("EBUSY"), serial = false))
        checkMessage(LinkMessages.usbOpen(null, serial = false).message,
            "Не удалось открыть USB-устройство. Переподключите кабель или попробуйте другой порт",
            "Could not open the USB device. Reconnect the cable or try another port.")
        for (raw in listOf("Could not claim interface 0", "Reset failed: result=-1", "BUS BUSY", "EACCES", "not EBUSY123")) {
            checkMessage(LinkMessages.usbOpen(IOException(raw), serial = true).message,
                "Не удалось открыть USB-порт. Переподключите кабель или попробуйте другой порт",
                "Could not open the USB port. Reconnect the cable or try another port.")
        }
    }

    @Test fun usbAndSocketTimeoutsDoNotBlameTheCarOrTheInternet() {
        checkMessage(Failure.link(IOException("wrapped", SerialTimeoutException("write", 0)), "Ошибка связи"),
            "Истекло время записи по USB. Переподключите кабель или попробуйте другой USB-порт",
            "USB write timed out. Reconnect the cable or try another USB port.")
        checkMessage(Failure.link(SocketTimeoutException("timeout"), "Ошибка связи"),
            "Истекло время ожидания адаптера. Проверьте его питание и подключение",
            "Adapter timed out. Check its power supply and connection.")
        assertEquals("Сервер не отвечает", Failure.text(SocketTimeoutException()))
    }

    @Test fun openPortCommandWithoutAckDoesNotExposeTheCommand() {
        val port = java.lang.reflect.Proxy.newProxyInstance(
            UsbSerialPort::class.java.classLoader, arrayOf(UsbSerialPort::class.java),
        ) { _, method, _ -> check(method.name == "write"); null } as UsbSerialPort
        val timeout = runCatching { OpenPort2(port).command("ati", timeoutMs = 0) }.exceptionOrNull()
        checkMessage(Failure.link(timeout!!, "Ошибка связи"),
            "Истекло время ожидания ответа OpenPort. Проверьте подключение адаптера",
            "Timed out waiting for OpenPort. Check the adapter connection.")
    }

    @Test fun ecuSilenceIncludesTheTransportButNotAnUnsupportedCarDiagnosis() {
        for (reason in listOf(NoResponseReason.ECU_SILENT, NoResponseReason.TIMEOUT)) {
            for (name in listOf("ELM327, CAN", "KKL, K-Line, DTR 1 RTS 0", "OpenPort 2.0, K-Line")) {
                checkMessage(LinkMessages.initFailed(SsmExchangeResult.NoResponse(reason), name),
                    "Нет ответа ЭБУ по SSM ($name). Проверьте зажигание и выбор шины",
                    "No SSM response from the ECU ($name). Check the ignition and the selected bus.")
            }
        }
    }

    @Test fun adapterAndEcuRefusalsAreNotSilence() {
        fun message(result: SsmExchangeResult) = LinkMessages.initFailed(result, "ELM327, CAN")
        checkMessage(message(SsmExchangeResult.NoResponse(NoResponseReason.ADAPTER_NO_ACK)),
            "Адаптер не подтвердил отправку запроса. Проверьте подключение адаптера",
            "The adapter did not confirm transmission. Check the adapter connection.")
        checkMessage(message(SsmExchangeResult.AdapterRefused(null, "BUS BUSY")),
            "Адаптер отклонил запрос. Проверьте тип адаптера и выбор шины",
            "The adapter rejected the request. Check the adapter type and selected bus.")
        checkMessage(message(SsmExchangeResult.EcuRefused(0xAA, 0x12)),
            "ЭБУ отклонил запрос SSM. Проверьте выбор шины",
            "The ECU rejected the SSM request. Check the selected bus.")
        checkMessage(message(SsmExchangeResult.Malformed("invalid reply")),
            "Не удалось разобрать ответ SSM. Проверьте подключение адаптера и выбор шины",
            "Could not decode the SSM response. Check the adapter connection and selected bus.")
        checkMessage(message(SsmExchangeResult.NoResponse(NoResponseReason.UNKNOWN)),
            "Ошибка связи. Проверьте подключение адаптера", "Link error. Check the adapter connection.")
    }

    @Test fun pendingIsNotAnAdapterPromptTimeoutOrEcuSilence() {
        for (result in listOf(SsmExchangeResult.EcuPending(0xAA),
            SsmExchangeResult.NoResponse(NoResponseReason.PENDING_TIMEOUT),
            SsmExchangeResult.TransportFailure(ElmTimeout("pending", ElmTimeout.Reason.PENDING)))) {
            checkMessage(LinkMessages.initFailed(result, "CAN"),
                "ЭБУ не завершил ответ. Проверьте зажигание и подключение адаптера",
                "Incomplete ECU response. Check the ignition and adapter connection.")
        }
        checkMessage(Failure.link(ElmTimeout("bad frame", ElmTimeout.Reason.INCOMPLETE), "Ошибка связи"),
            "Обмен с ELM327 не завершён. Проверьте подключение адаптера",
            "ELM327 communication incomplete. Check the adapter connection.")
    }

    @Test fun unsentRequestsDoNotAccuseTheEcuOrTheUsbPort() {
        checkMessage(LinkMessages.initFailed(SsmExchangeResult.NoResponse(NoResponseReason.PASSIVE), "KKL"),
            "K-Line в режиме прослушивания. Проверьте настройку «На линии другой прибор»",
            "K-line is in listen-only mode. Check the “Another device on the line” setting.")
        checkMessage(LinkMessages.initFailed(SsmExchangeResult.NoResponse(NoResponseReason.STREAM_BUSY), "KKL"),
            "Не удалось остановить поток K-Line. Дождитесь повторной попытки",
            "Could not stop the K-line stream. Wait for the next attempt.")
    }
}
