# Raw protocol evidence inventory — A8/E8, CAN and K-Line

**Date:** 2026-12-27  
**Scope:** read-only inventory of existing SubiDash logs/fixtures and the separate ActiveOBD 3.8.6 capture evidence. This report records what can be populated in ROM-scoped A8/E8 crosswalk rows from raw protocol evidence.  
**Changes:** this report only; no code, polling, fixtures, existing reports, or logs were modified.

## Findings

There are multiple real protocol captures, including a raw CAN capture and OpenPort K-Line captures. They cover different ROMs and must remain separate:

- **ROM `6202154007`:** SubiDash OpenPort 2.0 K-Line raw SSM TX/RX from 2026-12-25, explicitly identified in the log as JDM Legacy 2.5i 2008 AT; a separate SubiDash CAN frame log from 2026-12-13 has raw ISO-TP TX/RX for this ROM but does not establish the exact vehicle identity; ActiveOBD 3.8.6 has a separate real-car Samsung HCI/SPP/RFCOMM ELM capture with A8/E8 terminal traffic.
- **ROM `52421A4007`:** SubiDash ELM327 Bluetooth/CAN raw terminal transcript from 2026-12-05, preserved as a replay fixture; and a separate real OpenPort 2.0 K-Line Learning capture from 2026-12-12. These are distinct sessions on the same ROM. This ROM belongs to a separate Subaru Outback with manual transmission.
- **ROM `5242164007`:** SubiDash USB KKL K-Line raw SSM capture from 2026-12-12, including ECU and TCU A8/E8 exchanges, plus an A8 01 transmit-only stream. The log reports automatic gearbox but does not establish a precise vehicle model.

The strongest raw CAN evidence is `D:/Progects/LOGS/log-2026-12-13_02-29-21-9a649336.txt`: it contains timestamped CAN arbitration IDs, ISO-TP first/consecutive/flow-control frames, A8 requests and E8 responses. Its header reports ROM `6202154007`, adapter type `op2`, bus `can`, and “OpenPort 2.0 не найден”; its device/car identity is not established. Do not attach this capture to the user's specific Legacy solely because the ROM string matches.

## Capture and fixture inventory

