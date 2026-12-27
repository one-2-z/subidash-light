# ActiveOBD 3.8.6 SSM2 → SubiDash crosswalk

**Status:** evidence crosswalk; no runtime imports or poll-list changes
**Source:** `ReverseAOBD/evidence/a8-capture-to-sensor-mapping-2026-12-21.md`
**Vehicle evidence:** ROM `6202154007`, SSM ID `A21002`, ELM SPP/RFCOMM terminal capture

## 1. What is directly joined

The capture-backed profile contains 20 positive `(ATSH header, A8 address)` keys. Fourteen directly equal an ActiveOBD SSM2 `ecuReg` after zero-extension: 13 under header `7E0`, one under `7E1`. The table below keeps that header as raw capture context; it does not assign the `7E1` module to ECU or TCU.

| Header / `ecuReg` | Samples and raw bytes | ActiveOBD item | SubiDash candidate | Assessment |
|---|---:|---|---|---|
| `7E0 / 000008` | 226 · `57..68` | Coolant Temperature, `-40` | `EcuParams.COOLANT`; RomRaider `P2`, target 1, `08`, `x-40` | Exact address and decoder-formula parity; derived range 47–64 °C |
| `7E0 / 00000A` | 359 · `92` | A/F Learning #1, `-128/128*100` | `EcuParams.AF_LEARN`; RomRaider `P4`, target 1, `0A` | Exact address/formula parity; descriptor arithmetic gives 14.0625%, replay dashboard has shown 14.1% |
| `7E0 / 000011` | 191 · `9B..AB` | Ignition Timing, `-128/2` | `EcuParams.TIMING`; RomRaider `P10`, target 1, `11` | Exact address/formula parity; candidate arithmetic 13.5–21.5° |
| `7E0 / 000012` | 1 · `3B` | Intake Air Temperature, `-40` | `EcuParams.INTAKE`; RomRaider `P11`, target 1, `12` | Exact address/formula parity; candidate arithmetic 19 °C |
| `7E0 / 000014` | 1 · `F8` | Mass Air Flow, `/100`, `rsize=2` | `EcuParams.MAF_L`; RomRaider `P12` starts at `13`, length 2 (`13+14`) | **Partial overlap only.** `14` is the low byte of SubiDash's two-byte MAF read. Capture key `13` is unresolved; the two samples are not proven to belong to one read. No final MAF value or `rsize`→response-width inference. |
| `7E0 / 000029` | 1 · `00` | Accelerator Pedal Travel, `/255*100` | `EcuParams.PEDAL`; RomRaider `P30`, target 3, `29` | Exact address/formula parity |
| `7E0 / 00003A` | 1 · `00` | Alternator Duty, `*1` | `EcuParams.ALT_DUTY`; RomRaider `P46`, target 1, `3A` | Exact address parity; raw-value parity for this sample |
| `7E0 / 0000D0` | 372 · `40..44` | A/F Correction #3, `-64/128*10` | No `EcuParams` field. RomRaider has `P65` (named “16-bit ECU”) and `P89` (named “32-bit ECU”), both at `D0`, both bundled as one-byte reads but with different formulas | **Unresolved definition collision.** ActiveOBD descriptor-derived arithmetic matches `P89`, not `P65`; evidence does not select the applicable RomRaider variant. The IDs' labels do not establish the read width. |
| `7E0 / 0000F9` | 48 · `10` | IAM, `/16` | RomRaider `P90` and `P153`, both at `F9` with `/16` but different labels | Address/formula candidates; semantic label remains ambiguous. |
| `7E0 / 00010A` | 1 · `00` | Memorized Cruise Speed, `*1` | RomRaider `P82`, target 1, `10A` | Exact address/raw formula candidate; unit is km/h in RomRaider |
| `7E0 / 000113` | 227 · `52..62` | Oil Temperature, `-40` | RomRaider `P122`, target 1, `113`, `x-40` | Exact address/formula parity; candidate range 42–58 °C |
| `7E0 / 00011E` | 275 · `01` | VVL Lift Mode, `*1` | RomRaider `P127`, target 1, `11E` | Exact address/raw-value candidate |
| `7E0 / 000199` | 390 · `80` | FLKC, `-128/4` | RomRaider `P91`, target 1, `199`, `x*0.25-32` | Algebraically equivalent formula candidate; raw sample gives 0° |
| `7E1 / 00001C` | 1 · `AE` | Battery Voltage (ECU-side), `*2/25` | `EcuParams.BATTERY`; RomRaider `P17`, target 3, `1C`, `x*8/100` | Exact address/formula parity (13.92 V); **header role remains UNKNOWN** despite the descriptor's display title. |

