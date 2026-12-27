# ActiveOBD SSM2 formulas against captured E8 bytes (2026-12-27)

## Scope and result

This audit joins the recovered ActiveOBD 3.8.6 SSM2 descriptor metadata to captured positive E8 data only where the address, response endpoint/header, and ROM provenance are present. It distinguishes arithmetic that can be recomputed from raw bytes from proof that ActiveOBD actually executes a descriptor formula.

**Result:** real E8 payload bytes are available for two independent evidence sets:

- ROM `6202154007`: the real-car ActiveOBD SPP/RFCOMM capture, represented as exact ELM-level E8 sample arrays in `CapturedSsmProfile6202154007.java`. Fourteen positive `(ATSH header, ecuReg)` pairs directly match the 164-row SSM2 catalog: 13 under `7E0`, one under `7E1`. The `7E1` module role is unknown.
- ROM `5242164007`: a real SubiDash Light K-Line log contains 145 length-matched E8 replies to 148 A8 00 requests. The first ECU routine batch exposes 23 raw data bytes and the extended batch exposes 24. These are ECU endpoint (`80 10 F0`) observations. They provide an independent raw-byte sample of several ActiveOBD catalog addresses, but no timestamp-aligned decoded telemetry values.

A third, separate SubiDash K-Line capture on ROM `52421A4007` has a raw E8 response for address `0000F9` (`10`) and the app reports IAM `1.00`. This is useful cross-source arithmetic corroboration for the ActiveOBD `/16` descriptor, but it is not an ActiveOBD session and the log's P90/custom-definition provenance is separate.

## What the ActiveOBD binary proves

The ARM32 trace proves the SSM2 request path and positive E8 response parsing: it checks the E8 response prefix, extracts the selected-list byte count, and folds the raw bytes into a big-endian integer. The inspected path does not connect SSM2 `bytenr`, `bitnr`, or `formula` fields to a post-processing operation. Therefore:

- **CONFIRMED:** the static SSM2 catalog contains the listed `ecuReg`, `rsize`, `bytenr`, `bitnr`, formula strings, names, and units.
- **CONFIRMED:** raw E8 bytes exist for the pairs listed below, and arithmetic can be independently applied to those bytes.
- **UNKNOWN:** whether ActiveOBD evaluates these formula strings at runtime, how it selects the source byte(s) for each descriptor, and whether a particular descriptor instance caused a particular captured request.
- **INFERRED:** formula results below are candidate decoded values from the descriptor metadata. They are not proof of ActiveOBD's displayed output unless an independent output observation is explicitly identified.

The `rsize` field must not be treated as E8 response width. The parser count is driven by the selected address-list length. The one-byte `7E0/14` sample with SSM2 `rsize=2` illustrates this directly: the captured response supplies one byte `F8`, while a complete two-byte MAF value cannot be reconstructed from this sample.

## ROM 6202154007 — ActiveOBD real-car ELM capture

Source: `ReverseAOBD/experiments/capabilities-emulation/activeobd-trace/src/com/rea/obdsim/CapturedSsmProfile6202154007.java`, with source capture hashes recorded in that file. The profile preserves ELM-level positive E8 data bytes for each `(header,address)` key. The following are the 14 exact SSM2 address matches; ranges/counts are computed from the stored byte arrays.

