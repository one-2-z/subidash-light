# SSM2 live-evidence audit — row-level correction and capture plan

Date: 2026-12-27
Scope: read-only audit of the supplied SubiDash log archive, `D:\Progects\LOGS`, existing ActiveOBD captures, and the 164-row ActiveOBD 3.8.6 SSM2 export. This supplement corrects under-counts in the first-pass ROM crosswalk and records the row-level matrix generated from the 164-row export. No production code, polling configuration, APK, decoder, or source capture was changed.

## 1. Executive result

The current evidence supports **28 distinct SSM2 `ecuReg` rows with at least one positive E8 response in a verified, ROM-attributed capture**. Of these:

- **25 common rows** have positive A8/E8 evidence in verified SubiDash K-Line captures for each of ROM `52421A4007`, `5242164007`, and `6202154007`.
- **3 additional rows** (`0000D0`, `00010A`, `00011E`) have positive ActiveOBD HCI/RFCOMM evidence on ROM `6202154007`.
- **1 further row**, `000019`, appears in positive A8/E8 traffic only in the `unverified` 524216 archive captures. It is not promoted to confirmed evidence.
- **1 separate TCU-side candidate**, `00004A` / SSM2 record 67 `Gear Position`, appears in TCU-destination A8/E8 batches on `6202154007` and `5242164007`. It is kept outside the ECU-side count pending semantic confirmation.
- The remaining rows divide into **134/164 with no positive exact address match in verified captures**, **one unverified-only row**, and **one separate TCU-side candidate**. None of these absences is proof that a parameter is unsupported; many simply were not requested in the captured sessions.

The machine-readable 164-row result is `ssm2-live-evidence-row-matrix-2026-12-27.csv` in this directory. It separates ROM, transport, verified/unverified provenance, ECU versus TCU, and the paired Dec 25 CSV session.

## 2. Inventory and scan coverage

The supplied archive contains 93 gzip files. Decompressing and hashing the payloads yielded 91 unique payloads (two duplicate groups). The archive includes 48 CSV-like telemetry files: 47 time-series exports and one pull-summary export, totalling 129,018 non-empty data rows. The time-series exports include 64-, 53-, and 32-column schema generations. Eleven partial 64-column telemetry exports are explicitly in `unverified`; the archive also contains unverified raw diagnostic files, which are not promoted as verified captures.

The time-series CSVs contain application labels and timestamps, but no raw A8 address, E8 byte index, transport header, or explicit ECU/TCU module identifier. CSV values alone therefore contribute **zero exact `ecuReg` joins**.

The archive plus `D:\Progects\LOGS` were scanned for K-Line `A8 00` request/response pairs. The scan covered 103 source files (93 archive gzip files plus the current `.txt` logs), with no parser errors. Only requests whose echoed A8 payload and E8 payload had matching lengths were admitted to the positive-address set. CAN ISO-TP captures were separately inspected for the principal 52421A and 620215 sessions; their address vectors and positive E8 responses are described below. The scan does not treat `A8 01` TX-only attempts as positive responses.

## 3. Corrected ROM-scoped evidence

### ROM `52421A4007` — separate MT Outback

- Verified SubiDash K-Line logs contain positive E8 responses for **25 exact SSM2 `ecuReg` addresses**.
- Verified SubiDash CAN/K-Line logs on this ROM independently reproduce the same 25-address positive set. The Dec 12 captures include raw AA identity data for SSM `A21002` and ROM `52421A4007`.
- The Dec 5 ELM327/CAN source log contains 28 single-address A8/E8 transactions. Exact joins against the 164-row SSM2 export are **21/28**. Two other requests (`00000E`, `000013`) are component-byte overlaps with the Engine Speed (`00000F`) and MAF (`000014`) definitions; five have no exact SSM2 `ecuReg` match (`000015`, `0000DA`, `0000DB`, `0000DC`, `000061`). The TSV fixture is a replay of this source, not a second capture.
- The Dec 12 K-Line Learning capture separately confirms `0000F9` with raw E8 byte `0x10` and application IAM `1.00`, in addition to the Learning memory reads. This is same-session evidence for that capture only.

