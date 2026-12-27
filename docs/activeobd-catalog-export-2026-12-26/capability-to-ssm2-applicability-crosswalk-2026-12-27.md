# Vehicle telemetry evidence → ActiveOBD SSM2 applicability crosswalk

Date: 2026-12-27
Scope: read-only inventory of existing SubiDash Light telemetry exports and project diagnostic captures; address-level comparison against the 164 records in `activeobd_ssm2_catalog_3_8_6.csv`. No production, polling, existing report, or capture file was changed.

## Result

The repository and supplied log archive contain **47 time-series telemetry CSV exports** (plus one 11-column pull-summary CSV) and multiple independent raw diagnostic captures. The CSVs provide useful cross-vehicle application-output evidence, but contain no SSM2 register addresses or raw A8/E8 transactions. A value such as `rpm`, `coolant_c`, `iam`, or `atf_c` therefore cannot by itself prove which of the 164 descriptors supplied it.

Raw captures do establish exact A8-address-to-`ecuReg` equality for **27 distinct SSM2 descriptors** across the separately identified ROM sessions below. This is transport/address evidence scoped to each capture. It does not by itself prove descriptor-instance selection by ActiveOBD, formula execution, or universal ROM applicability. The remaining **137/164 descriptors have no direct positive raw A8/E8 address match in the inspected real-car captures**. Some additional requests are present without a response, and some batches are successful only at batch-length level.

## Inventory of SubiDash telemetry exports

### Scope and counts

Primary user-provided archive:

`D:\Progects\SubiDash Light logs-20261215T144820Z-1-001\SubiDash Light logs\`

The archive contains 48 files with CSV-like telemetry content:

- 47 time-series CSV exports with `Time` and `epoch_ms` fields.
- 1 pull-summary CSV with 11 columns (`time`, `duration_s`, `max_pull_deg`, `rpm`, `load_g_rev`, `throttle_pct`, `speed_kmh`, `coolant_c`, `timing_deg`, `bump`, `shock_g`); it is not a row-by-row ECU telemetry stream.
- 11 files are explicitly under `unverified\`; all 11 are partial `5242164007` AT exports using the 64-column schema.
- 37 other exports are outside `unverified\`. Four of those have no usable ROM header; one additional file has `ROM ID: -`.
- 129,018 non-empty CSV data rows across the 48 files, including the pull-summary rows. This is an export-row count, not a count of ECU transactions.

Schema generations found:

| Columns | Files | Fields / notes |
|---:|---:|---|
| 64 | 11 | 53-column base plus 11 extra parameter fields; all 11 are in the unverified 5242164007 group |
| 53 | 30 | Main time-series schema, including ECU-like fields and AT/TCU-facing fields |
| 32 | 6 | Older/reduced schema; still includes `Time`, `epoch_ms`, and core engine fields |
| 11 | 1 | Pull-summary schema; not a time-series ECU CSV |

`Time` is the session-relative elapsed-time field in milliseconds. `epoch_ms` is the Unix epoch timestamp in milliseconds. Neither field is a transport timestamp for a specific A8 request.

### ROM and gearbox inventory

| ROM header | Files | Rows | Recorded gearbox | Provenance note |
|---|---:|---:|---|---|
| `52421A4007` | 10 | 7,558 | 9 MT; 1 unknown/empty | Separate MT vehicle/session family; keep separate from 5242164007 AT |
| `5242164007` | 18 | 25,482 | AT | Includes 11 unverified partial exports |
| `6202154007` | 12 | 55,943 | 11 AT; 1 unknown/empty | Includes the 2026-12-25 export whose metadata names `JDM Legacy 2.5i 2008 AT` |
| `3C42164006` | 2 | 14,720 | AT | No matching raw A8/E8 capture found in this audit |
| `7E321C4007` | 1 | 802 | AT | No matching raw A8/E8 capture found in this audit |
| `-` | 1 | 6,153 | AT | ROM not identified in the CSV header |
| no ROM header | 4 | 18,360 | Mixed/unknown | Three time-series exports and one pull-summary export |

The folder/device identifiers in paths are archive provenance labels, not vehicle identities. CSVs do not contain explicit ECU/TCU module IDs or raw bus headers. `gearbox: at` describes the vehicle/session header; it does not prove that every `atf_c`, `turbine_rpm`, or `lockup_pct` value came from a specific TCU address.

### CSV fields observed

The 53-column schema contains the following named fields:

`Time`, `rpm`, `speed_kmh`, `coolant_c`, `intake_c`, `battery_v`, `throttle_pct`, `pedal_pct`, `load_grev`, `avcs_deg`, `alt_duty_pct`, `maf_gs`, `inj_pw_ms`, `inj_duty_pct`, `af_corr_pct`, `af_learn_pct`, `afr`, `fuel_lh`, `timing_deg`, `knock_deg`, `iam`, `fbkc_deg`, `flkc_deg`, `atm_kpa`, `map_kpa`, `boost_kpa`, `target_boost_kpa`, `wgdc_pct`, `gps_speed_kmh`, `gps_alt_m`, `gps_lat`, `gps_lon`, `gear`, `atf_c`, `turbine_rpm`, `lockup_pct`, `converter_slip_pct`, `lockup_state`, `fwd_fuse`, `transfer_pct`, `front_wheel_kmh`, `rear_wheel_kmh`, `fuel_sensor_v`, `fuel_sensor_ohm`, `oil_c`, `oil_estimated`, `boost_error_kpa`, `lat_g`, `lon_g`, `ve_pct`, `kca_deg`, `boost_bar`, `epoch_ms`.

The 32-column generation is a reduced subset of these application fields. The 64-column generation appends: `P15 Rear O2 Sensor V`, `P65 A/F Correction #3 (16-bit ECU) %`, `P89 A/F Correction #3 (32-bit ECU) %`, `P119 Fuel Level Sensor Resistance ohm`, `S28 Radiator Fan Relay #1`, `S29 Radiator Fan Relay #2`, `P201 Injector Duty Cycle %`, `P202 Manifold Relative Pressure (Corrected) bar`, `E61 A/F Learning Airflow Range (Current) offset`, `E91 A/F Sensor #1 (4-byte) estimated AFR`, and `E92 A/F Sensor #1 (2-byte) estimated AFR`.