`EcuParams` decoder parity is exact for `08`, `0A`, `11`, `12`, `29`, `3A`, and `1C`. The `1C` match is still under `7E1`, so this does not authorize routing it to the ECU endpoint. SubiDash has no fixed `EcuParams` decoder for `D0`, `F9`, `10A`, `113`, `11E`, or `199`; RomRaider candidates are listed above.

## 2. Non-direct `7E1` correlations — not SSM2 joins

| Header / address | Capture | Candidate | Independent SubiDash definitions | Boundary |
|---|---:|---|---|---|
| `7E1 / 0000004D` | 666 · `0A` | AWD clutch duty, `0A / 2 = 5%` | Global 45-row UI catalog ID `0x3ED`; `TcuParams.TRANSFER` at `4D` `/2`; RomRaider `P97`, target 2, `4D` `/2` | Strong numerical/dashboard correlation, not a direct `SSM2.ecuReg` join or proven serializer mapping |
| `7E1 / 00000056` | 225 · `5C..60` | ATF temperature, `raw - 50 = 42..46 °C` | Global catalog ID `0x3EB` “CVT Oil”; `TcuParams.ATF_NEW` at `56`; RomRaider `P104`, target 2, `56`, `x-50` | Strong numerical/dashboard correlation, not a direct SSM2 join. The UI label `CVT Oil` means ATF temperature; it does not prove the vehicle has a CVT. |
| `7E1 / 00000048` | 1 · `00` | Unresolved positive key | Numeric overlap with TCU front-speed address and RomRaider `P93`, target 2 | Candidate only; no name or endpoint assignment |
| `7E1 / 0000004C` | 1 · `00` | Unresolved positive key | Numeric overlap with TCU lock-up-duty address and RomRaider `P96`, target 2 | Candidate only; no name or endpoint assignment |
| `7E1 / 0000004F` | 1 · `20` | Unresolved positive key | Numeric overlap with TCU turbine-RPM address and RomRaider `P99`, target 2 | Candidate only; no name or endpoint assignment |
| `7E0 / 00000013` | 1 · `01` | Unresolved positive key | Numeric overlap with MAF high byte / RomRaider `P12` start address | Candidate only; not a direct ActiveOBD descriptor join and not proven paired with `14` |

The header `7E1` module role remains unnamed. Numeric equality with TCU addresses is not sufficient to label it TCU. Likewise, the global 45-row catalog marks `0x3EB` and `0x3ED` wire mappings UNKNOWN; do not assign `56` or `4D` from catalog IDs or aliases.

## 2.1 Cross-check against the user's 52421A4007 K-Line capture

This is a separate vehicle/session evidence source from the `6202154007` HCI/RFCOMM capture above. The Dec 12 OpenPort 2.0 K-Line capture identifies ROM `52421A4007` and records live reads for P90 at `0x0000F9`, four E44–E47 groups at `0xFF2B64..0xFF2B7F`, three Learning axis blocks at `0x0C6818`, `0x0CB5A4`, `0x0CB588`, and four 64-address FLKC sparse-table ranges at `0xFF2C10..0xFF2E0B` (`rom-52421a4007-learning-kline-capture.md`).

- The ActiveOBD 164-row metadata asset has one exact P90 register candidate: record 68, `IAM (Ignition Advance Multiplier)`, `ecuReg=0000F9`, formula `/16`. The 52421A4007 K-Line capture independently shows an A8 read of `0x0000F9` answered with raw byte `0x10`, and the app reports IAM `1.00`. This is same-address and same-arithmetic cross-source corroboration on the user's ROM. It still does not prove ActiveOBD executes the descriptor formula or that its descriptor instance caused that request.
- No exact `ecuReg` entry exists in the recovered 164-row catalog for the captured E44–E47 addresses, the three Learning axis block bases, or the FLKC sparse-table ranges. These are ROM-/Learning-specific memory reads in the captured SubiDash workflow; the recovered ActiveOBD standard SSM2 catalog does not supply their definitions.
- The imported `52421A4007` XML and ECUFlash BIN are unavailable for independent review. The live response evidence validates the captured addresses' responses, not all 43 imported XML definitions or their scaling. Do not use the neighboring `52521A4007` filename or the `6202154007` HCI capture to fill those gaps.

This cross-check does not alter the `6202154007` capture matches above, assign an endpoint from CAN headers, or promote any ActiveOBD row into polling.

## 3. Evidence limits

