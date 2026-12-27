# ActiveOBD 3.8.6 — runtime profile и feature-map sample

Дата экспорта: 2026-12-27. Структурированный файл: `docs/activeobd-catalog-export-2026-12-26/activeobd-runtime-profile-sample-6202154007.json`.

Это отдельный runtime sample, извлечённый вместе с `obdConnectionCaps.json` из app-private данных тестового Samsung Galaxy S21. Исходные файлы имели device-side timestamp 2026-12-22 и были извлечены 2026-12-26 без запуска приложения, записи, изменения настроек или диагностического запроса.

## Состав

- `profile`: `manufacturer=1`, `obdProtocol=0`.
- `iismc`: **216 числовых строковых ключей**, из них 70 значений строкой `"true"` и 146 строкой `"false"`.
- Значения `iismc` — именно JSON strings, не Boolean values.

## Ограничения

- Значения ключей `iismc` не расшифрованы; ключи не следует считать PID, DID, `ecuReg` или адресами.
- Это одна конфигурация/сессия, не универсальный профиль ActiveOBD.
- Исходный `connectivityConfiguration.json` не копировался: он содержал Bluetooth MAC, не нужный для каталога.
- `obdConnectionCaps.json` остаётся отдельным vehicle-specific snapshot и не превращается в production-шаблон.

Источник и подробная история: `D:\Progects\REA\rea-work\activeobd_3.8.6_recovered\diagnostics\samsung\caps-capture-2026-12-26\README.md`.
