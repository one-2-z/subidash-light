# ActiveOBD 3.8.6 — BLE/GATT transport schema

Структурированная схема: `docs/activeobd-catalog-export-2026-12-26/activeobd-ble-transport-schema.json`; исходный protobuf сохранён как `activeobd-ble-transport-schema.proto`.

В packaged Android plugin `com.signify.hue.flutterreactiveble` найдено **31 protobuf message и 72 поля**. Схема описывает общий BLE/GATT транспорт: поиск устройств, подключение/отключение, service/characteristic discovery, чтение/запись, notify, MTU, RSSI, состояние и ошибки.

Это не OBD/SSM каталог. В ней нет диагностических команд, ECU адресов, Subaru SSM framing или ISO-TP. UUID сервиса и characteristic передаются приложением динамически; фиксированное OBD UUID mapping не найдено.

Повторные копии `bledata.proto` в apktool слоях — один и тот же packaged source, а не отдельные протоколы. Источник: `D:\Progects\REA\rea-work\activeobd_3.8.6_recovered\extracted\bledata.proto`; транспортные границы описаны также в `ReverseAOBD/docs/transports.md`.