### ROM `5242164007` — separate AT capture family

- Verified SubiDash K-Line logs contain positive E8 responses for the same **25 common exact SSM2 rows**. This includes the ordinary 23/24-address ECU routine and additional verified A8 `00` reads in the archived sessions.
- The 524216 K-Line capture has 39/39 length-matched ECU A8 `00` responses and 106/109 length-matched TCU A8 `00` responses in the primary Dec 12 log. The TCU batch includes `00004A`; see the separate TCU note below.
- `000019` and `0000D0` appear in positive A8/E8 traffic in files under `unverified`. Do not promote those as verified 524216 applicability. `0000D0` is independently confirmed by ActiveOBD HCI on `6202154007`, but not by a verified SubiDash capture on `5242164007`.
- A8 `01` has 124 TX attempts and no corresponding RX stream response in the inspected primary K-Line capture. These are request-only observations.
- The recovered initialization evidence for this ROM does not include the complete 96-byte AA capability vector available in the other ROM captures; do not infer the full capability bitmap from the shorter initialization data.

### ROM `6202154007` — user's 2008 Legacy 2.5i AT

- Verified SubiDash K-Line logs contain positive E8 responses for the same **25 common exact SSM2 rows**. The Dec 25 OpenPort log explicitly identifies the vehicle as JDM Legacy 2.5i 2008 AT and includes raw ROM/SSM initialization.
- The Dec 13 SubiDash CAN log contains a 29-address ECU A8 `00` request vector and a length-matched E8 response. Exact comparison against the 164-row catalog gives **25 exact `ecuReg` matches**, not 21. Two other addresses (`00000E`, `000013`) are component-byte overlaps; two (`000015`, `000065`) have no exact catalog match. This particular CAN file carries ROM `6202154007` in app metadata, not in a raw AA response, and its exact vehicle identity is unknown; treat its ROM attribution as qualified. Its archived copy is under `unverified`.
- The real ActiveOBD HCI/RFCOMM capture has 2,990 A8 TX/RX transactions and 14 exact SSM2 joins: 13 under header `7E0` and one under `7E1`. The `7E1` module role remains unknown. Relative to the 25 common SubiDash rows, HCI adds three unique exact SSM2 rows: `0000D0`, `00010A`, and `00011E`.
- The Dec 25 SubiDash K-Line log contains 23/24-address ECU A8 `00` batches with positive E8 responses and a 12-address secondary-endpoint batch. It also contains 38 A8 `01` TX attempts with no RX stream response. The paired Dec 25 CSV is the same session family, but it has no per-row A8 request ID or response-byte lineage.

### Follow-up: 11-log CAN ISO-TP reassembly

`can-isotp-a8-00-reassembly-11-logs-2026-12-27.md` is a separate, read-only reassembly of four `52421A4007` and seven `6202154007` CAN-bearing logs. After exact-signature de-duplication it reports 24 unique positive E8 exchanges for `52421A4007` and 47 for `6202154007`; these are transaction counts, not additional distinct descriptor rows. The 620215 verified logs include raw CAN AA responses carrying ROM `6202154007`, so the matrix now separates these 25 verified raw-AA joins in `ROM_620215_CAN_verified_raw_AA` from the older `ROM_620215_CAN_app_ROM_only` column, which remains limited to qualified/unverified app-header evidence. The 52421A CAN set has 25 exact address joins, but its CAN frames do not themselves contain a raw AA identity response; the same Dec 12 file family has a separate K-Line init identifying that ROM.

The secondary `7E1 → 7E9` 12-address vector on `6202154007` joins `00004A` only. Its CAN module role remains UNKNOWN; do not promote it to a confirmed TCU endpoint. Exact address membership in a length-matched batch remains transport evidence, not proof that every address is individually supported.

## 4. Correction to the first-pass 27-row crosswalk

The first-pass reports counted the 21-address routine batch correctly, but under-counted the broader verified address set and omitted `000028` (`Learned Ignition Timing`, SSM2 record 77).

The verified K-Line scan finds 25 exact rows on each of the three ROM families. The 25 common addresses are:

