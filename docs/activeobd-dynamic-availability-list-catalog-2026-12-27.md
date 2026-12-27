# ActiveOBD 3.8.6 — схема динамических availability lists

Структурированный экспорт: `docs/activeobd-catalog-export-2026-12-26/activeobd-dynamic-availability-list-schema-3_8_6.json`.

В `ObdServiceIsolate` найдены две самостоятельные runtime-коллекции `GrowableList`: поля `+0x4B` и `+0x4F`. Обе создаются конструктором `0x3F16C0`, но заполняются разными callback и через разные фильтры.

- `+0x4B`: callback `0x401EEC`; в фильтрации участвуют отдельные capability-поля C59 `PIDFlags`, `VDCExtPIDFlags`, `VDCSYSID`.
- `+0x4F`: callback `0x4021B8`; после очистки условно добавляет числовые Smi/Mint keys из JA._vJb Map с учётом provider state и descriptor mirror ordinal. Ключи принадлежат пространству record index SSM2-каталога `1..164`; это не `ecuReg` адреса.
- Resolver `0x5C69B8` использует эти списки в отдельном пути. Фактическое содержимое конкретного runtime списка не сохранено; смысл ключей `+0x4B` отдельно не установлен.

Это схема динамического runtime output, не статический каталог параметров. Фактическое содержимое конкретных списков не извлечено. Важно: `ObdServiceIsolate +0x4F` — список SSM2 record-index keys, а JSON model `C59 +0x4F` — `TCUID`; одинаковый offset не означает одинаковые данные.

Источники: `ReverseAOBD/evidence/sensor-list-owner-audit.md`, `sensor-list-population-disasm.txt`, `obd-service-isolate-4f-gdt-map-key-resolution-2026-12-21.md`.
