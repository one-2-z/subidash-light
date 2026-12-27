# ActiveOBD 3.8.6 — ROM-scoped SSM2 evidence matrix

**Date:** 2026-12-27
**Scope:** independent synthesis of the 164-row ActiveOBD SSM2 descriptor export, the existing RomRaider crosswalk, and available real SubiDash / ActiveOBD captures.
**Change policy:** this is a new report only. No existing files, catalog exports, production code, decoder, or polling configuration were changed.

## 1. Executive result

The 164-row export is a static metadata catalogue, not a per-ROM applicability list. Its `ecuReg` values can be compared to observed A8 addresses and RomRaider definitions, but the static export itself carries no ROM or ECU/TCU endpoint field.

The current evidence supports three distinct levels:

1. **Catalog/address match:** a descriptor address exactly matches an observed A8 key or a RomRaider start/range. This can be filled for many rows now.
2. **Real response:** a real, ROM-identified log contains the matching request and positive E8 response. This can be filled for a narrower subset and must remain scoped to that ROM, endpoint and capture.
3. **Decoded value:** an application result or decoder test is correlated with the bytes. This exists for a few cases, most strongly IAM `0xF9` on `52421A4007`; it does not prove ActiveOBD executes its static `formula` field at runtime.

No evidence justifies promoting all 164 rows, assigning every `7E1` key to TCU, interpreting a successful multi-address E8 as proof every position is supported, or treating CSV columns as raw endpoint/address evidence.

## 2. Evidence vocabulary

| Level | Required evidence | What it does not mean |
|---|---|---|
| `CATALOG_MATCH` | Exact `ecuReg`/A8 address equality, or explicitly qualified RomRaider start/range overlap | Does not prove a request or ECU support |
| `REAL_RESPONSE` | ROM-identified real capture with the request and corresponding positive E8 payload | Does not prove semantic label, scaling, or that every position in a batch is supported |
| `DECODE_CORROBORATED` | Raw response plus an observed application result or independently exercised decoder with a clear relationship | Does not prove ActiveOBD's own descriptor formula is the executed runtime decoder |
| `REQUEST_ONLY` | Real request/list contains the address/range, but no corresponding response | Must not be promoted to `REAL_RESPONSE` |
| `APP_OUTPUT_ONLY` | CSV or dashboard output exists, but no paired raw request/response/address mapping | Cannot establish endpoint, address, formula source, or response |
| `REPLAY_ONLY` | Recorded input is replayed through a test adapter or emulator | Confirms the replayed software path, not a new live ECU transaction |

`CONFIRMED` always means confirmed only within the named evidence source and scope. `INFERRED` and `UNKNOWN` are retained wherever a join or semantic step is missing.

## 3. Static 164-row export and RomRaider crosswalk

### 3.1 Catalogue-wide structural comparison

The source export contains 164 contiguous SSM2 records (`1..164`) and 164 unique `SSM2.ecuReg` values. The static comparison with the current bundled global RomRaider standard definitions reports:

| Static comparison | Count | Matrix treatment |
|---|---:|---|
| ActiveOBD SSM2 descriptors | 164 | Static catalogue rows; no ROM scope inherent in export |
| Global RomRaider address candidates | 164 | `CATALOG_MATCH` only |
| Exact RomRaider start-address matches | 146 | Exact address candidate |
| Component-byte/range overlaps | 18 | Partial/range candidate; do not call exact start-address equality |
| Algebraically matching formula candidate pairs | 161 / 167 | Static arithmetic parity, not runtime decode proof |
| Exact byte/bit selector-coordinate matches | 164 candidate rows across 162 descriptors | Coordinate correspondence only; two descriptor records lack an exact pair, and this does not prove live PIDFlags→A8 gating |