These are application labels. They do not encode the raw request address, response byte index, request header, or the identity of the module that supplied a value. In particular, a column label containing `P65`, `P89`, `P119`, `S28`, `E61`, `E91`, or `E92` is not proof of a corresponding ActiveOBD SSM2 descriptor address.

### Exact telemetry file inventory

Paths below are relative to `D:\Progects\SubiDash Light logs-20261215T144820Z-1-001\SubiDash Light logs\`.

**ROM 52421A4007 — 10 files**

- `5ML8A9TR\log-2026-12-04_03-23-07-3c8b93ab.txt.gz` — 1,582 rows; gearbox field empty/unknown.
- `5ML8A9TR\log-2026-12-06_12-28-28-3c8b93ab.txt.gz` — 52 rows; MT.
- `5ML8A9TR\log-2026-12-06_12-28-42-3c8b93ab.txt.gz` — 304 rows; MT.
- `5ML8A9TR\log-2026-12-06_12-28-51-3c8b93ab.txt.gz` — 2,925 rows; MT.
- `5ML8A9TR\log-2026-12-12_08-58-57-3c8b93ab.txt.gz` — 27 rows; MT.
- `5ML8A9TR\log-2026-12-12_08-59-05-3c8b93ab.txt.gz` — 49 rows; MT.
- `5ML8A9TR\log-2026-12-12_08-59-08-3c8b93ab.txt.gz` — 160 rows; MT.
- `5ML8A9TR\log-2026-12-12_08-59-12-3c8b93ab.txt.gz` — 1,687 rows; MT.
- `5ML8A9TR\log-2026-12-12_09-16-05-3c8b93ab.txt.gz` — 2 rows; MT.
- `5ML8A9TR\log-2026-12-12_14-43-51-3c8b93ab.txt.gz` — 770 rows; MT.

**ROM 5242164007 — 18 files**

- `MHBNKLYX\log-2026-12-06_19-38-28-b1d288af.txt.gz` — 616 rows; AT.
- `MHBNKLYX\log-2026-12-06_19-38-31-b1d288af.txt.gz` — 1,178 rows; AT.
- `MHBNKLYX\log-2026-12-07_09-29-38-b1d288af.txt.gz` — 807 rows; AT.
- `MHBNKLYX\log-2026-12-07_09-29-42-b1d288af.txt.gz` — 616 rows; AT.
- `MHBNKLYX\log-2026-12-11_05-32-11-b1d288af.txt.gz` — 518 rows; AT.
- `KMVR42W2\log-2026-12-12_09-19-30-1589e0d7.txt.gz` — 921 rows; AT.
- `KMVR42W2\log-2026-12-12_09-20-06-1589e0d7.txt.gz` — 970 rows; AT.
- `HCD7EQDL\unverified\log-2026-12-08_11-23-29-b78cd75f.txt.gz` — 1 row; unverified partial.
- `HCD7EQDL\unverified\log-2026-12-08_11-23-34-b78cd75f.txt.gz` — 1 row; unverified partial.
- `HCD7EQDL\unverified\log-2026-12-08_11-23-36-b78cd75f.txt.gz` — 4,031 rows; unverified partial.
- `HCD7EQDL\unverified\log-2026-12-09_11-12-21-b78cd75f.txt.gz` — 30 rows; unverified partial.
- `HCD7EQDL\unverified\log-2026-12-09_11-12-24-b78cd75f.txt.gz` — 8,791 rows; unverified partial.
- `HCD7EQDL\unverified\log-2026-12-09_11-12-27-b78cd75f.txt.gz` — 100 rows; unverified partial.
- `HCD7EQDL\unverified\log-2026-12-09_11-12-30-b78cd75f.txt.gz` — 5,500 rows; unverified partial.
- `HCD7EQDL\unverified\log-2026-12-09_11-12-36-b78cd75f.txt.gz` — 838 rows; unverified partial.
- `HCD7EQDL\unverified\log-2026-12-12_08-56-54-b78cd75f.txt.gz` — 344 rows; unverified partial.
- `HCD7EQDL\unverified\log-2026-12-12_08-56-57-b78cd75f.txt.gz` — 40 rows; unverified partial.
- `HCD7EQDL\unverified\log-2026-12-12_08-56-59-b78cd75f.txt.gz` — 180 rows; unverified partial.

**ROM 6202154007 — 12 files**

- `BUD87A3U\log-2026-12-06_13-19-43-7170a796.txt.gz` — 4,232 rows; AT.
- `BUD87A3U\log-2026-12-06_13-24-32-7170a796.txt.gz` — 1,962 rows; AT.
- `BUD87A3U\log-2026-12-06_15-52-18-7170a796.txt.gz` — 5,967 rows; AT.
- `BUD87A3U\log-2026-12-06_15-52-43-7170a796.txt.gz` — 3,095 rows; AT.
- `BUD87A3U\log-2026-12-06_15-53-02-7170a796.txt.gz` — 1,199 rows; AT.
- `BUD87A3U\log-2026-12-06_15-53-14-7170a796.txt.gz` — 853 rows; AT.
- `G3X8BK3B\log-2026-12-04_01-00-01-7a47e306.txt.gz` — 16,029 rows; gearbox unknown/empty.
- `G3X8BK3B\log-2026-12-05_07-30-21-7a47e306.txt.gz` — 1,244 rows; AT.
- `G3X8BK3B\log-2026-12-07_11-08-36-7a47e306.txt.gz` — 8,460 rows; AT.
- `G3X8BK3B\log-2026-12-07_11-08-42-7a47e306.txt.gz` — 8,460 rows; AT.
- `G3X8BK3B\log-2026-12-07_11-08-49-7a47e306.txt.gz` — 4,211 rows; AT.
- `UBJJ6L5S\log-2026-12-05_08-05-00-fcadfc87.txt.gz` — 231 rows; AT.

**Other identified ROMs**

- `TXS4WU3Z\log-2026-12-14_02-36-28-70b6ab7c.txt.gz` — ROM `3C42164006`, AT, 2,490 rows.
- `TXS4WU3Z\log-2026-12-14_02-36-34-70b6ab7c.txt.gz` — ROM `3C42164006`, AT, 12,230 rows.
- `PG6D9A8H\log-2026-12-14_00-59-07-9c38e2ee.txt.gz` — ROM `7E321C4007`, AT, 802 rows.

**ROM header `-` — 1 file**

- `MHBNKLYX\log-2026-12-07_09-29-33-b1d288af.txt.gz` — 6,153 rows; gearbox AT; ROM header is explicitly `-`.

**No ROM header — four files**

- `G3X8BK3B\log-2026-12-03_11-00-01-7a47e306.txt.gz` — 3,478 rows; 53 columns.
- `G3X8BK3B\log-2026-12-03_11-00-04-7a47e306.txt.gz` — 3,000 rows; 53 columns.
- `G3X8BK3B\log-2026-12-03_11-22-50-7a47e306.txt.gz` — 11,780 rows; 32 columns.
- `5ML8A9TR\log-2026-12-12_09-41-41-3c8b93ab.txt.gz` — 102 rows; 11-column pull summary.

The separate `D:\Progects\LOGS\` folder contains overlapping copies of several archived telemetry files and the additional 2026-12-25 `6202154007` export:

- `D:\Progects\LOGS\log-2026-12-06_12-28-51-3c8b93ab.txt`
- `D:\Progects\LOGS\log-2026-12-07_09-29-33-b1d288af.txt`
- `D:\Progects\LOGS\log-2026-12-07_09-29-38-b1d288af.txt`
- `D:\Progects\LOGS\log-2026-12-08_11-23-36-b78cd75f.txt`
- `D:\Progects\LOGS\log-2026-12-09_11-12-24-b78cd75f.txt`
- `D:\Progects\LOGS\log-2026-12-12_09-20-06-1589e0d7.txt`
- `D:\Progects\LOGS\log-2026-12-25_13-38-38-7a47e306.txt` and its `.txt.gz` copy — ROM `6202154007`, 2008 Legacy 2.5i AT metadata, 32-column schema.

## Raw diagnostic captures that can support address-level claims

These files are separate from the CSV exports. Raw protocol lines preserve request addresses and E8 payloads; they are the evidence used for the 27 descriptor matches.

### ROM 52421A4007

- ELM/CAN source: `D:\Progects\SubiDash Light logs-20261215T144820Z-1-001\SubiDash Light logs\5ML8A9TR\log-2026-12-05_16-25-35-3c8b93ab.txt.gz` (SHA-256 `4D3EC585BCC153433E59EB2939B718531D2415E881BF183ADBA30FF9AA631D6D8`). It records 28 distinct single-address A8 commands with E8 replies. Exact `ecuReg` joins: **21/28**. This source is preserved as `app/src/test/resources/elm/52421A4007-can-2026-12-05.tsv`; replay tests are test evidence, while the original gzip is the live capture.
- OpenPort/K-Line source: `D:\Progects\SubiDash Light logs-20261215T144820Z-1-001\SubiDash Light logs\5ML8A9TR\log-2026-12-12_15-10-07-3c8b93ab.txt.gz` (SHA-256 `14FA9191ED317A2B8F7F1574D127EC03F918C4476C1DC53C2B2663B31026DB2D`, 3,442 decompressed lines). It identifies SSM `A21002`, ROM `52421A4007`, OpenPort 2.0, K-Line. It directly confirms A8 address `0000F9` with E8 raw byte `10` (application reports IAM 1.00), E44–E47 four-byte groups, three Learning memory blocks, and four 64-address FLKC sparse reads. Of these, `0000F9` is the only exact `ecuReg` in the 164-row catalog among the Learning-specific addresses listed in that capture. E44–E47, `0C6818`, `0CB5A4`, `0CB588`, and `FF2C10..FF2E0B` do not directly match a catalog `ecuReg`.
- Other same-ROM diagnostic files with A8/E8 text in the archive include `5ML8A9TR\log-2026-12-12_14-44-31-3c8b93ab.txt.gz`, `5ML8A9TR\log-2026-12-12_15-43-16-3c8b93ab.txt.gz`, and `5ML8A9TR\log-2026-12-12_16-05-00-3c8b93ab.txt.gz`. They are supplementary sessions; the exact 21-address count above comes from the Dec 5 transcript fixture/source.

### ROM 5242164007

- Primary SubiDash K-Line capture: `D:\Progects\LOGS\log-2026-12-12_01-59-21-b78cd75f.txt` (SubiDash Light 0.60, USB KKL adapter, K-Line; SSM `A21002`; gearbox header AT). It records 148 A8 00 requests and 145 length-matched E8 responses: ECU 39/39, TCU 106/109, with three unanswered TCU attempts. The repeated 23/24-address ECU routine batches contain **21 exact SSM2 `ecuReg` matches**. A8 01 has 124 TX attempts but no RX stream response; ROM-specific high-memory request/catalog overlaps remain request-only.
- The TCU batch includes address `00004A`, which numerically equals the SSM2 `Gear Position` descriptor's `ecuReg`. It is an observed TCU-destination batch member with a correctly sized batch response, but this does not prove that the SSM2 descriptor is a TCU definition or that the value was individually decoded as Gear Position. Keep it as a separate transport-level observation, outside the 27 ECU descriptor confirmations.
- Additional archived same-ROM files with A8/E8 traffic include `5M9YUBLE\log-2026-12-06_12-24-32-d315544c.txt.gz`, `5M9YUBLE\log-2026-12-06_12-30-37-d315544c.txt.gz`, `5M9YUBLE\log-2026-12-12_19-17-20-d315544c.txt.gz`, `5M9YUBLE\log-2026-12-13_09-37-49-d315544c.txt.gz`, and multiple `HCD7EQDL\unverified\` files. Unverified files must not be promoted to positive evidence.

### ROM 6202154007

- SubiDash OpenPort/K-Line capture: `D:\Progects\LOGS\log-2026-12-25_13-39-08-7a47e306.txt` (SubiDash Light 0.68, OpenPort 2.0, K-Line; SSM `A21002`; ROM `6202154007`; vehicle metadata `JDM Legacy 2.5i 2008 AT`). It records repeated ECU A8 00 routine batches and E8 replies, TCU-destination A8 00 batches, and two ECU bulk batches. The routine batch contains the same 21 exact SSM2 `ecuReg` address keys as the 5242164007 K-Line capture. The log also records `RomRaider: 139 parameters` and `not supported by this ECU, ignored: 22 30 3C`; a batch E8 response therefore does not mean every listed address is supported. A8 01 stream writes appear, but no RX stream response is recorded.
- The CSV counterpart is `D:\Progects\LOGS\log-2026-12-25_13-38-38-7a47e306.txt` (and `.txt.gz`). The shared ROM/device suffix and adjacent timestamps make them closely related exports, but there is no per-row address/request timestamp join. The CSV values cannot be assigned to the individual A8 addresses in the diagnostic log.
- ActiveOBD HCI/RFCOMM project capture: `D:\Progects\REA\rea-work\ReverseAOBD\diagnostics\samsung\btsnoop_hci.log.evening`, `btsnoop_hci.log.last.evening`, and decoded `activeobd-rfcomm-transcript-2026-12-21.csv` (15,599 rows). This is a real vehicle-session capture from ActiveOBD, not SubiDash telemetry. It records 2,990 A8 TX and 2,990 corresponding terminal RX responses. Fourteen distinct positive `(ATSH header, A8 address)` keys exactly match SSM2 `ecuReg`: 13 under `7E0`, one under `7E1`. The `7E1` module role remains unknown. Four other positive keys and two strong UI correlations are not direct SSM2 joins. Exact matches and their raw sample counts are documented in `ReverseAOBD/evidence/a8-capture-to-sensor-mapping-2026-12-21.md`.
- `D:\Progects\LOGS\log-2026-12-13_02-29-21-9a649336.txt` is a real SubiDash 0.62 CAN frame log with timestamped ISO-TP A8/E8 TX/RX, headers `7E0`/`7E1`, a 29-address ECU request vector and a length-matched 29-byte E8 response. **21 of its 29 requested addresses exactly match SSM2 `ecuReg` values.** Its ROM `6202154007` comes from the application log header; the file does not contain a raw AA identity response, and the exact vehicle identity is unknown. The archived copy `BUD87A3U\unverified\log-2026-12-13_02-29-21-9a649336.txt.gz` is explicitly marked unverified. Treat the raw CAN transaction as observed, and its ROM/vehicle attribution as qualified.

### Other ROMs

Telemetry exports exist for `3C42164006` and `7E321C4007`, but this audit found no matching verified raw A8/E8 capture with ROM provenance for either. Their CSV values cannot confirm any particular one of the 164 SSM2 addresses.

## The 27 exact SSM2 address matches

The following rows have at least one real captured A8 request address exactly equal to the exported `SSM2.ecuReg`, with a positive E8 response observed in the associated capture. This confirms the address-level transaction for that session. It does not certify the formula, calibration meaning, ActiveOBD capability predicate, or general applicability to other ROMs.

| `ecuReg` | ActiveOBD SSM2 descriptor | Positive raw capture evidence |
|---|---|---|
| `000008` | Coolant Temperature | 52421A4007 ELM; 5242164007 K-Line; 6202154007 K-Line and CAN batch; ActiveOBD HCI |
| `000009` | Air/Fuel Correction #1 | 52421A4007 ELM; 5242164007 K-Line; 6202154007 K-Line and CAN batch |
| `00000A` | Air/Fuel Learning #1 | Same routine captures; also ActiveOBD HCI |
| `00000D` | Manifold Absolute Pressure | 52421A4007 ELM; 5242164007 K-Line; 6202154007 K-Line and CAN batch |
| `00000F` | Engine Speed | Same routine captures; 524216/620215 batches also request adjacent `00000E` |
| `000010` | Vehicle Speed | Same routine captures |
| `000011` | Ignition Timing | Same routine captures; also ActiveOBD HCI |
| `000012` | Intake Air Temperature | Same routine captures; also ActiveOBD HCI |
| `000014` | Mass Air Flow | Same routine captures; also ActiveOBD HCI; only address/sample overlap is confirmed, not a complete two-byte value/formula path |
| `00001C` | Battery Voltage ECU-side | Same routine captures; ActiveOBD HCI positive sample is under header `7E1` |
| `000020` | Fuel Injection #1 Pulse | 52421A4007 ELM; 5242164007 K-Line; 6202154007 K-Line and CAN batch |
| `000022` | Knock Correction Advance | Same routine captures |
| `000023` | Atmosphere Pressure | Same routine captures |
| `000024` | Manifold Relative Pressure | Same routine captures |
| `000029` | Accelerator Pedal Travel | Same routine captures; also ActiveOBD HCI |
| `000030` | Primary Wastegate Duty Cycle | Same routine captures |
| `00003A` | Alternator Duty | Same routine captures; also ActiveOBD HCI |
| `00003C` | Variable Valve Timing Advance Angle (Right, Intake) | Same routine captures |
| `000046` | Air/Fuel Sensor #1 Lambda | Same routine captures |
| `0000D0` | Air/Fuel Correction #3 | ActiveOBD HCI positive response; the K-Line routine batches do not include this address as a direct A8 00 item |
| `0000F9` | IAM | ActiveOBD HCI; 52421A4007 Dec 12 K-Line P90 read |
| `0000FA` | Throttle Motor Duty | 52421A4007 ELM; 5242164007 K-Line; 6202154007 K-Line |
| `00010A` | Memorized Cruise Speed | ActiveOBD HCI positive response |
| `00010D` | Fuel Level Sensor Resistance | 52421A4007 ELM; 5242164007 K-Line; 6202154007 K-Line |
| `000113` | Oil Temperature | ActiveOBD HCI positive response |
| `00011E` | VVL Lift Mode | ActiveOBD HCI positive response |
| `000199` | Fine Learning Knock Correction | ActiveOBD HCI positive response |

Count: **27/164 exact address matches**. The 23/24-address ECU routine batch has 21 exact SSM2 address matches and is repeated on more than one ROM; the 620215 CAN capture independently records 21 exact overlaps within its 29-address batch. The six additional rows (`0000D0`, `0000F9`, `00010A`, `000113`, `00011E`, `000199`) are supplied by the ActiveOBD HCI capture and the separate 52421A4007 P90 K-Line read. The 620215 `7E1/00001C` header role is unknown, and the 620215 HCI capture's `7E1` must not be called TCU based on the number alone.

## What the telemetry values can and cannot establish

### CONFIRMED

- The 47 time-series CSV exports contain repeated application-level values for common engine channels, and the AT sessions also contain populated transmission-facing fields. The CSV headers and row values are real SubiDash exports with ROM/session metadata as inventoried above.
- The raw diagnostic files named above contain A8 request addresses and E8 response bytes for the address matches listed in the 27-row crosswalk.
- The 5242164007 K-Line capture separately identifies ECU (`80 10 F0`) and TCU (`80 18 F0`) request destinations and records 39/39 ECU and 106/109 TCU length-matched E8 responses.
- The 52421A4007 K-Line capture confirms the P90/`0000F9` response and Learning-specific memory responses for that ROM/session.
- The 6202154007 ActiveOBD HCI capture confirms 14 direct SSM2 address joins (13 under `7E0`, one under `7E1`); the SubiDash 6202154007 K-Line log separately confirms the repeated 21-address ECU routine batch.

### INFERRED

- CSV columns with familiar labels (e.g. `coolant_c`, `rpm`, `iam`, `flkc_deg`, `atf_c`) likely represent the application-level signals named by those columns. Their exact raw source, address, response byte position, formula, module endpoint, and cache/derived-value behavior cannot be recovered from the CSV row alone.
- Adjacent Dec 25 CSV and diagnostic exports with the same device/ROM suffix are closely related sessions. A per-row timestamp-to-address association has not been demonstrated.
- The 27 address joins are candidates for ROM-scoped applicability evidence. They do not establish that ActiveOBD's internal capability gate accepted or selected all 27 descriptor instances.

### UNKNOWN

- Exact raw address and response-byte lineage for every CSV column.
- Which exact request supplied each CSV row value, and whether values were directly read, cached, held across a detour, derived, or estimated. `oil_estimated` explicitly distinguishes estimated oil-temperature rows in some sessions.
- Whether any of the 137 SSM2 descriptors without a positive direct address match is unsupported, unpolled, filtered, unavailable in that session, or simply absent from the captured request set.
- The exact ECU/TCU identity behind ActiveOBD HCI header `7E1`; a CAN response header or CSV AT label alone does not establish module identity.
- Whether any A8 01 stream request in the 5242164007 or 6202154007 logs returned values. The inspected files show A8 01 TX attempts without an RX stream response.
- Semantic/scaling correctness for every one of the 27 address-matched descriptors. Address equality and E8 response presence do not execute or validate the exported `formula`, `bytenr`, or `bitnr` fields.

## Audit method and boundaries

- Enumerated `log-*` files under the supplied SubiDash Light archive and `D:\Progects\LOGS`; identified CSV exports by their `# ROM ID` metadata and `Time,...` header; counted rows, fields, ROM and gearbox metadata.
- Scanned project log files for A8/E8 and CAN TX/RX records. For descriptor matches, used exact six-digit `ecuReg` equality against the raw A8 address after zero-extension. No sensor name was inferred from an unmatched address or from a value range.
- Used the 164-row source at `docs/activeobd-catalog-export-2026-12-26/activeobd_ssm2_catalog_3_8_6.csv` as the descriptor inventory.
- Supporting reports: `docs/telemetry-cross-vehicle-comparison-2026-12-26.md`, `docs/diagnostic-evidence-matrix.md`, `docs/activeobd-ssm2-crosswalk.md`, `docs/rom-52421a4007-learning-kline-capture.md`, `docs/rom-52421a4007-elm-can-capture.md`, `docs/rom-5242164007-kline-a8-e8-crosswalk-2026-12-26.md`, `ReverseAOBD/evidence/a8-capture-to-sensor-mapping-2026-12-21.md`, and `ReverseAOBD/evidence/ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md`.

No existing report, catalog, source file, test, APK, or polling configuration was modified.