- The HCI snoop is real-car SPP/RFCOMM terminal traffic, not raw CAN/ISO-TP. A8 commands and E8 replies are observed as ELM text; raw CAN payloads are inferred from those commands.
- The 14 direct joins establish per-key equality between captured A8 address words and SSM2 `ecuReg` values. They do not close every descriptor-instance → request-object → native TX edge.
- Descriptor formula strings are static metadata. The 164-row table contains 37 unique literal formulas, but no parser/evaluator was found and ARM32 tracing does not connect `bytenr`, `bitnr`, or `formula` to post-processing. Formula execution is UNKNOWN for all 14 capture-matched rows; arithmetic in this document is an inferred interpretation, not a confirmed ECU engineering value.
- `rsize` is used in upstream range/cache eligibility, not as the E8 response width. E8 parser count comes from the selected address-list length.
- Dashboard values are replayed from captured samples. Per-address sample cursors are not timestamped, so matching displayed values are not proof of simultaneous samples.
- ActiveOBD's 2,990 captured A8 transactions are all single-address. Multi-address serialization stride is UNKNOWN. A single-key `A8 00 00 01 13` vector matches SubiDash's single-address request, but do not infer multi-address parity.
- ActiveOBD accepts a positive E8 response, extracts the selected-list byte count and folds raw bytes big-endian. SubiDash preserves ordered raw bytes and requires exactly the requested count; this is a stricter local contract, not byte-for-byte parser parity.
- ActiveOBD A8 01 behavior is UNKNOWN. SubiDash A8 01 streaming remains a K-Line-only capability; ELM CAN reads one address per request, while OpenPort CAN uses ISO-TP for multi-address payloads.

## 4. Integration decisions

1. Keep the 164-row ActiveOBD SSM2 catalog as metadata. Do not add its rows to `Watch`, `EcuParams`, `TcuParams`, `FastPoll` or `SlowPoll` automatically.
2. Use `UnifiedTelemetryCatalog.candidateDefinitionsForActiveObdSsm2()` for exact register-address candidates only. Preserve collisions (`P65`/`P89`, `P90`/`P153`) and partial-byte overlap (`P12` at `13+14`) rather than selecting a convenient match.
3. Keep the single `7E1/1C` direct match endpoint-unassigned. Keep the other `7E1` values as correlations/candidates until module identity is proven.
4. Preserve RomRaider's current ROM/capability filtering and ECU/TCU target separation. No poll-list or decoder changes are authorized by this crosswalk alone.
5. SubiDash protocol regression tests pin the captured single-key A8 vector, its own three-byte-per-address multi-key encoding, exact E8 length and raw-byte order (`SsmExchangeTest`). The initial captured single-byte comparison through existing `EcuParams`/RomRaider decoders is documented in section 5. These tests confirm SubiDash behavior on recorded inputs only; they do not claim ActiveOBD formula/post-processing parity or multi-address parity. Multi-address protocol changes require their own evidence and tests.

## 5. Decoder comparison — captured single-byte values

The 2026-12-21 capture profile contains the exact single-byte E8 data values used by `CapturedSsmDecoderComparisonTest`. The test replays those observed bytes through SubiDash's existing `EcuParams` and bundled RomRaider standard decoders. It verifies the application's conversion behavior; it does **not** establish that ActiveOBD executes its static `formula` field. The ActiveOBD ARM32 trace still ends at raw-byte folding, before any proven descriptor-formula post-processing.