The reported coordinate correspondence is `ActiveOBD.bytenr + 7 = RomRaider.b` and `ActiveOBD.bitnr - 1 = RomRaider.cb`. Two descriptor records lack an exact selector pair. On the two evaluated capability snapshots (`6202154007` and `52421A4007`), 162 comparable descriptors have the same mapped state: 44 true and 118 false. This is a static/RomRaider coordinate comparison, **not** proof that ActiveOBD's private `PIDFlags` or C59 arrays are populated from those same raw AA bytes or consumed as the A8 address-list filter.

The separate stock-RomRaider availability reconstruction reports 44 ActiveOBD descriptor records with an available address candidate on each of those two snapshots, and 120 not exposed by that RomRaider resolver. This is an application-side RomRaider availability result, not a live ECU support count and not an ActiveOBD applicability result. ROM `5242164007` has only a seven-byte init vector in the available K-Line log, not the 96-byte AA snapshot used by that comparison; do not project the `6202154007` / `52421A4007` bit counts onto it.

### 3.2 Static/runtime boundary

The recovered ActiveOBD A8/E8 path confirms that an already-selected request-context address list is passed into the Bz request, serialized in list order, and used by the E8 parser to determine response byte count. The parser extracts one byte per selected list element and folds bytes big-endian. `rsize` participates in upstream range/cache eligibility; it does not determine E8 response width.

The producer of the selected request-context list is not joined to the 164-row descriptor map, C59 PIDFlags/extension arrays, or the B70 catalog availability list. Therefore a static descriptor row plus a nearby A8 address is not, by itself, proof that that descriptor instance caused the request. The ActiveOBD post-fold runtime consumer of `bytenr`, `bitnr`, and `formula` also remains unproven.

## 4. ROM-scoped evidence matrix

### 4.1 ROM `6202154007` — user's 2008 Subaru Legacy 2.5i AT

**Identity/provenance:** SSM `A21002`; the recovered ActiveOBD runtime capability snapshot records ECU ROM `6202154007`, TCU ID `AEE3006000`, and TCU system ID `A21021`. The SubiDash log dated 2026-12-25 identifies this ROM as JDM Legacy 2.5i 2008 AT. Keep the ECU and TCU identities separate; do not infer a TCU endpoint from an unassigned ActiveOBD `7E1` header.

| Evidence family | Catalog/address level | Real response level | Decoded-value level | Classification / boundary |
|---|---|---|---|---|
| ActiveOBD HCI/SPP/RFCOMM capture | 14 exact `(header, ecuReg)` joins: 13 under `7E0`, one under `7E1` | 2,990 A8 requests and 2,990 terminal responses in the captured session; the 14 matching keys have positive E8 samples | Raw-byte arithmetic is consistent with several descriptor/RomRaider formulas; dashboard XML correlations exist | `CATALOG_MATCH` + `REAL_RESPONSE`. HCI records ELM terminal text, not raw CAN/ISO-TP frames. `7E1/00001C` is a direct descriptor match but its module role remains UNKNOWN. ActiveOBD formula execution remains UNKNOWN. |
| HCI direct matches with single-byte candidates | Exact matches include `08`, `0A`, `11`, `12`, `14`, `29`, `3A`, `D0`, `F9`, `10A`, `113`, `11E`, `199`, and `7E1/1C` | Raw values/counts are recorded in `activeobd-ssm2-crosswalk.md` and `a8-capture-to-sensor-mapping-2026-12-21.md` | Candidate arithmetic: coolant `raw-40`; IAM `0x10/16=1`; oil `raw-40`; FLKC `(raw-128)/4`, etc. | `DECODE_CORROBORATED` only where separate app/dashboard or decoder evidence exists; calculations from static formula strings alone remain `INFERRED`, not confirmed ActiveOBD runtime values. |
| MAF `7E0/000014` | ActiveOBD descriptor `000014`; RomRaider P12 starts at `000013`, length 2 | One real E8 data byte `F8` at `000014`; `000013` is a separate sample, not a proven paired read | No complete two-byte MAF value | `CATALOG_MATCH` + `REAL_RESPONSE` for the byte only. Multi-byte value and descriptor-instance grouping UNKNOWN. |
| `7E1/00001C` | Exact ActiveOBD `ecuReg=00001C`; RomRaider P17 candidate | One positive raw byte `AE` | Arithmetic `AE*2/25 = 13.92 V`; SubiDash numeric decoder comparison exists | Raw response confirmed. Header role/ECU-vs-TCU routing UNKNOWN; do not assign endpoint from descriptor title or numeric overlap. |
| Separate SubiDash CAN 29-address batch | 21 exact observed-address overlaps with ActiveOBD SSM2 `ecuReg` values; the ROM-scoped static candidate evaluation separately reports 26 candidate rows covering 25 descriptor records (including alternative/component-range candidates) | One real A8 00 batch with 29 addresses and length-matched 29-byte E8 response | No proof every position is a supported sensor; log explicitly says `22`, `30`, `3C` unsupported/ignored | `CATALOG_MATCH` + `REAL_RESPONSE` at batch level. Keep exact address equality distinct from static candidate/range coverage. Three negative capability results coexist with successful batch E8; no per-position support inference from batch success. |
| SubiDash 2026-12-25 K-Line CSV/log session | CSV columns include RPM, coolant, MAF, IAM, FLKC, injector PW, ATF and other values | The separate SubiDash log identifies ROM and K-Line session; CSV itself contains no raw A8/E8 frames | Values are application outputs only | Raw protocol evidence must come from the separate diagnostic log, not the CSV. CSV rows cannot map a column to an SSM2 `ecuReg` or endpoint. |