`000008`, `000009`, `00000A`, `00000D`, `00000F`, `000010`, `000011`, `000012`, `000014`, `00001C`, `000020`, `000022`, `000023`, `000024`, `000028`, `000029`, `000030`, `00003A`, `00003C`, `000046`, `0000F9`, `0000FA`, `00010D`, `000113`, `000199`.

The full verified union is those 25 plus `0000D0`, `00010A`, and `00011E` from the ActiveOBD HCI capture: **28 distinct rows**, not 27. The previous statement that only 21 of the 620215 CAN 29-address vector matched SSM2 `ecuReg` values should be read as the 21-address routine subset, not the full 29-address vector. A direct re-join of the full vector against the 164-row export yields 25 exact matches.

The corrected 164-row table is `ssm2-live-evidence-row-matrix-2026-12-27.csv`. Its row-status counts are:

| Status | Rows | Interpretation |
|---|---:|---|
| Exact positive E8 in verified capture | 28 | At least one exact `ecuReg` A8 request with positive, length-consistent E8 response |
| Unverified-only | 1 | `000019`; positive traffic only in unverified 524216 files |
| TCU-side candidate, separate from ECU count | 1 | `00004A` / record 67 |
| No positive exact match in verified captures | 134 | Not observed; not proof of unsupported |

The 25 common rows are transport/address confirmations only. They do not certify the ActiveOBD capability predicate, formula execution, or universal ROM applicability. In particular, `000022`, `000030`, and `00003C` can appear as bytes in a length-matched E8 batch while SubiDash explicitly logs them as unsupported/ignored on `6202154007` and `5242164007`.

## 5. Dec 25 paired K-Line + CSV: useful decode corroboration, not a row-level trace

The files `D:\Progects\LOGS\log-2026-12-25_13-39-08-7a47e306.txt` and `D:\Progects\LOGS\log-2026-12-25_13-38-38-7a47e306.txt` share the session suffix and are closely timed. The raw K-Line log contains two early ECU A8 `00` batches and E8 responses; the CSV begins with samples shortly after those exchanges.

Several near-time values agree with the raw E8 bytes and the corresponding RomRaider/SubiDash arithmetic:

| SSM2 address | Raw response evidence | Paired CSV observation | Strength / caveat |
|---|---|---|---|
| `000008` Coolant | `0x83`; `0x83 - 40 = 91` | `coolant_c = 91` | Strong near-time value match |
| `000012` Intake air temperature | `0x30`; `0x30 - 40 = 8` | `intake_c = 8` | Strong near-time value match |
| `000014` MAF | Adjacent batch bytes `00 F5`; `0x00F5 / 100 = 2.45` | `maf_gs = 2.45` | Strong output match; two-byte grouping is supported by the SubiDash batch/RomRaider range, not proof of ActiveOBD runtime grouping |
| `000020` Injector pulse | `0x0C`; `0x0C × 256 / 1000 = 3.072 ms` | `inj_pw_ms = 3.07` | Strong rounded-value match |
| `000009` A/F correction #1 | `0x80`; centered value = `0` | `af_corr_pct = 0.00` | Strong value match |
| `00000A` A/F learning #1 | `0x94`; `(148 - 128) / 128 × 100 = 15.625%` | `af_learn_pct = 15.63` | Strong rounded-value match |
| `00001C` ECU battery voltage | Second batch byte `0xB2`; `0xB2 × 2 / 25 = 14.24 V` | Nearby row `battery_v = 14.24` | Near-time match; battery value changes between snapshots |
| `000010` Vehicle speed | `0x00` | `speed_kmh = 0` | Near-time match |
| `000029` Accelerator pedal travel | `0x00` | `pedal_pct = 0.00` | Near-time match |
| `00003A` Alternator duty | `0x00` | `alt_duty_pct = 0.00` | Near-time match |

These are same-session, near-time corroborations. The first raw E8 responses precede the first CSV sample by roughly 0.3–0.5 seconds; the CSV does not identify the request ID or response byte index. Do not label these as exact per-row source lineage or as proof that ActiveOBD executed the same formula. The paired session is nevertheless strong evidence that SubiDash's live K-Line path and application output agree for these common channels.

