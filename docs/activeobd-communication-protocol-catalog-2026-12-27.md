# ActiveOBD 3.8.6 — каталог протоколов и способов связи

Дата: 2026-12-27  
Машиночитаемая версия: `docs/activeobd-catalog-export-2026-12-26/vehicle-communication-protocol-catalog.json`.

Этот каталог собирает, **какими протоколами и через какие способы связи** обмениваются приложение, адаптер и автомобиль. Важно не смешивать четыре разных уровня:

1. **Диагностический протокол:** Subaru SSM2, SSM4, generic OBD.
2. **Физическая линия:** K-Line или CAN.
3. **Адаптер:** OpenPort, USB KKL, ELM327.
4. **Связь телефона/ПК с адаптером:** USB или Bluetooth SPP/RFCOMM.

Наличие одного уровня не доказывает поддержку остальных. Например, Bluetooth SPP — это связь телефона с адаптером, а не протокол ECU.

## 1. Найденные диагностические протоколы

| Протокол / семейство | Что найдено в ActiveOBD 3.8.6 | Что подтверждено по обмену | Граница |
|---|---|---|---|
| Subaru SSM2 | 164 Info Item descriptors, A8/E8 metadata и parser path | Реальные A8/E8 обмены на CAN и K-Line в независимых SubiDash captures; ActiveOBD capture содержит AA и A8/E8 | Не все 164 записи универсально применимы; исполнение формул ActiveOBD после E8 не доказано |
| Subaru SSM4 | Отдельный каталог из 86 записей: 21 mirror и 65 ext; SSM4 mode/library markers, DTC parser и auth-provider builder | В изученных логах нет подтверждённого SSM4 negotiation/request/response | Существование каталога и компонентов не доказывает, что SSM4 реально согласовывался с автомобилем |
| Generic OBD/CVT | 45 descriptor records; первые 45 AA builder allocations совпадают с ними по allocation site | Набор метаданных восстановлен | Не доказано, что каждая строка — стандартный OBD-II PID или что известен её wire service/address |

### SSM2 — наблюдаемые команды

| Команда | Назначение | Статус и источник |
|---|---|---|
| `AA` | Инициализация/получение идентификатора и capability data в CAN/ELM capture; SubiDash также читает AA по CAN | Подтверждено реальными AA ответами; конкретный init command зависит от транспорта/реализации |
| `BF` | K-Line init в SubiDash | Подтверждено реализацией SubiDash: ожидается ответ с `FF`; не приписывать это ActiveOBD без отдельного доказательства |
| `A8 00` | Чтение упорядоченного списка трёхбайтовых адресов с одним ответом | Подтверждено кодом SubiDash и live captures; ответ `E8` плюс по одному байту на адрес |
| `A8 01` | Непрерывное/потоковое чтение | Подтверждено как K-Line функция SubiDash; поведение ActiveOBD неизвестно. На ROM `5242164007` есть 124 transmit attempts, но ни одного RX stream response |
| `A0` | Чтение непрерывного блока памяти | Подтверждено кодом SubiDash: `E0` плюс запрошенное количество байтов. Не доказано как функция ActiveOBD |
| `B8` | Запись одного байта | Подтверждено кодом SubiDash: `F8` плюс эхо байта. Не доказано как функция ActiveOBD |

В реализации SubiDash для `A8 00` каждый адрес сериализуется как три байта. Ответ должен содержать ровно один байт на адрес. Это описание реализации SubiDash и наблюдаемых wire-векторов, а не утверждение, что весь внутренний код ActiveOBD идентичен.

## 2. Физические транспорты

### K-Line

<badge color="success">Подтверждено live captures</badge>

- SSM кадры в рассмотренных логах имеют форму `80 destination F0 length body checksum`.
- `80 10 F0` — ECU, `80 18 F0` — TCU в тех K-Line сессиях, где endpoint подписан явно.
- Использовались OpenPort 2.0 и USB KKL.
- Есть реальные обмены для ROM `6202154007`, `52421A4007`, `5242164007`.
- В логах OpenPort `att3`/`aro` показывают submit/completion команды адаптера; подтверждение ответа ECU требует отдельного RX.

### CAN + ISO-TP

<badge color="success">Подтверждено raw CAN captures</badge>

- A8/E8 сообщения могут быть длиннее одного CAN кадра и восстанавливаются из ISO-TP First Frame / Consecutive Frame; Flow Control — управляющие кадры транспорта.
- Основная наблюдаемая пара: `7E0 → 7E8`.
- Вторичная пара: `7E1 → 7E9`; её физическая роль не установлена автоматически. Не называть её TCU только по числовому сходству или адресам.
- Для ROM `6202154007` raw CAN AA response на основной паре содержит SSM identity и ROM bytes.
- Успешная длина E8-пакета подтверждает ответ на пакет, но не поддержку каждого адреса внутри него.

## 3. Адаптеры и интерфейсы

| Адаптер / интерфейс | Роль | Что реально наблюдалось |
|---|---|---|
| OpenPort 2.0 | USB-адаптер для K-Line и CAN | Live K-Line SSM TX/RX; также raw CAN/ISO-TP в отдельных SubiDash logs |
| USB KKL | USB serial K-Line adapter | Реальные K-Line A8/E8 сессии, включая отдельные ECU и TCU логические адреса |
| ELM327 | Командный терминальный интерфейс к CAN/ISO-TP | `ATSP6`, `ATSH`, `ATCRA`, затем текстовые A8/E8 и AA команды/ответы |
| Bluetooth SPP/RFCOMM | Связь телефона с ELM адаптером | Samsung HCI snoop и ActiveOBD ELM terminal transcript; это не raw CAN frame capture |