**Rows that can be filled now:** 14 exact ActiveOBD descriptor/address joins from the real HCI transcript (13 `7E0`, one `7E1`) at `CATALOG_MATCH` + `REAL_RESPONSE`; additional batch-level response evidence for the 29-address SubiDash CAN vector, with 21 exact observed-address overlaps. Keep those 21 exact joins separate from the broader static candidate/range count. The 14 HCI joins are not a universal ECU/TCU map. `D0`/`F9` RomRaider definition collisions remain unresolved; `14` is a component-byte overlap with P12; `7E1/1C` remains endpoint-unassigned.

**Decoded-value boundary:** the captured dashboard XML replays HCI samples and shows coolant, engine oil, ATF (`CVT Oil` UI label) and AWD values consistent with candidate arithmetic. Its per-address sample cursors are not timestamped, so the XML is not a simultaneous byte-for-byte check. `CapturedSsmDecoderComparisonTest` tests SubiDash decoders against recorded single-byte vectors; it is application-test evidence over live-capture inputs, not proof of ActiveOBD's formula runtime.

### 4.2 ROM `52421A4007` — separate Outback MT capture

**Identity/provenance:** Dec 12 OpenPort 2.0 K-Line log records SSM `A21002`, ROM `52421A4007`. This is a separate manual-transmission Outback capture, not the user's `6202154007` Legacy AT. The user-imported XML/BIN names an adaptation from `52521A4007`; those original files are unavailable for independent content audit. The bundled RomRaider asset has no exact-ROM extended `ecuparams` rows for `52421A4007`.