| Header / address | Samples and raw byte(s) | SSM2 descriptor | Candidate arithmetic | Independent output check |
|---|---:|---|---|---|
| `7E0 / 000008` | 226 · `57..68` | Coolant Temperature, `-40` | `raw - 40` → 47..64 °C | Dashboard replay shows coolant 48 °C; consistent, but sample cursor is not timestamped |
| `7E0 / 00000A` | 359 · `92` | A/F Learning #1, `-128/128*100` | `(raw - 128)/128*100` → 14.0625% | Replay dashboard has shown 14.1%; consistent, not timestamp-aligned |
| `7E0 / 000011` | 191 · `9B..AB` | Ignition Timing, `-128/2` | `(raw - 128)/2` → 13.5..21.5° | No independently paired dashboard sample established |
| `7E0 / 000012` | 1 · `3B` | Intake Air Temperature, `-40` | 19 °C | No independently paired dashboard sample established |
| `7E0 / 000014` | 1 · `F8` | Mass Air Flow, `rsize=2`, `/100` | A one-byte operation would yield 2.48, but complete MAF decode is **not established** | Cannot validate a two-byte value: address `13` is a separate one-byte sample, not a proven paired response |
| `7E0 / 000029` | 1 · `00` | Accelerator Pedal Travel, `/255*100` | 0% | No independently paired dashboard sample established |
| `7E0 / 00003A` | 1 · `00` | Alternator Duty, `*1` | 0 | No independently paired dashboard sample established |
| `7E0 / 0000D0` | 372 · `40..44` | A/F Correction #3, `-64/128*10` | `(raw - 64)/128*10` → 0..0.3125% | No timestamp-aligned output check; keep the separate RomRaider P65/P89 collision unresolved |
| `7E0 / 0000F9` | 48 · `10` | IAM, `/16` | 1.0 | Dashboard replay snapshot does not timestamp this sample; separate ROM `52421A4007` K-Line capture independently returns `10` and reports IAM 1.00 |
| `7E0 / 00010A` | 1 · `00` | Memorized Cruise Speed, `*1` | 0 | No independently paired dashboard sample established |
| `7E0 / 000113` | 227 · `52..62` | Oil Temperature, `-40` | 42..58 °C | Dashboard replay shows Engine Oil 42 °C; consistent, but sample cursor is not timestamped |
| `7E0 / 00011E` | 275 · `01` | VVL Lift Mode, `*1` | 1 | No independently paired dashboard sample established |
| `7E0 / 000199` | 390 · `80` | FLKC, `-128/4` | 0° | No independently paired dashboard sample established |
| `7E1 / 00001C` | 1 · `AE` | Battery Voltage ECU-side, `*2/25` | 13.92 V | Numeric result is deterministic; endpoint role is unknown and no paired dashboard check is claimed |

The profile also contains four positive E8 keys without a direct SSM2 `ecuReg` match: `7E0/000013=01`, `7E1/000048=00`, `7E1/00004C=00`, and `7E1/00004F=20`. They are deliberately excluded from the formula table. Two additional `7E1` keys have strong dashboard correlations but no direct SSM2 join: `00004D=0A` corresponds numerically to AWD duty `0A/2=5%`, and `000056=5C..60` corresponds to ATF temperature `raw-50=42..46 °C`. These are correlations, not SSM2 formula validations or proof that `7E1` is the TCU.

The dashboard XML snapshot reports Coolant 48 °C, Engine Oil 42 °C, CVT/ATF 42 °C, and AWD 5%. Those values were produced by replaying the captured HCI samples. The XML does not timestamp per-address sample cursors, so the numerical matches are corroboration at the snapshot level, not byte-for-byte simultaneous checks. The `CVT` label denotes ATF temperature and does not establish that the vehicle has a CVT.

## ROM 5242164007 — SubiDash real K-Line ECU batch

Source: `D:/Progects/LOGS/log-2026-12-12_01-59-21-b78cd75f.txt`; ECU init at source line 261 identifies SSM `A21002`, ROM `5242164007`. The raw E8 replies are embedded in combined RX records at lines 265 and 268. Both are ECU endpoint `80 10 F0` responses. The first response carries 23 bytes for the 23-address request; the second carries 24 bytes after appending address `00010D`.

