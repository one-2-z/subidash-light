# ActiveOBD 3.8.6 — каталог инициализации и диагностической сессии

Структурированные данные: `docs/activeobd-catalog-export-2026-12-26/activeobd-session-initialization-catalog-3_8_6.json`.

## Что выделено

- Внутренние команды инициализации: `init_txon` (ID 750), `init_rxon` (ID 765), `ObdReadCapabilitiesCommand` (ID 785), ещё две операции 766/767 с неизвестным смыслом.
- Статическая startup-последовательность: 15 callsites общего request/response механизма в нескольких функциях. Это не 15 гарантированных запросов за каждое подключение: ветви условные, а названия/содержимое большинства команд не восстановлены.
- Отдельная capability validation: `AA` command object, ECU/CVT selector helpers и внутренние selector pairs. Эти пары не являются доказанными CAN IDs или командами.
- Четыре service-0x22 builder-вызова и два дополнительных 500 ms helper-вызова с сохранёнными аргументами.
- Реальный ELM bootstrap из одного RFCOMM capture: `ATZ`, `ATE0`, `ATL0`, `ATS0`, `ATSP6`, `ATH0`, `ATAL`, `ATI`, `STI`; отдельно сохранены шесть наблюдавшихся header strings.

## Границы

- Internal operation IDs и таймауты — внутренняя модель ActiveOBD, не wire values.
- Для service-0x22 сохранены входные tuples, но точные передаваемые байты и DID mapping не доказаны.
- Оpaque AA response prefix нельзя автоматически называть ROMID или ключом профиля.
- `7E1`, `753`, `7B0` — наблюдавшиеся заголовки; физические роли блоков неизвестны.
- Runtime ELM transcript и статические AOT callsites — разные уровни доказательств.

Источники: `ReverseAOBD/docs/activeobd-protocol-reconstruction-2026-12-21.md`, `ReverseAOBD/evidence/startup-request-sequence-0x5cf130.txt`, `ecu-validator-22-requests-and-followup-helper.txt` и runtime capture summary.