| Evidence family | Catalog/address level | Real response level | Decoded-value level | Classification / boundary |
|---|---|---|---|---|
| P90 / IAM `0000F9` | ActiveOBD record 68 has `ecuReg=0000F9`, formula `/16`; RomRaider P90 is an address/formula candidate | Real K-Line A8 read answered with raw byte `10` | The same log reports IAM `1.00`; `0x10/16=1.0`. The separate ROM CSV contains IAM `1.0` | Strong `CATALOG_MATCH` + `REAL_RESPONSE` + `DECODE_CORROBORATED` for this ROM/session. Still does not prove ActiveOBD's descriptor generated the request or that its formula field is its runtime decoder. |
| E44–E47 groups | No exact `ecuReg` entries in the 164-row standard SSM2 export | Four real K-Line requests each return four data bytes | Application Learning consumes these groups, but imported XML/BIN scaling cannot be independently re-audited | `REAL_RESPONSE` for those address groups only; separate Learning/custom-definition family, not 164-row SSM2 rows. |
| Learning axis blocks `0C6818`, `0CB5A4`, `0CB588` | No exact 164-row ActiveOBD SSM2 descriptors | Three real K-Line A8 reads each return 32 bytes | App reports AF/RPM/load axis ranges; numeric sequences can be read from payload, but labels/scaling depend on unavailable user definitions | Raw response confirmed; semantic labels/calibration are qualified/inferred from the app's loaded definitions. Keep outside standard SSM2 matrix. |
| FLKC sparse ranges `FF2C10..FF2E0B` | No exact 164-row SSM2 descriptors | Four real 64-address K-Line reads each return 64 zero bytes | App reports 8×8 FLKC table, minimum 0.00 | Response and app interpretation observed; exact table base source (E173 vs E31+`0x14`) UNKNOWN. Separate Learning/RAM family. |
| Dec 5 ELM/CAN transcript | Source log records `AA` identity and 28 single-address A8 commands | Original source capture is real; the 40-row fixture reproduces first response per command | `ElmCapturedTranscriptTest` verifies parser/transport output from a canned adapter | Fixture is `REPLAY_ONLY`, not a new live session. The fixture stores ELM text responses, not reconstructed raw CAN arbitration frames. |
| Dec 6 ROM CSV | CSV header identifies `52421A4007`, MT; 2,925 data rows with IAM/FBKC/FLKC and common engine telemetry | No raw A8/E8 transactions in CSV | App output channels observed; no source address can be assigned from the CSV | `APP_OUTPUT_ONLY`; does not add raw endpoint/address evidence. |

**Rows that can be filled now:** the single ActiveOBD SSM2 row at `0000F9` has a target-ROM real response and an app-reported decoded IAM value `1.00`. The E44–E47 and Learning/FLKC ranges have real response evidence, but they are not rows in the 164-entry ActiveOBD standard SSM2 export. The 43 imported XML definitions must not be blanket-validated from the subset read.

### 4.3 ROM `5242164007` — separate SubiDash K-Line capture

**Identity/provenance:** SubiDash Light `0.60`, USB KKL adapter, K-Line; init records SSM `A21002`, ROM `5242164007`, capability bytes `F3 FA C9 8C 02 06 02`; runtime reports 141 RomRaider parameters. The log header says AT but does not establish an exact vehicle model. Do not merge this ROM with `52421A4007` or the user's `6202154007` vehicle.