| A8 key | Captured raw data | RomRaider candidate(s) | Decoder comparison | Boundary |
|---|---:|---|---|---|
| `7E0/08` | `57..68` | P2 `x-40`; `EcuParams.COOLANT` | Same one-byte conversion; captured endpoints decode to 47..64 °C | Decoder behavior tested; ActiveOBD formula execution unknown |
| `7E0/0A` | `92` | P4 `(x-128)*100/128`; `EcuParams.AF_LEARN` | Same arithmetic as the descriptor-derived interpretation | Decoder behavior tested; formula execution unknown |
| `7E0/11` | `9B..AB` | P10 `(x-128)/2`; `EcuParams.TIMING` | Same one-byte conversion; captured endpoints decode to 13.5..21.5° | Decoder behavior tested; formula execution unknown |
| `7E0/12` | `3B` | P11 `x-40`; `EcuParams.INTAKE` | Same one-byte conversion; decodes to 19 °C | Decoder behavior tested; formula execution unknown |
| `7E0/14` | `F8` | P12 `x/100`, two bytes at `13+14`; `EcuParams.MAF_H/MAF_L` | **Not comparable as a complete value:** capture key `14` is only the low byte; key `13` was a separate sample, not a proven paired response | No MAF value asserted; response width and pairing remain unknown |
| `7E0/29` | `00` | P30 `x*100/255`; `EcuParams.PEDAL` | Same one-byte conversion | Decoder behavior tested; formula execution unknown |
| `7E0/3A` | `00` | P46 `x`; `EcuParams.ALT_DUTY` | Identity conversion | Decoder behavior tested; formula execution unknown |
| `7E0/D0` | `40..44` | P65 `(x-128)*100/128`; P89 `x*0.078125-5` | P89 matches the descriptor-derived arithmetic; P65 does not | Both candidates retained; capture does not select a ROM/ECU variant |
| `7E0/F9` | `10` | P90 `x/16`; P153 `x/16` | Both decode to 1.0 | Semantic label remains ambiguous; neither candidate selected |
| `7E0/10A` | `00` | P82 `x` | Identity conversion | Decoder behavior tested; descriptor unit is not specified |
| `7E0/113` | `52..62` | P122 `x-40` | Same one-byte conversion; captured endpoints decode to 42..58 °C | Decoder behavior tested; formula execution unknown |
| `7E0/11E` | `01` | P127 `x` | Identity conversion | Decoder behavior tested; semantic label is source metadata |
| `7E0/199` | `80` | P91 `x*0.25-32` | Algebraically equivalent to `(x-128)/4`; decodes to 0° | Decoder behavior tested; formula execution unknown |
| `7E1/1C` | `AE` | P17 `x*8/100`; `EcuParams.BATTERY` | Same arithmetic (`x*0.08`); decodes to 13.92 V | Numeric decoder only; `7E1` endpoint role remains UNKNOWN |

`CapturedSsmDecoderComparisonTest` is intentionally limited to the captured single-byte vectors. It tests the shared standard `EcuParams`/RomRaider conversions, both unresolved D0/F9 candidate definitions without selecting one, and the incomplete MAF layout without manufacturing a two-byte sample. The `7E1/1C` test checks only numeric conversion and does not route the value to ECU or TCU. The test evidence is `APPLICATION_TEST` over `LIVE_CAPTURE` input; it is not a new live ECU test.

The bundled base asset gives both P65 and P89 `addr=D0`, `len=1`, `bit=-1`, and empty storage type. Their display names distinguish “16-bit ECU” and “32-bit ECU” variants, but the imported definitions currently read one byte in both cases. Do not silently reinterpret the display labels as a byte-width declaration.

The capture identifies ROM `6202154007` / SSM `A21002`. These results do not validate ROM-specific extended definitions for `52421A4007`; that ROM has a separate evidence history. The compared rows above are bundled standard definitions, not extended per-ROM RAM definitions. No active polling list, decoder runtime, endpoint assignment, or ROM selection was changed.

For timestamp provenance, the separate `activeobd-rfcomm-transcript-2026-12-21.csv` has 15,599 records. Its E8 response text was reassembled across RFCOMM fragments through the next ELM prompt while tracking the last acknowledged ATSH header. The reconstructed sample counts for all 13 direct `7E0` keys exactly match the profile arrays and this crosswalk (2,093 samples total). The CSV is ELM ASCII over RFCOMM, not raw CAN; it supplies per-request TX/RX timestamps but does not link individual samples to the un-timestamped dashboard XML's sample cursors. The single direct `7E1/1C` request/reply is separately recorded as TX/RX CSV lines 128–129 at 19:42:51.672–19:42:51.710 and remains endpoint-unassigned.

## 6. Evidence references

- `ReverseAOBD/evidence/a8-capture-to-sensor-mapping-2026-12-21.md:5-15,17-32,34-60`
- `ReverseAOBD/experiments/capabilities-emulation/activeobd-trace/src/com/rea/obdsim/CapturedSsmProfile6202154007.java:7-114` — exact ELM-level raw sample arrays from the real-car HCI capture
- `ReverseAOBD/diagnostics/samsung/activeobd-rfcomm-transcript-2026-12-21.csv` — timestamped RFCOMM TX/RX records; E8 fragments must be reassembled through the ELM prompt
- `ReverseAOBD/evidence/ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md:63-103`
- `ReverseAOBD/evidence/ssm2-runtime-parser-fold-arm32-2026-12-21.txt`
- `ReverseAOBD/evidence/activeobd-obd-info-item-catalog-2026-12-21.json`
- SubiDash `EcuParams.kt:83-108,147-180`, `TcuParams.kt:46-110`, `RomRaider.kt:277-313,350-367,438-459`, `SsmClient.kt:975-1015`