ELM327 скрывает физические CAN кадры и ISO-TP сегментацию за текстовыми командами. Поэтому из строки `A800000008 1` нельзя восстановить конкретный CAN arbitration ID, PCI байты или flow-control кадры, если они отдельно не записаны.

## 4. Какие реальные сессии подтверждают протоколы

| ROM | Сессия | Транспорт / интерфейс | Наблюдение |
|---|---|---|---|
| `6202154007` | SubiDash, 2026-12-25 | OpenPort 2.0 / K-Line | ECU `80 10 F0`: пакеты на 23 и 24 адреса; TCU `80 18 F0`: пакет на 12 адресов; получены соответствующие E8 ответы. Лог идентифицирует JDM Legacy 2.5i 2008 AT |
| `6202154007` | SubiDash, 2026-12-13 | CAN / ISO-TP | Raw CAN кадры A8/E8 и AA; `7E0/7E8` — основной ECU endpoint; `7E1/7E9` — вторичный, роль UNKNOWN. Точная физическая машина не установлена только этим логом |
| `6202154007` | ActiveOBD, 2026-12-21 | Samsung SPP/RFCOMM → ELM → CAN | AA и 2 990 одноканальных A8/E8 terminal exchanges; 2 094 под `7E0`, 896 под `7E1`. Это ELM terminal traffic, не raw CAN |
| `52421A4007` | SubiDash, 2026-12-05 | Bluetooth ELM327 / CAN | AA с ROM/SSM identity и 28 однобайтовых A8/E8 terminal exchanges под `7E0`; TSV — replay fixture, не новая сессия |
| `52421A4007` | SubiDash, 2026-12-12 | OpenPort 2.0 / K-Line | P90, E44–E47, три 32-байтовых Learning blocks и четыре 64-address FLKC reads получили E8 ответы |
| `5242164007` | SubiDash, 2026-12-12 | USB KKL / K-Line | 39 ECU и 109 TCU A8 00 запросов; 145 ответов с совпадающей длиной. 124 A8 01 попытки — только TX, ответов нет |

Эти сессии относятся к разным ROM и автомобилям. Их нельзя сливать в один профиль. Особенно важно не переносить Learning адреса Outback `52421A4007` на пользовательский Legacy `6202154007`.

## 5. SSM4: что именно известно

В отдельном embedded PP payload ActiveOBD 3.8.6 восстановлены 86 SSM4 records: 21 `mirror`, 65 `ext`. Также найдены:

- `SSM4LIB` и два SSM4 enhanced mode enum values;
- `ObdSSM4DTCParser`;
- `ObdServiceSSM4AuthProvider`;
- строковые имена методов `onSSM4ARequest` и `respondSSM4A`.

Это подтверждает наличие SSM4 каталога и отдельных runtime-компонентов в приложении. Но в рассмотренных логах нет SSM4 negotiation или live SSM4 request/response. Неизвестны точный обмен авторизации, выбор режима, транспортная комбинация и применимость всех 86 записей к конкретному ECU.

## 6. Что пока нельзя утверждать

1. Нельзя говорить, что ActiveOBD использует `A8 01` так же, как SubiDash: поведение ActiveOBD неизвестно.
2. Нельзя приписывать ActiveOBD команды `A0` и `B8` только потому, что они есть в SubiDash.
3. Нельзя объявлять `7E1/7E9` TCU без отдельного подтверждения идентичности модуля.
4. Нельзя считать успешный E8 batch доказательством поддержки каждого PID в пакете.
5. Нельзя считать ELM327, OpenPort и KKL названиями диагностических протоколов — это адаптеры/интерфейсы.
6. Нельзя считать наличие SSM4 catalog доказательством успешной SSM4-сессии.

## 7. Исходные материалы

- `docs/activeobd-catalog-export-2026-12-26/raw-protocol-evidence-a8-e8-inventory-2026-12-27.md`
- `docs/activeobd-catalog-export-2026-12-26/can-isotp-a8-00-reassembly-11-logs-2026-12-27.md`
- `docs/activeobd-catalog-export-2026-12-26/ssm4-catalog-inventory.md`
- `docs/activeobd-catalog-export-2026-12-26/CATALOGS_COMPLETE_2026-12-27.md`
- `docs/activeobd-ssm2-crosswalk.md`
- `docs/rom-52421a4007-learning-kline-capture.md`
- `docs/rom-52421a4007-elm-can-capture.md`
- `docs/rom-5242164007-kline-a8-e8-crosswalk-2026-12-26.md`
- `app/src/main/java/com/o2z/subidash/light/ssm/SsmClient.kt`
- `app/src/main/java/com/o2z/subidash/light/ssm/Elm327.kt`
- `app/src/main/java/com/o2z/subidash/light/ssm/IsoTpChannel.kt`
- `app/src/main/java/com/o2z/subidash/light/ssm/OpenPort2.kt`

Каталог не меняет код, список опроса, декодеры или маршрутизацию ECU/TCU. Он только собирает уже имеющиеся сведения и отделяет подтверждённое от неизвестного.