| Evidence family | Catalog/address level | Real response level | Decoded-value level | Classification / boundary |
|---|---|---|---|---|
| ECU routine A8 00 batch | 24 addresses shared with the `6202154007` 29-address CAN vector; 24 wire addresses cover 22 standard RomRaider definitions after accounting for P8/P12 continuation bytes | 23-address batch repeated 8 times: 23-byte E8 each time; 24-address batch (adds `010D`) repeated 9 times: 24-byte E8 each time. ECU accounting 39/39 responses | No paired, timestamp-aligned decoded snapshot for these batch payloads is established by this evidence | `CATALOG_MATCH` + `REAL_RESPONSE` for ROM `5242164007`, ECU K-Line batch. Cross-ROM/cross-transport corroboration with `6202154007`, not proof of identical calibration or universal support. |
| Engine Speed P8 (`00000E–00000F`) | Both bytes appear as separate selected addresses; RomRaider P8 defines a two-byte range; ActiveOBD descriptor anchored at `00000F` has `rsize=2` | E8 batch has one byte per selected address; no direct descriptor-instance grouping edge is recovered | Any two-byte arithmetic is only raw arithmetic under inferred pairing | Pairing is `INFERRED` from RomRaider range plus ActiveOBD `rsize`/anchor; selected-address list does not prove grouping. No decoded Engine Speed or ActiveOBD runtime formula validation. |
| MAF P12 (`000013–000014`) | Both bytes appear separately; RomRaider P12 defines a two-byte range; ActiveOBD descriptor anchored at `000014` has `rsize=2` | E8 batch has one byte per selected address | Any two-byte arithmetic is only raw arithmetic under inferred pairing | Pairing is `INFERRED`; no descriptor→selected-list grouping edge or decoded MAF value established. |
| Injector `000020` | ActiveOBD descriptor and RomRaider P21 address candidate | Raw E8 byte observed in batch capture(s) | Reported arithmetic only: `0xB8×256/1000=47.104`; `0x38×256/1000=14.336` | Raw arithmetic only; no unit-bearing decoded value, sensor interpretation, or runtime validation asserted. |
| Capability-clear addresses `000022`, `000030`, `00003C` | Exact standard RomRaider candidates; captured init vector and app log mark unsupported/ignored | All three addresses occur in length-matched E8 batches | No sensor value/support claim | `REAL_RESPONSE` at transport/batch byte level coexists with explicit negative per-address capability evidence. Do not mark these supported. |
| TCU routine batch | 12 requested addresses; 8 exact global TCU standard candidates | 106/109 length-matched E8 responses; 3 identical 12-address TCU batches timed out | No TCU init/capability vector; no per-value semantic decode established | TCU endpoint is identified by the SubiDash K-Line request target (`80 18 F0`); response success is batch-scoped. Four unmatched addresses remain unnamed; no capability-bit conclusion. |
| A8 01 extended stream | 44 exact-ROM RomRaider extended rows exist; 10 rows across 8 distinct ranges occur in the 54-address transmit payload | 124 transmit attempts; no RX stream frame or A8 01 response | Separate CSV has IAM/FLKC/AT outputs but cannot assign them to these ranges | `REQUEST_ONLY`; do not upgrade from CSV values. All 8 ranges remain response-unknown. |
| Other bulk A8 00 reads | Several additional ECU/TCU addresses and ranges have no exact current standard definition | Correctly sized E8 payloads observed for these batches | Purpose and semantic interpretation UNKNOWN | Transport response only; do not label as Learning or standard telemetry without additional evidence. |
| Dec 7 ROM CSV | CSV header identifies `5242164007`, AT; 807 data rows, includes IAM/FLKC/injector PW/AT-facing columns | CSV contains no raw A8/E8 records | App output values observed, but cannot map them to `F9`, A8 01 ranges, or any exact raw address | `APP_OUTPUT_ONLY`; not evidence that any of the 44 extended definitions returned data. |

**Rows that can be filled now:** 24 observed ECU batch addresses have real E8 response evidence; 22 standard RomRaider definitions cover those addresses when the two continuation bytes are treated as components of P8/P12 ranges. The ordinary batch shares 24/29 addresses with the separate `6202154007` CAN capture. The two multi-byte pairings remain `INFERRED`, not directly proven by ActiveOBD's selected-address-list mapping. Eight ROM-specific extended ranges have only `REQUEST_ONLY` evidence. The `22/30/3C` negative capability result must be retained despite positive batch E8 payloads.

## 5. Replay-only and derived artifacts — explicit quarantine

| Artifact | Original provenance | Permitted use | Not permitted to claim |
|---|---|---|---|
| `CapturedSsmProfile6202154007.java` | Arrays transcribed from the real 2026-12-21 HCI/SPP capture | Offline sample statistics, raw-byte crosswalk, deterministic replay input | A new live capture; raw CAN frames; ActiveOBD formula runtime |
| `samsung-activeobd-dashboard-v0153.xml` | Dashboard state produced by replaying captured HCI samples | Correlation of replayed UI values with candidate raw-byte arithmetic | Simultaneous live vehicle readings or timestamp-aligned per-address validation |
| `app/src/test/resources/elm/52421A4007-can-2026-12-05.tsv` | First response for each of 40 commands copied from a real Dec 5 ELM log | Regression testing of SubiDash ELM/SSM parsing | A new physical ECU session, raw CAN arbitration frames, or calibration semantics |
| `telemetry-cross-vehicle-comparison-2026-12-26.md` and the three CSVs in `D:/Progects/LOGS` | Exported SubiDash sampled/derived telemetry | Confirm that the application emitted named output columns and timestamped rows in those sessions | Raw endpoint/address, A8/E8 request count, capability bit, formula source, or proof that A8 01 supplied a value |