| Artifact | Provenance / ROM | Link and raw evidence | Crosswalk use |
|---|---|---|---|
| `D:/Progects/LOGS/log-2026-12-25_13-39-08-7a47e306.txt` | Real SubiDash 0.68 session; ROM `6202154007`; header identifies JDM Legacy 2.5i 2008 AT | OpenPort 2.0 USB, K-Line; raw `TX`/`RX` SSM frames, `att3` submit and `aro` completion, ECU init response and ROM/capability bytes | **Directly fillable** for observed ECU and TCU SSM A8/E8 batches; strong vehicle provenance. |
| `D:/Progects/LOGS/log-2026-12-13_02-29-21-9a649336.txt` | Real SubiDash 0.62 CAN session; ROM field `6202154007`; exact car identity unknown | `CAN TX/RX` frames with timestamps and CAN IDs `7E0/7E8`, `7E1/7E9`; ISO-TP FF/CF/FC and A8/E8 payloads. Header says adapter `op2`, bus `can`, OpenPort 2.0 not found; adapter identity needs caution. | **Directly fillable** for CAN wire rows in this session, with ROM sourced from app metadata rather than a raw AA response. Module role for `7E1/7E9` remains unknown. |
| `D:/Progects/REA/rea-work/ReverseAOBD/diagnostics/samsung/btsnoop_hci.log.evening` and `.last.evening`; `activeobd-rfcomm-transcript-2026-12-21.csv` | Real ActiveOBD 3.8.6 Samsung S21 HCI capture; `AA` response identifies SSM `A21002`, ROM `6202154007` | BR/EDR SPP/RFCOMM. 15,599 decoded RFCOMM rows; 7,065 TX and 8,534 RX UIH frames pass FCS. ELM ASCII commands/replies and acknowledged `ATSH` header; no raw CAN controller frames. | **Directly fillable at ELM-terminal layer** for single-address A8/E8 rows and header context. Not a raw CAN frame source. |
| `app/src/test/resources/elm/6202154007-aa-2026-12-21.tsv` | Derived test fixture copied from ActiveOBD capture | Exact ELM `AA` response only; header `7E0`, 105-byte response, 9-byte identity prefix and 96 capability bytes | Identity/capability fixture only; contains no A8/E8 transactions. Do not count as a separate vehicle capture. |
| `D:/Progects/SubiDash Light logs-20261215T144820Z-1-001/SubiDash Light logs/5ML8A9TR/log-2026-12-05_16-25-35-3c8b93ab.txt.gz`; `app/src/test/resources/elm/52421A4007-can-2026-12-05.tsv` | Real SubiDash source log plus extracted replay fixture; ROM `52421A4007`, SSM `A21002` | ELM327 v1.5 Bluetooth over CAN; setup `ATSP6`, `ATSH7E0`, `ATCRA7E8`; exact ELM commands and response text. Fixture preserves 40 rows: 11 setup, AA, and 28 single-address A8 exchanges. | **Directly fillable at ELM-terminal layer** for 28 one-byte A8/E8 values under `7E0`. Fixture is replay data, not a second live capture. |
| `D:/Progects/SubiDash Light logs-20261215T144820Z-1-001/SubiDash Light logs/5ML8A9TR/log-2026-12-12_15-10-07-3c8b93ab.txt.gz`; `docs/rom-52421a4007-learning-kline-capture.md` | Real SubiDash/OpenPort 2.0 capture; ROM `52421A4007`, SSM `A21002` from raw init | K-Line SSM frames; raw TX/RX, adapter submit/completion and timestamps. Also records an earlier failed CAN attempt, with no positive ECU CAN RX for the relevant Learning reads. | **Directly fillable** for P90, E44–E47, three 32-byte Learning blocks and four 64-address FLKC reads. CAN Learning response rows remain unanswered. |
| `D:/Progects/LOGS/log-2026-12-12_01-59-21-b78cd75f.txt`; `docs/rom-5242164007-kline-a8-e8-crosswalk-2026-12-26.md` | Real SubiDash Light 0.60 / USB KKL capture; ROM `5242164007`, SSM `A21002`; gearbox `at` | K-Line SSM TX/RX, timestamps, ECU `80 10 F0` and TCU `80 18 F0` logical addresses, A8 00 and A8 01 | **Directly fillable** for successful A8 00 ECU/TCU exchanges; A8 01 rows are request-only because no stream RX was captured. |
| `D:/Progects/LOGS/log-2026-12-08_11-23-36-b78cd75f.txt`, `log-2026-12-09_11-12-24-b78cd75f.txt`, `log-2026-12-12_09-20-06-1589e0d7.txt`, `log-2026-12-14_18-44-35-b1d288af.txt`, and other `LOGS` CSVs | SubiDash telemetry exports, some with ROM/VIN/gearbox metadata | Timestamped application-level CSV telemetry; no raw A8/E8, CAN frames, K-Line bytes or transport TX/RX records in the CSV body | Context and ROM/session corroboration only. Cannot populate raw protocol fields. |

## ROM-scoped evidence matrix

### ROM `6202154007`

| Source | Endpoint / header | A8 request evidence | E8 response evidence | What can be filled |
|---|---|---|---|---|
| SubiDash 2026-12-25 OpenPort K-Line, `log-2026-12-25_13-39-08-7a47e306.txt:51-80,143-160` | ECU `80 10 F0`; TCU `80 18 F0` | ECU batch of 23 addresses (`TX` length byte `0x47`) and second batch of 24 addresses (`0x4A`); TCU batch of 12 addresses (`0x26`). | ECU replies include `E8 18` for 23 data bytes and `E8 19` for 24 data bytes; TCU reply includes `E8 0D` for 12 data bytes. Each is logged with adapter `att3` and `aro`. | Full request address order, SSM logical endpoint, declared request length, response service/declared length and raw response bytes for these three batches. This is a live OpenPort K-Line confirmation on the user's identified Legacy. |
| SubiDash 2026-12-13 CAN, `log-2026-12-13_02-29-21-9a649336.txt:1-35,3100-3502` | CAN `7E0→7E8`; `7E1→7E9` | ECU A8 multi-frame request begins `CAN TX 7E0 10 59 A8 ...`; continuation frames carry the ordered 29-address vector. Second endpoint request begins `CAN TX 7E1 10 26 A8 ...` and carries 12 addresses. | ECU response begins `CAN RX 7E8 10 1E E8 ...` with ISO-TP CF continuation and FC; `7E9` response begins `10 0D E8 ...` with continuation. Several cycles are present. | Raw CAN arbitration IDs, frame direction, timestamps, ISO-TP segmentation/flow-control, request address order and response bytes. ROM is log metadata only here; raw `AA`/SSM ROM bytes are not captured in this file. `7E1/7E9` module role remains unknown. |
| ActiveOBD 2026-12-21 HCI/RFCOMM | ELM `ATSH0007e0` and `ATSH0007e1`; header tracked per transaction | 2,990 A8 terminal commands, all single-address; 2,094 under `7E0`, 896 under `7E1`. | 2,990 corresponding ELM terminal responses. 20 positive `(header,address)` keys; 14 direct `SSM2.ecuReg` matches, 2 strong dashboard correlations, 4 unresolved; one negative `7FA812` sample is separately recorded. | ELM request/response text, header context, timestamps from RFCOMM transcript, positive/negative status, single-byte response samples and exact catalog address matches. No raw CAN frame bytes. |