| Address | First batch byte (line 265) | Extended batch byte (line 268) | ActiveOBD descriptor / candidate result |
|---|---:|---:|---|
| `000008` | `2D` | `2D` | Coolant `-40` → 5 °C |
| `00000F` | `1D` | `D0` | **INFERRED two-byte grouping:** RomRaider P8 defines `00000E..00000F` as Engine Speed, length 2. The E8 selected-address list contains `00000E` and `00000F` as separate entries, each returning one byte. The descriptor row is anchored at `ecuReg=00000F`, `rsize=2`, `/4`; no inspected ActiveOBD descriptor→selected-list mapping proves that it combines the `00000E` and `00000F` response bytes. `15 1D` → 0x151D/4 = 1351.25 and `18 D0` → 0x18D0/4 = 1588 are **raw arithmetic under the inferred grouping only**, not validated Engine Speed decodes or formula/runtime validation. |
| `000010` | `00` | `00` | Vehicle Speed `*1` → 0 |
| `000011` | `A3` | `A3` | Ignition Timing `-128/2` → 17.5° |
| `000012` | `2B` | `2B` | Intake Air Temperature `-40` → 3 °C |
| `000014` | `1A` | `C6` | **INFERRED two-byte grouping:** RomRaider P12 defines `000013..000014` as Mass Airflow, length 2. The E8 selected-address list contains `000013` and `000014` as separate entries, each returning one byte. ActiveOBD's SSM2 MAF row is anchored at `ecuReg=000014`, `rsize=2`, `/100`; no inspected descriptor→selected-list mapping proves that it combines the `000013` and `000014` response bytes. `03 1A` → 0x031A/100 = 7.94 and `04 C6` → 0x04C6/100 = 12.22 are **raw arithmetic under the inferred grouping only**, not validated MAF decodes or formula/runtime validation. |
| `00001C` | `77` | `8D` | Battery `*2/25` → 9.52 V; 11.28 V |
| `000020` | `B8` | `38` | Raw arithmetic only: `0xB8 × 256 / 1000 = 47.104`; `0x38 × 256 / 1000 = 14.336`. The catalog formula string is recorded, but no unit-bearing decoded value, sensor interpretation, or runtime validation is established. |
| `000022` | `FF` | `FF` | Knock Correction descriptor exists, but this ROM's captured capability vector marks it unsupported; do not treat the returned byte as a valid sensor value |
| `000023` | `63` | `63` | Atmosphere Pressure `*1` → 99 |
| `000024` | `62` | `50` | Manifold Relative Pressure `-128` → −30; −48 |
| `000009` | `80` | `80` | A/F Correction #1 `-128/128*100` → 0% |
| `00000A` | `78` | `7A` | A/F Learning #1 `-128/128*100` → −6.25%; −4.6875% |
| `000046` | `80` | `80` | A/F Sensor #1 Lambda `/128` → 1.0; captured capability vector does not contain the required capability byte, so semantic support is not confirmed |
| `000030` | `FF` | `FF` | Primary Wastegate Duty exists in catalog; capability bit is clear for this ROM and the log reports it ignored |
| `000029` | `00` | `00` | Accelerator Pedal `/255*100` → 0% |
| `00000D` | `45` | `33` | Manifold Absolute Pressure `*1` → 69; 51 |
| `00003C` | `FF` | `FF` | VVT Advance descriptor exists; capability bit is clear for this ROM and the log reports it ignored |
| `00003A` | `00` | `00` | Alternator Duty `*1` → 0 |
| `0000FA` | `98` | `8F` | Throttle Motor Duty `-128/128*100` → 18.75%; 11.71875% |
| `00010D` | not requested | `3E` | Fuel Level Sensor Resistance `*4/2` → 124 ohms |

The byte mapping follows the wire order in the request documented in `rom-5242164007-kline-a8-e8-crosswalk-2026-12-26.md`. The 23-address response has an additional checksum after the 23 data bytes; the extended response likewise has a checksum after 24 bytes. Values above are direct arithmetic on the logged payload bytes, not decoded values reported by the application. No time-aligned telemetry sample is paired with these transactions, so formula output cannot be directly checked against a same-session dashboard value from the available evidence.

### Multi-byte grouping boundary

For Engine Speed and MAF, the E8 response order is directly established: each requested address contributes one byte, and both adjacent addresses occur in the same selected-address list. The two-byte parameter grouping is **INFERRED from the independent RomRaider definitions** (P8 `00000E..00000F`; P12 `000013..000014`) plus the ActiveOBD SSM2 rows' `rsize=2` and anchor addresses (`00000F`, `000014`). The recovered ActiveOBD request/parser evidence establishes that the E8 byte count follows the selected-list length; it does not establish a descriptor-instance mapping that groups these adjacent selected addresses into one two-byte value. Consequently, the pair arithmetic above is illustrative raw arithmetic under an inferred grouping. It is not direct descriptor-to-payload proof, decoded telemetry, or validation of ActiveOBD formula execution.

The capture itself contains an explicit counterexample to using E8 batch success as a support test: addresses `000022`, `000030`, and `00003C` occur in correctly sized E8 responses, while the log reports them unsupported/ignored and their capability bits are clear. Their bytes are transport observations only.