The three CSV sessions are: ROM-unidentified AT (`log-2026-12-07_09-29-33-b1d288af.txt`), ROM `5242164007` AT (`log-2026-12-07_09-29-38-b1d288af.txt`), and ROM `52421A4007` MT (`log-2026-12-06_12-28-51-3c8b93ab.txt`). The first shares a VIN with the `5242164007` AT session but has no ROM identity in its header; it is not an additional identified-ROM validation. None of these CSVs contains raw `A8`, `E8`, `CAN TX/RX`, or K-Line transaction records.

## 6. Cross-ROM matrix — what is fillable today

| ROM / source | Catalog/address match | Real response | Decoded value | Current confidence ceiling |
|---|---|---|---|---|
| `6202154007` — ActiveOBD HCI/SPP | 14 exact SSM2 joins (13 `7E0`, 1 `7E1`) | Yes, positive E8 terminal responses for the matching keys | Candidate arithmetic and replay/dashboard correlations; ActiveOBD formula execution unknown | `REAL_RESPONSE`; endpoint role for `7E1` unknown |
| `6202154007` — SubiDash CAN | 21 distinct batch addresses overlap SSM2; 25 descriptor addresses/candidate rows reported | Yes, one 29-address / 29-byte E8 batch | No blanket decoded-value claim; `22/30/3C` explicitly ignored | Batch response confirmed; per-address support requires separate capability evidence |
| `52421A4007` — SubiDash K-Line | `F9` exact SSM2 / P90 candidate; Learning addresses outside 164-row catalogue | Yes, `F9=10`, E44–E47, axes and FLKC blocks | IAM `1.00` explicitly reported; Learning values interpreted by loaded user definitions | Strong decoded corroboration for IAM only; imported XML/BIN remains unaudited |
| `5242164007` — SubiDash K-Line | 24 routine ECU addresses / 22 standard definitions; 8 TCU exact candidates; 8 extended ranges request-only | Yes, routine ECU/TCU A8 00 E8 responses; no A8 01 RX | No paired decode for batch bytes; CSV outputs are address-unmapped | Real response at batch level; Engine Speed/MAF byte grouping inferred; extended stream response unknown |
| Replay-only artifacts | Reuse known recorded address/value vectors | No new ECU response | Software parser/decoder behavior can be tested on recorded inputs | `REPLAY_ONLY`, never new live-vehicle evidence |

## 7. What can be marked now, and what remains blocked

### Fill now

- Populate the 164-row **static** crosswalk's RomRaider address candidate, exact-start vs component-byte overlap, formula-parity candidate, and selector-coordinate candidate columns from the existing export/crosswalk. Keep each as static metadata, not per-ROM support.
- For `6202154007`, mark the 14 HCI exact `(header,address)` matches as real response evidence, preserving `7E0` vs `7E1`; mark the separate 29-address SubiDash CAN batch at batch level and preserve the explicit negative set `22/30/3C`.
- For `52421A4007`, mark only `F9` as an exact ActiveOBD SSM2 row with a real raw response and app-reported IAM `1.00`; retain E44–E47/axis/FLKC reads as a separate ROM-specific Learning evidence family.
- For `5242164007`, mark the routine 23/24-address ECU K-Line batch and TCU batch responses; record exact standard RomRaider matches and unmatched addresses separately. Mark A8 01 extended ranges as request-only.
- Record CSV output columns and time coverage as `APP_OUTPUT_ONLY`, never as endpoint/address evidence.

### Keep inferred or unknown

