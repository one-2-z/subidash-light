package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.Failure
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.ssm.SsmExchangeResult
import com.o2z.subidash.light.ssm.SsmExchangeResult.NoResponseReason

/** Report the last observed step. A serial chip alone does not identify the cable or the car. */
internal object LinkMessages {
    const val LINK_ERROR = "Ошибка связи. Проверьте подключение адаптера"
    const val LOST = "Связь с ЭБУ потеряна. Проверьте зажигание и подключение адаптера"
    const val ELM_PROBE = "Не удалось распознать ELM327. Проверьте питание адаптера и его тип в настройках"

    fun missingAdapter(kind: String, otherSerial: Boolean, recent: Boolean, shared: Boolean, candleLight: Boolean): String = when {
        candleLight -> "CANable с прошивкой candleLight: приложение работает с прошивкой slcan (как RealDash). Перепрошейте адаптер на slcan"
        kind == "canable" -> "CAN-адаптер не найден. Проверьте USB-подключение и выбранный протокол CAN"
        otherSerial -> "Выбранный адаптер не найден. Проверьте тип адаптера в настройках или выберите «Авто»"
        recent -> "Адаптер не найден. Переподключите кабель или попробуйте другой USB-порт"
        kind == "op2" -> "OpenPort не найден. Подключите его к USB"
        kind == "elm_usb" -> "USB-адаптер ELM327 не найден. Подключите его к USB"
        kind == "auto" && !shared -> "Адаптер не найден. Подключите адаптер по USB, Wi-Fi или Bluetooth"
        kind == "auto" -> "USB-адаптер не найден. Подключите кабель"
        else -> "Кабель KKL не найден. Подключите его к USB"
    }

    // I18n treats a numeric IP and port as one number, so the endpoint must be one placeholder.
    fun canConnecting(endpoint: String) = "Подключение к CAN-адаптеру $endpoint…"

    fun wifiFailed(endpoint: String) = "Не удалось подключиться к $endpoint. Проверьте сеть Wi-Fi и адрес адаптера"

    fun bluetoothFailed(name: String) = "Не удалось подключиться к $name. Проверьте питание адаптера и сопряжение Bluetooth"

    fun canProbeFailed(name: String) = "Не удалось определить CAN-протокол ($name). Проверьте зажигание или выберите протокол вручную"

    fun usbAccess(access: UsbAccess): Pair<LinkState, String> {
        val state = when (access) {
            UsbAccess.MISSING -> LinkState.NO_CABLE
            UsbAccess.DENIED, UsbAccess.WAITING -> LinkState.NO_PERMISSION
            UsbAccess.ERROR -> LinkState.ERROR
            UsbAccess.GRANTED -> error("USB permission already granted")
        }
        return state to UsbPermissions.message(access, "Разрешите доступ к USB в окне Android. Если окно не появилось, переподключите кабель")
    }

    // Only an explicit busy error while opening USB is evidence of contention. In particular,
    // a null Android connection, a failed interface claim or an ELM "BUS BUSY" is not.
    private val busy = Regex("""\b(?:EBUSY|device or resource busy|(?:serial )?port (?:is )?(?:busy|already open))\b""", RegexOption.IGNORE_CASE)

    fun usbOpen(error: Throwable?, serial: Boolean): UsbOpenIssue = when {
        error != null && generateSequence(error) { it.cause }.take(8).any { busy.containsMatchIn(it.message.orEmpty()) } -> UsbOpenIssue.BUSY
        serial -> UsbOpenIssue.PORT
        else -> UsbOpenIssue.DEVICE
    }

    enum class UsbOpenIssue(val message: String) {
        BUSY("USB-порт занят. Закройте программу, которая использует адаптер"),
        PORT("Не удалось открыть USB-порт. Переподключите кабель или попробуйте другой порт"),
        DEVICE("Не удалось открыть USB-устройство. Переподключите кабель или попробуйте другой порт"),
    }

    /** A negative reply and an unacknowledged transmission are both failed inits, but neither is ECU silence. */
    fun initFailed(result: SsmExchangeResult, transport: String): String = when (result) {
        is SsmExchangeResult.NoResponse -> when (result.reason) {
            NoResponseReason.ADAPTER_NO_ACK -> "Адаптер не подтвердил отправку запроса. Проверьте подключение адаптера"
            NoResponseReason.ECU_SILENT, NoResponseReason.TIMEOUT ->
                "Нет ответа ЭБУ по SSM ($transport). Проверьте зажигание и выбор шины"
            NoResponseReason.PENDING_TIMEOUT -> Failure.ECU_INCOMPLETE
            NoResponseReason.PASSIVE -> "K-Line в режиме прослушивания. Проверьте настройку «На линии другой прибор»"
            NoResponseReason.STREAM_BUSY -> "Не удалось остановить поток K-Line. Дождитесь повторной попытки"
            NoResponseReason.UNKNOWN -> LINK_ERROR
        }
        is SsmExchangeResult.AdapterRefused -> if (result.busInitAfterAtbi) Failure.ELM_KLINE_BYPASS
            else "Адаптер отклонил запрос. Проверьте тип адаптера и выбор шины"
        is SsmExchangeResult.EcuRefused -> "ЭБУ отклонил запрос SSM. Проверьте выбор шины"
        is SsmExchangeResult.EcuPending -> Failure.ECU_INCOMPLETE
        is SsmExchangeResult.Malformed -> "Не удалось разобрать ответ SSM. Проверьте подключение адаптера и выбор шины"
        is SsmExchangeResult.TransportFailure -> Failure.link(result.error, LINK_ERROR)
        is SsmExchangeResult.Reply -> error("Successful init")
    }
}