For the 2026-12-13 CAN log, the 29-address ECU A8 vector and 12-address `7E1` vector are directly observable on the wire. The response `0x1E` length for `7E8` corresponds to E8 plus 29 data bytes; `0x0D` for `7E9` corresponds to E8 plus 12 data bytes. The log has repeated request/response cycles and some timeouts. Use the actual paired transaction records rather than treating every TX attempt as answered. The application log's ROM field is useful provenance but is not equivalent to a raw AA identity response.

The ActiveOBD capture provides 14 direct register-address crosswalk rows already documented in `docs/activeobd-ssm2-crosswalk.md:7-41`. The exact rows are `7E0/08`, `0A`, `11`, `12`, `14`, `29`, `3A`, `D0`, `F9`, `10A`, `113`, `11E`, `199`, and `7E1/1C`. Their captured E8 bytes and sample counts are in `ReverseAOBD/evidence/a8-capture-to-sensor-mapping-2026-12-21.md:17-32`. The 2026-12-13 raw CAN vector adds a genuine CAN-side address-list observation for the 29-address batch, but the `7E1` module name is still not established. The 2026-12-25 K-Line capture independently provides live SubiDash K-Line request/response bytes for the 23/24-address ECU batch and 12-address secondary endpoint.

### ROM `52421A4007`

| Source | Endpoint / header | A8 request evidence | E8 response evidence | What can be filled |
|---|---|---|---|---|
| SubiDash ELM327 CAN source, 2026-12-05 | ELM `ATSH7E0`, `ATCRA7E8`; ISO-TP is handled inside the ELM | 28 single-address requests, e.g. `A800000008 1`, `A80000000E 1` | 28 exact one-byte replies, e.g. `E85E`, `E80E`, `E85B`; original source records `>>`/`<<` command/response pairs | ELM terminal request, address, response byte and header/response-filter setup for 28 rows. No raw CAN arbitration frames or ISO-TP segments. |
| `52421A4007-can-2026-12-05.tsv` | Replay fixture derived from the above real source | Same 28 requests, exact ELM text | Same 28 first-pass replies | Use for deterministic parser regression only; it contributes no additional live samples. |
| SubiDash OpenPort 2.0 K-Line Learning capture, 2026-12-12 | ECU SSM `80 10 F0` | P90 one-byte `0000F9`; four E44–E47 groups at `FF2B64..FF2B7F`; three 32-byte blocks at `0C6818`, `0CB5A4`, `0CB588`; four 64-address FLKC ranges at `FF2C10..FF2E0B` | P90 returns `E8 10`; E44–E47 each return four bytes; the three Learning blocks each return 32 bytes; four FLKC reads each return `E8 41` plus 64 zero bytes | Raw K-Line A8/E8 request/response, address ranges, byte counts, response payloads, adapter submit/completion and timestamps. Confirms address groups responded on this ROM. |

The 2026-12-12 K-Line capture also records an earlier CAN attempt. CAN initialization succeeded and unrelated polling A8 reads returned data, but the Learning block requests/responses are not preserved as raw CAN transactions. The final CAN A8 request is logged twice textually, only one occurrence has adjacent adapter submit/completion, and neither has an ECU CAN RX frame. Therefore no CAN Learning E8 row can be marked successful from this session.

### ROM `5242164007`

