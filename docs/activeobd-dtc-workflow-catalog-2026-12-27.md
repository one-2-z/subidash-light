# ActiveOBD 3.8.6 — каталог DTC workflow

Дата: 2026-12-27. Это инвентарь найденных статических элементов чтения/очистки диагностических кодов неисправностей (DTC), а не доказательство полного набора передаваемых команд.

Структурированные данные: `docs/activeobd-catalog-export-2026-12-26/activeobd-dtc-workflow-catalog-3_8_6.json`.

## Что найдено

- Внутренние операции `READ_TROUBLE_CODES` и `CLEAR_TROUBLE_CODES` в enum `SSM_OPERATION`.
- UI labels: `OBD Read DTC list`, `Extended DTC read`, `Basic DTC read`, `OBD Clear DTC`.
- Workflow чтения DTC: функция `0x5C3CF0`, связанный parser/workflow `0x5C5060`.
- Два объекта запросов с аргументом service `0x19`; второй аргумент равен 2 и 5 соответственно. Это совместимо с UDS ReadDTCInformation subfunctions, но точные байты запроса не доказаны.
- В этом workflow также есть два builder-вызова service `0x22` с сохранёнными входными tuple. Их смысл и wire serialization неизвестны.
- Для очистки найдены предупреждение о сбросе активных ECU/TCU DTC, сообщение о завершении и callback `onDTCCleared`.

## Чего нельзя утверждать

- Не записывать `19 02 5E` и `19 05 FE` как подтверждённые передаваемые команды: известны аргументы конструктора, но не конечная сериализация.
- Не считать вызов общего request/response helper доказательством физической передачи через адаптер.
- Не выводить из DTC workflow наличие чтения ECU Learning/адаптаций. Это отдельная функция, и пользователь подтвердил, что в установленном ActiveOBD её нет.

Первичные материалы: `ReverseAOBD/evidence/dtc-service19-request-builder-trace.txt`, `dtc-parser-5c5060-direct-calls.tsv`, `pool_xrefs_clear_dtc.tsv`, `pool_xrefs_dtc_protocol.tsv`.