- Whether all 164 ActiveOBD descriptors are applicable on any one ROM, or whether the C59 PIDFlags/extension arrays are the exact selector source used by the A8 request-list producer.
- The physical/module role of ActiveOBD capture header `7E1` and the endpoint assignment of `7E1/00001C`.
- ActiveOBD's actual runtime execution of descriptor `formula`, `bytenr`, and `bitnr` after its E8 raw-byte fold.
- Two-byte grouping of `00000E+00000F` as Engine Speed and `000013+000014` as MAF in the `5242164007` E8 list; current evidence supports only `INFERRED` pairing from RomRaider ranges plus ActiveOBD `rsize`/anchor metadata.
- Semantic meaning/scaling for the 524216 TCU unmatched addresses, bulk reads, and A8 01 ranges without RX responses.
- Any CSV-to-wire-address mapping unless a same-session diagnostic capture supplies the raw request/response and an explicit decoder linkage.

## 8. Source index

- `docs/activeobd-catalog-export-2026-12-26/README.md` — 164-row export provenance and family boundaries.
- `docs/activeobd-catalog-export-2026-12-26/manifest.json` — export hashes and counts.
- `docs/activeobd-ssm2-crosswalk.md` — 14 ActiveOBD HCI exact joins, RomRaider candidates, endpoint and decoder boundaries.
- `docs/activeobd-static-vs-live-evidence-2026-12-26.md` — static 164-row/RomRaider counts and multi-ROM capture synthesis.
- `docs/rom-5242164007-kline-a8-e8-crosswalk-2026-12-26.md` — ROM 524216 routine ECU/TCU E8 batches, ROM-specific extended definitions and A8 01 request-only boundary.
- `docs/rom-52421a4007-learning-kline-capture.md` — ROM 52421A raw P90, E44–E47, axis and FLKC K-Line evidence.
- `docs/rom-52421a4007-elm-can-capture.md` — Dec 5 ELM replay fixture provenance.
- `docs/diagnostic-evidence-matrix.md` — source hashes and evidence-class policy.
- `docs/telemetry-cross-vehicle-comparison-2026-12-26.md` — CSV-only telemetry coverage and limits.
- `docs/activeobd-catalog-export-2026-12-26/raw-e8-formula-validation-2026-12-27.md` — exact raw E8 payloads and formula arithmetic boundaries, including the inferred multi-byte grouping correction.
- `docs/activeobd-catalog-export-2026-12-26/e8-request-consumer-dataflow-2026-12-27.md` — selected-list-to-E8 byte-count behavior and unresolved producer join.
- `D:/Progects/REA/rea-work/ReverseAOBD/evidence/a8-capture-to-sensor-mapping-2026-12-21.md` — source-level HCI capture mapping.
- `D:/Progects/REA/rea-work/ReverseAOBD/diagnostics/samsung/activeobd-rfcomm-transcript-2026-12-21.csv` — timestamped ELM ASCII over RFCOMM; not raw CAN.
- `D:/Progects/LOGS/log-2026-12-07_09-29-38-b1d288af.txt` — ROM 524216 CSV telemetry export.
- `D:/Progects/LOGS/log-2026-12-06_12-28-51-3c8b93ab.txt` — ROM 52421A CSV telemetry export.
- `D:/Progects/LOGS/log-2026-12-25_13-38-38-7a47e306.txt` and `log-2026-12-25_13-39-08-7a47e306.txt` — ROM 620215 SubiDash CSV/diagnostic session files.

## 9. Final disposition

The evidence matrix is substantially fillable now at **catalog/address** and **real response** levels for selected rows and batches on all three identified ROMs. The strongest decoded-value result is IAM `0xF9` on `52421A4007`; several `6202154007` single-byte values have corroborating decoder/dashboard evidence, with the stated replay/time-alignment limits. The `5242164007` routine E8 batches establish real responses and cross-ROM address reuse, but not complete semantic decoding or multi-byte grouping.

The remaining 164-row population must stay a candidate catalogue, not a universal support matrix. No production polling change follows from this report.