| Source | Endpoint / header | A8 request evidence | E8 response evidence | What can be filled |
|---|---|---|---|---|
| SubiDash USB KKL K-Line, `D:/Progects/LOGS/log-2026-12-12_01-59-21-b78cd75f.txt` | ECU `80 10 F0`; TCU `80 18 F0`; init SSM `A21002`, ROM `5242164007` | ECU 39 A8 00 requests; TCU 109 A8 00 requests. ECU routine batches contain 23 addresses (8 repeats) and 24 addresses (9 repeats). TCU routine batch contains 12 addresses. Several other bulk A8 00 reads are also logged. | 39/39 ECU responses length-match; 106/109 TCU responses length-match, with three unanswered attempts to the same 12-address batch. | Exact ordered addresses, SSM endpoint, request/response bytes, response count, timestamp, K-Line transport and explicit timeouts. 145 successful response rows from 148 requests. |
| Same log, A8 01 stream | ECU `80 10 F0` | 124 `TX stream ... A8 01` attempts; identical 54-address payload | No RX stream line and no A8 01 response; 125 `stream stopped` events | Request payload only. No E8 response bytes, no success or semantic support claim. |

The 23-address ECU A8 00 list is sent eight times and receives 23 data bytes each time. The same list plus `00010D` is sent nine times and receives 24 data bytes each time. The 12-address TCU routine has 104 matched E8 replies and three unanswered requests. The exact list and RomRaider cross-reference are in `docs/rom-5242164007-kline-a8-e8-crosswalk-2026-12-26.md:18-43,76-95`. The log explicitly marks addresses `22`, `30`, and `3C` unsupported despite successful batch E8 replies; a length-matched batch must not be treated as per-address applicability proof.

## Which crosswalk fields are already fillable

| Crosswalk field | Available evidence | Status / limitation |
|---|---|---|
| ROM ID | Raw SSM init/AA on `52421A4007`, `5242164007`, Dec 25 `6202154007` K-Line; app metadata on Dec 13 `6202154007` CAN; ActiveOBD AA on `6202154007` | Fillable with provenance type recorded. The Dec 13 CAN ROM is app metadata, not raw AA proof. |
| SSM ID / capability bytes | Raw init `A21002` plus capability vector in OpenPort K-Line logs and ELM AA logs; ActiveOBD AA response | Fillable where init/AA transaction is present. Not present in the Dec 13 CAN file as a raw response. |
| Transport | Explicit OpenPort/K-Line, USB KKL/K-Line, ELM327 Bluetooth/CAN, ActiveOBD SPP/RFCOMM; CAN app frame log | Fillable. Keep ELM terminal transport separate from the physical CAN frames represented by ELM commands. |
| Direction and timestamp | Raw SubiDash `TX`/`RX` lines and CAN frame records; ActiveOBD RFCOMM CSV `TX_phone`/`RX_phone` | Fillable for those captures. Replay fixture rows intentionally omit per-transaction timestamps. |
| ECU/TCU logical endpoint | K-Line `80 10 F0` ECU and `80 18 F0` TCU; CAN `7E0/7E8` pair and `7E1/7E9` pair | Fillable where protocol explicitly labels SSM endpoint. `7E1/7E9` role remains UNKNOWN; do not infer it from numeric resemblance alone. |
| CAN arbitration ID / ISO-TP | Dec 13 CAN log: `7E0`, `7E8`, `7E1`, `7E9`; PCI FF/CF/FC and frame bytes | Fillable for that CAN log. Not available from HCI ELM ASCII or the ELM fixture. |
| A8 address list and ordering | K-Line raw SSM request frames; CAN ISO-TP reassembled request payloads; ELM ASCII A8 commands | Fillable for each observed request. Preserve the exact source order. |
| Declared request length / address count | K-Line frame length and decoded addresses; CAN ISO-TP FF length and reassembled A8 payload; ELM one-address command | Fillable for captured requests. ELM fixture confirms single-address commands only. |
| E8 response status and declared length | K-Line `E8 xx`, CAN ISO-TP E8 responses, ELM `E8xx` response text | Fillable for paired positive responses. Negative responses and timeouts must be separate outcomes. |
| Raw response bytes | All three K-Line sets, raw CAN ISO-TP and ELM text | Fillable to the extent retained by the source. ELM text is not a physical CAN frame; ActiveOBD transcript can be reassembled from RFCOMM fragments. |
| Adapter command/ack evidence | OpenPort `att3`/`att5` and `aro`; ELM AT setup; ActiveOBD ELM terminal commands | Fillable where logged. `aro` confirms adapter command completion, not ECU response by itself. |
| Formula, engineering unit and semantic name | Static ActiveOBD descriptors, RomRaider definitions, and separate dashboard/CSV correlations | Not generally proven by raw protocol bytes alone. Keep address response evidence distinct from formula/semantic validation. |
| ActiveOBD descriptor instance → physical TX | Static AOT path plus separate capture correlations | Not closed for every row. Capture equality of header/address and `ecuReg` is a crosswalk join, not proof of full per-instance object lineage. |
| Vehicle identity / VIN provenance | Dec 25 `6202154007` log explicitly identifies JDM Legacy 2.5i 2008 AT; `52421A4007` separate Outback MT provenance; other files vary | Fill only from explicit session provenance. Do not transfer vehicle identity based solely on ROM match. |