The Dec 25 ECU log's A8 `01` stream requests include `0000F9`, `000199`, and `000113`, but no RX stream response is recorded in that session. Therefore the paired Dec 25 CSV's `iam`, `flkc_deg`, and `oil_c` values must not be attributed to those A8 `01` requests. Other verified sessions do contain positive A8 `00` responses for these addresses.

## 6. Separate TCU observation: `00004A` / Gear Position

ActiveOBD SSM2 record 67 is `Gear Position`, `ecuReg=00004A`, formula `+1`.

- On `6202154007`, the SubiDash K-Line request uses the TCU destination header `80 18 F0`. The positive E8 response contains `0x00` at the second address position (`00004A`). The paired CSV reports `gear=1` in the nearest sample, about 0.4 seconds from the response. `0x00 + 1 = 1` is a plausible decode corroboration, but the CSV sample is not an exact request-linked row and the descriptor-to-TCU semantic assignment remains INFERRED.
- On `5242164007`, the TCU batch also contains `00004A` and returns a length-matched E8 response with raw `0x00` at that position. There is no same-session CSV row-to-request link.

Keep this as a TCU-side candidate, not as proof that the 164-row ECU catalog is generally a TCU catalog. ECU and TCU address spaces and headers remain separate.

## 7. What new captures are actually needed

### No new capture required for these already observed rows

- The 25 common exact SSM2 rows listed above already have positive E8 evidence on all three ROM families `52421A4007`, `5242164007`, and `6202154007`.
- `0000D0`, `00010A`, and `00011E` already have positive ActiveOBD HCI evidence on `6202154007`.
- `00004A` has a separate TCU-side response observation on `6202154007` and `5242164007`; only semantic/module attribution remains to be validated.

### New capture needed if these questions are in scope

1. **ROMs `3C42164006` and `7E321C4007`:** capture raw AA identity plus timestamped A8 `00` requests and E8 responses. Existing CSV exports cannot fill their ROM-specific address matrix.
2. **ROM `5242164007`:** if `000019` or `0000D0` matter, obtain a verified, non-`unverified` raw capture. Also capture the complete AA capability vector if per-ROM capability-bit comparison is required; current recovered initialization is shorter than the full vector.
3. **A8 `01` streaming:** for `5242164007` and `6202154007`, obtain an actual RX stream response if Learning/stream values are to be established from A8 `01`. Existing inspected logs show TX attempts without RX.
4. **Exact CSV lineage:** if formula/output provenance is required beyond near-time agreement, add synchronized diagnostics that record each sample timestamp, request ID, transport header, A8 address list, raw E8 payload, and decoded output in one session. This is a logging improvement, not a reason to expand polling.
5. **CAN endpoint identity:** if the `7E1`/`7E9` observations are to be called ECU or TCU, capture explicit module identity. Do not infer module role from the arbitration ID alone.

Do not issue a blanket request for all 164 descriptors. The 134 rows not observed in verified captures should be triaged by ROM-specific definitions, existing RomRaider applicability, and whether the parameter is actually needed. An absent address in these logs is not an unsupported flag.

## 8. Artifact and change boundary

- Added `ssm2-live-evidence-row-matrix-2026-12-27.csv` (164 rows; generated from the 164-row SSM2 CSV and the evidence sets above).
- Added this audit supplement.
- The later 11-log CAN supplement is `can-isotp-a8-00-reassembly-11-logs-2026-12-27.md`; its 25 exact 620215 address joins with raw AA identity are represented in a dedicated matrix column, separate from the app-ROM-only archive column.
- Supporting worker reports: `capability-to-ssm2-applicability-crosswalk-2026-12-27.md`, `raw-protocol-evidence-a8-e8-inventory-2026-12-27.md`, and `activeobd-164-rom-scoped-evidence-matrix-2026-12-27.md`.
- No existing reports were edited by this supplement. No production source, test, APK, telemetry catalog, polling set, adapter settings, or vehicle/ECU state was changed.

