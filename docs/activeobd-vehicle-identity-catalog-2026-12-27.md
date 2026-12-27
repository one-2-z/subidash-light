# ActiveOBD 3.8.6 — отдельный каталог идентификации автомобиля и блоков

Дата: 2026-12-27  
Назначение: собрать в одном месте все найденные поля, похожие на ROM ID, ECU ID, system ID и идентификаторы дополнительных блоков. Это справочник найденных полей и происхождения данных, а не реализация декодера и не универсальная база соответствия ROM автомобилям.

Машиночитаемая версия: `docs/activeobd-catalog-export-2026-12-26/vehicle-identity-catalog.json`.

## 1. Основные идентификаторы

| Поле ActiveOBD | Значение в сохранённом образце | Что можно утверждать | Статус |
|---|---|---|---|
| `ECUID` | `6202154007` | В образце совпадает с ROM ID из ECU AA/SSM identification record | **CONFIRMED** |
| `ECUSYSID` | `A21002` | В образце совпадает с SSM system ID из того же ECU AA record | **CONFIRMED** |
| `TCUID` | `AEE3006000` | Поле заполняется из CVT-labelled AA response; физическая роль ответившего блока не установлена | **CONFIRMED field/source; UNKNOWN module role** |
| `TCUSYSID` | `A21021` | Есть в JSON snapshot; путь запроса/записи найден, смысл ответа и физический отправитель не установлены | **UNKNOWN semantics** |
| `CapsVer` | `1.3.12` | Версия capability-модели; есть конфликт между parser mapping `C59+0x43` и отдельной записью literal в `C59+0x03` | **INFERRED / unresolved** |

Важно: `ECUID` и `ECUSYSID` — названия полей capability JSON. Их совпадение с ROM ID и SSM ID подтверждено на сохранённом образце, но не следует считать все поля ActiveOBD взаимозаменяемыми или универсальными без проверки других профилей.

## 2. Дополнительные идентификаторы модулей

| Поле | Значение в образце | Что известно | Статус |
|---|---|---|---|
| `TPMSID` | `null` | Поле присутствует; service-22 acquisition path найден, смысл ответа не установлен | **UNKNOWN** |
| `TPMSSYSID` | `null` | Поле присутствует; service-22 request/store path найден, смысл ответа не установлен | **UNKNOWN** |
| `VDCID` | `null` | Поле присутствует; service-22 request/store path найден, смысл ответа не установлен | **UNKNOWN** |
| `VDCSYSID` | `null` | ECU-labelled AA response prefix записывается через String→`Jy` wrapper; смысл преобразования не установлен | **CONFIRMED source path; UNKNOWN semantics** |

Вторая AA-запись из захвата содержит `SSM ID=A21021` и идентификатор `AEE3006000` под заголовком `0007E1`. ActiveOBD называет ветку получения `CVTCaps`; это **не доказывает**, что физический ответчик — TCU. Поэтому `TCUID` здесь оставлен как имя поля, а роль модуля — UNKNOWN.

## 3. Сопутствующие поля, не являющиеся идентификаторами автомобиля

| Поле | Значение в образце | Классификация |
|---|---|---|
| `FuelType` | `0` | Контекст/тип топлива; семантика числового значения пока не расшифрована |
| `ELMVer` | `ELM327 v1.5` | Версия OBD-адаптера |
| `STVer`, `STFW` | `null`, `?` | Версия/прошивка ST; живой источник не установлен |
| `VTVer`, `VTFW` | `null`, `null` | Версия/прошивка VT; семантика enum VTFW не расшифрована |
| `AltIds` | `false` | Дополнительный флаг; источник и точная семантика неизвестны |

## 4. Откуда ActiveOBD получает эти данные

1. Во время SSM-идентификации ActiveOBD получает AA response от ECU. В реальном захвате профиля `6202154007` запись под `0007E0` содержит `SSM ID=A21002` и `ROM ID=6202154007`.
2. Внутри ActiveOBD ответ проходит через `ObdReadCapabilitiesCommand` (`AA`). Из ответа выделяются строки, которые записываются в capability model `C59`.
3. Восстановленная parser/live-write crosswalk связывает поля `ECUID`, `ECUSYSID`, `TCUID` и другие с отдельными слотами C59. AA-путь подтверждает происхождение значений, но не означает, что все эти поля — обычные ROM ID.
4. Дополнительные поля (`TCUSYSID`, `TPMSID`, `TPMSSYSID`, `VDCID`) имеют отдельные service-22 request/store пути. Значение ответа и физический responder пока не установлены.

## 5. Пример сохранённого профиля

| Роль записи | Header | SSM ID | ID / ROM |
|---|---|---|---|
| Основная ECU-запись | `0007E0` | `A21002` | `6202154007` |
| Вторая запись, роль не установлена | `0007E1` | `A21021` | `AEE3006000` |

Это данные конкретного реального захвата, а не общий справочник всех Subaru. Последующие тесты ActiveOBD на эмуляторе с профилем `6202154007` являются replay этого захвата и не считаются новой live-идентификацией автомобиля.

## 6. Что держать отдельно

- **Identity:** ROM ID, SSM ID, `ECUID`, `ECUSYSID`, `TCUID`, `TCUSYSID`, `TPMSID`, `TPMSSYSID`, `VDCID`, `VDCSYSID`.
- **Capability/version context:** `CapsVer`, `PIDFlags`, `ECUFlags`, `CVTFlags`, extension/mirror arrays, `Mode44`, `ECUStream`, `TCUStream`, `TCUSSMAuth`.
- **Adapter/software context:** `ELMVer`, `STVer`, `STFW`, `VTVer`, `VTFW`.
- **Telemetry descriptors:** отдельный SSM2 каталог на 164 записи и другие каталоги параметров. Это не таблица идентификации автомобиля.

Не связывать автоматически `TCUID` с TCU, `CVTCaps` с физическим CVT/TCU, а `0007E1` с конкретным блоком управления. Для таких назначений нужны независимые подтверждения.

## 7. Источники

- `D:\Progects\REA\rea-work\activeobd_3.8.6_recovered\diagnostics\samsung\caps-capture-2026-12-26\obdConnectionCaps.json` — сохранённый capability snapshot; его поля и значения выборочно вынесены в новый JSON-каталог SubiDash.
- `D:\Progects\REA\rea-work\ReverseAOBD\evidence\obd-service-isolate-4f-producer-aa-c59-crosswalk-2026-12-21.md` — AA response → C59 identity slots.
- `D:\Progects\REA\rea-work\activeobd_3.8.6_recovered\diagnostics\samsung\caps-capture-2026-12-26\supplemental-json-field-provenance-crosswalk.md` — parser keys, live writes и unresolved `CapsVer` discrepancy.
- `D:\Progects\REA\rea-work\ReverseAOBD\evidence\ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md` — SSM2/AA capture context и A8/E8 runtime correlation.

**Практическая граница:** каталог теперь выделен отдельно и готов для последующего сопоставления с ROM-specific базами SubiDash. Пока он описывает найденные поля и доказательства, не меняя логику подключения или выбора параметров.