## ROM 52421A4007 — separate SubiDash K-Line cross-check

The real OpenPort K-Line capture documented in `rom-52421a4007-learning-kline-capture.md` identifies ROM `52421A4007`. Its raw response to the A8 read of `0000F9` is `E8 10`; the app uses that byte for P90 and reports IAM `1.00`. ActiveOBD SSM2 record 68 also has `ecuReg=0000F9`, formula `/16`, which gives `1.0` from raw `0x10`.

**CONFIRMED:** the raw E8 byte and the SubiDash P90/IAM output are both recorded for this ROM/session; ActiveOBD's static formula yields the same arithmetic result. **INFERRED:** the `/16` descriptor formula is numerically consistent with this separate implementation's P90 result. **UNKNOWN:** whether ActiveOBD uses the formula at runtime or whether the static descriptor row has any causal role in the SubiDash request. The imported XML/BIN definitions for this session are not available for full independent audit.

The same ROM's E44–E47 custom ranges (`FF2B64..FF2B7F`), three 32-byte Learning blocks (`0C6818`, `0CB5A4`, `0CB588`), and four 64-byte FLKC sparse ranges have raw E8 payloads documented in the Learning capture report. They do not exactly match rows in the recovered 164-row ActiveOBD SSM2 catalog, so they are not promoted into the formula-match set here.

## Evidence classification

### CONFIRMED

- ActiveOBD's recovered SSM2 catalog has 164 rows with static address/formula metadata.
- The real `6202154007` ActiveOBD HCI capture contains raw positive E8 sample bytes for the 14 exact SSM2 address matches listed above, with the recorded header preserved.
- The real `5242164007` SubiDash K-Line log contains correctly sized ECU E8 payloads for the two routine batches; their raw bytes map by request order to the listed addresses.
- The real `52421A4007` SubiDash K-Line capture contains the `0000F9 → E8 10` response and reports IAM `1.00`.
- The `5242164007` capture demonstrates that successful E8 batch transport does not imply semantic support for every returned address.

### INFERRED

- Arithmetic results in the tables are descriptor-formula interpretations of raw bytes. Their arithmetic is reproducible, but the source catalog's formula execution in ActiveOBD remains unproven.
- Engine Speed (`00000E+00000F`) and MAF (`000013+000014`) two-byte grouping is **INFERRED** from RomRaider range definitions and the ActiveOBD descriptor `rsize=2`; direct ActiveOBD descriptor→selected-address-list grouping is not established. Their pair calculations are raw arithmetic only.
- Dashboard replay values for coolant, A/F learning, oil temperature, ATF and AWD are numerically consistent with the corresponding captured bytes/formulas, but sample cursors are not timestamped and cannot prove simultaneous byte/value equality.
- The `52421A4007` P90 result independently supports `/16` arithmetic on raw `0x10`; it does not establish ActiveOBD runtime behavior.

### UNKNOWN

- The complete descriptor-instance → request-list → E8 byte → formula-evaluation chain in ActiveOBD.
- The meaning of the `bytenr` and `bitnr` metadata in the runtime decode stage.
- The module identity behind ActiveOBD header `7E1`.
- A complete two-byte MAF sample for `6202154007` in the ActiveOBD capture.
- Timestamp-aligned decoded telemetry values for the `5242164007` K-Line E8 batches.
- Whether unsupported/capability-clear addresses in a successful E8 batch contain meaningful sensor values.

## Sources

- `ReverseAOBD/evidence/a8-capture-to-sensor-mapping-2026-12-21.md`
- `ReverseAOBD/experiments/capabilities-emulation/activeobd-trace/src/com/rea/obdsim/CapturedSsmProfile6202154007.java`
- `ReverseAOBD/evidence/ssm2-runtime-parser-fold-arm32-2026-12-21.txt`
- `ReverseAOBD/evidence/activeobd-obd-info-item-catalog-2026-12-21.tsv`
- `D:/Progects/LOGS/log-2026-12-12_01-59-21-b78cd75f.txt`
- `docs/rom-5242164007-kline-a8-e8-crosswalk-2026-12-26.md`
- `docs/rom-52421a4007-learning-kline-capture.md`
- `docs/activeobd-ssm2-crosswalk.md`