## Minimal additional capture

No new capture is needed to fill the raw request/response fields already represented above. Additional captures are only needed for the remaining gaps:

1. **To establish the Dec 13 CAN capture's vehicle and ROM on-wire provenance:** one short CAN session on the same connection containing the SSM `AA` identity transaction (or equivalent raw ECU init), timestamped alongside the A8/E8 exchanges, plus the app's explicit vehicle/adapter metadata. This binds the raw CAN frames to a raw ROM identity and resolves the current metadata-only ROM attribution.
2. **To establish the `7E1/7E9` module role on `6202154007`:** capture the module's own identification response and its request/response pair in the same session, or capture an equivalent explicit ECU/TCU identity exchange. More repeated sensor reads do not resolve module identity.
3. **To compare ActiveOBD and SubiDash on the same `6202154007` session:** a single SubiDash OpenPort K-Line or raw CAN capture already exists on the user's Legacy for the routine ECU/TCU A8/E8 batches; to close exact cross-transport parity, capture the same ordered address batch and endpoint while recording the raw CAN frames or ELM command stream with timestamps. The existing Dec 25 K-Line log supplies a useful paired baseline.
4. **For ROM `5242164007` A8 01:** one successful stream receive capture containing the A8 01 request, adapter submission/completion, all response frames and stop/timeout outcome. Current evidence is TX-only.
5. **For ROM `52421A4007` CAN Learning blocks:** one CAN capture with each Learning A8 request and matching ECU RX/ISO-TP response (or explicit negative/timeout), because the current K-Line capture already supplies successful K-Line data while its CAN attempt lacks the raw positive RX frames.

For every new capture, preserve: exact ROM/SSM init bytes; adapter model/firmware and physical transport; endpoint/header; timestamped TX and RX; full A8 address order and count; raw E8 bytes and declared lengths; ISO-TP PCI/flow-control frames on CAN; adapter submit/ack records; and explicit timeout/negative outcomes. Keep a single session identifier across init, requests and responses.

## Source references

- `docs/rom-52421a4007-learning-kline-capture.md`
- `docs/rom-52421a4007-elm-can-capture.md`
- `docs/rom-5242164007-kline-a8-e8-crosswalk-2026-12-26.md`
- `docs/activeobd-ssm2-crosswalk.md`
- `docs/telemetry-cross-vehicle-comparison-2026-12-26.md`
- `docs/activeobd-catalog-export-2026-12-26/e8-request-consumer-dataflow-2026-12-27.md`
- `app/src/test/resources/elm/52421A4007-can-2026-12-05.tsv`
- `app/src/test/resources/elm/6202154007-aa-2026-12-21.tsv`
- `D:/Progects/LOGS/log-2026-12-13_02-29-21-9a649336.txt`
- `D:/Progects/LOGS/log-2026-12-25_13-39-08-7a47e306.txt`
- `D:/Progects/LOGS/log-2026-12-12_01-59-21-b78cd75f.txt`
- `D:/Progects/REA/rea-work/ReverseAOBD/evidence/samsung-activeobd-runtime-capture-2026-12-21.md`
- `D:/Progects/REA/rea-work/ReverseAOBD/evidence/a8-capture-to-sensor-mapping-2026-12-21.md`
- `D:/Progects/REA/rea-work/ReverseAOBD/diagnostics/samsung/activeobd-rfcomm-transcript-2026-12-21.csv`

