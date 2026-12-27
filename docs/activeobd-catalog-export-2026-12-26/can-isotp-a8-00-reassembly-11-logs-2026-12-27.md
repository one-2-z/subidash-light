# CAN ISO-TP reassembly — 11 SubiDash logs

**Date:** 2026-12-27  
**Scope:** read-only reassembly of every CAN-bearing SubiDash gzip log in the bounded 52421A/620215 set; extraction of A8 00 address vectors; length-matched positive E8 responses; exact joins to the 164-row `ecuReg` matrix; source trust, identity and overlap qualifications.  
**Changes:** this supplement only. No matrix, errata, README, manifest, source log, fixture, production code or polling change.

## Executive result

The specific 11-log follow-up was **not** already present in the earlier raw-protocol inventory. This supplement covers four `52421A4007` logs and seven `6202154007` logs.

- The CAN reassembler recovered complete A8 00 requests from all 11 files. Positive E8 rows below mean the reassembled response begins with service `E8` and its ISO-TP payload length is exactly `1 + address_count` (one E8 service byte plus one data byte per requested address). The reported response length is the ISO-TP payload length; it is **not** an E8-internal length byte.
- The `7E0 → 7E8` pair is the primary ECU endpoint. For `6202154007`, the CAN AA response on this pair carries raw SSM identity bytes `EA A2 10 02 62 02 15 40 07…`, directly corroborating the ROM. The secondary `7E1 → 7E9` endpoint returns a 12-address vector, but the raw CAN captures do not identify that module as TCU; `00004A` is only a TCU-side candidate based on separate K-Line evidence.
- The 164-row matrix has 25 exact `ecuReg` joins in the primary 29-/46-address vectors. The 23-address vector joins 20 rows; the 24-address vector joins 21. The 12-address secondary vector joins only `00004A` (Gear Position), which must remain separate from ECU evidence.
- Exact repeated transaction signatures show that several files are overlapping exports/history, not independent confirmations: four transactions are duplicated between the 52421A 14:44 and 15:10 files; four between 15:43 and 16:05; 15 between the 620215 Dec 6 pair; and all 15 between the Dec 11 pair. The two Dec 13 unverified files overlap on nine identical request timestamp/vector keys but contain different E8 payloads for those keys; they are conflicting/ambiguous copies and must not be counted as independent confirmations.
- The verified archive contains 24 unique positive 52421A transactions and 47 unique positive 620215 transactions after exact-signature de-duplication. Dec 13 unverified traffic is reported separately and is not added to those verified totals.

## Method and interpretation rules

1. Decompressed each `.txt.gz` source in memory; source archives were not modified.
2. Parsed timestamped `CAN TX/RX <arbitration-id> <8 bytes>` records. Reassembled ISO-TP First Frames (`1x`), Consecutive Frames (`2x`) and Single Frames (`0x`); Flow Control (`3x`) is transport control, not application payload.
3. Recognized a request only when the reassembled TX payload begins `A8 00` and the remainder parses exactly as ordered three-byte addresses. The address vector order is preserved.
4. Recognized a positive E8 response only when the reassembled RX payload begins `E8` and has exactly one more byte than the A8 address count. Response IDs are paired as `7E0→7E8` and `7E1→7E9`.
5. Joined addresses by exact numeric equality against the `ecuReg` field in `ssm2-live-evidence-row-matrix-2026-12-27.csv` (164 rows). This is an address join only; it does not validate formulas, capability predicates, semantic applicability or per-address support flags.

**Pairing limitation:** CAN RX records do not carry the `att5` submission identifier. Repeated requests to the same endpoint can therefore be correlated by endpoint, timestamp/order and expected response length, but the log does not provide a universal request-ID-to-RX-ID binding. Counts are reported as *length-matched E8 exchanges*, not as proof of a stronger transport transaction identifier. Unanswered requests, orphan E8 payloads and unfinished ISO-TP flows are retained as separate outcomes.

## Per-file results

All paths below are relative to `D:\Progects\SubiDash Light logs-20261215T144820Z-1-001\SubiDash Light logs\`. `verified` / `unverified` records the archive directory classification; it is not a claim that every record in a file belongs to the header's currently selected transport.

| Source file | Archive class / header context | CAN frames | A8 00 requests | Length-matched E8 | Unmatched A8 | Orphan E8 | Raw CAN AA ROM |
|---|---|---:|---:|---:|---:|---:|---|
| `5ML8A9TR/log-2026-12-12_14-44-31-3c8b93ab.txt.gz` | verified; app header `52421A4007`, OpenPort 2.0/CAN, MT | 218 | 8 | 8 | 0 | 1 | Not found |
| `5ML8A9TR/log-2026-12-12_15-10-07-3c8b93ab.txt.gz` | verified; app header `52421A4007`, OpenPort 2.0/K-Line; includes earlier CAN records and a later CAN attempt | 430 | 14 | 12 | 2 | 0 | Not found in CAN; same file has raw K-Line SSM init/ROM |
| `5ML8A9TR/log-2026-12-12_15-43-16-3c8b93ab.txt.gz` | verified; app header `52421A4007`, OpenPort 2.0/CAN, MT | 218 | 9 | 8 | 1 | 1 | Not found |
| `5ML8A9TR/log-2026-12-12_16-05-00-3c8b93ab.txt.gz` | verified; app header `52421A4007`, ELM327/CAN | 118 | 4 | 4 | 0 | 0 | Not found |
| `BUD87A3U/log-2026-12-06_13-16-53-7170a796.txt.gz` | verified; app header `6202154007`, JDM Legacy 2.5i 2008 AT, OpenPort 2.0/CAN | 438 | 23 | 22 | 1 | 1 | Yes: `6202154007` |
| `BUD87A3U/log-2026-12-06_14-52-14-7170a796.txt.gz` | verified; app header `6202154007`, OpenPort 2.0 not found at header | 688 | 26 | 25 | 1 | 1 | Yes: `6202154007` |
| `BUD87A3U/log-2026-12-11_12-24-28-7170a796.txt.gz` | verified; app header `6202154007`, adapter auto / K-Line header; embedded CAN records | 282 | 15 | 15 | 0 | 0 | Yes: `6202154007` |
| `BUD87A3U/log-2026-12-11_14-15-36-7170a796.txt.gz` | verified; app header `6202154007`, JDM Legacy 2.5i 2008 AT, OpenPort 2.0/K-Line header; embedded CAN records | 282 | 15 | 15 | 0 | 0 | Yes: `6202154007` |
| `BUD87A3U/unverified/log-2026-12-13_02-29-11-9a649336.txt.gz` | **unverified**; app header ROM `6202154007`, OpenPort not found | 1,416 | 80 | 72 | 8 | 9 | No; ROM is app metadata only |
| `BUD87A3U/unverified/log-2026-12-13_02-29-21-9a649336.txt.gz` | **unverified**; app header ROM `6202154007`, OpenPort not found | 1,029 | 48 | 36 | 12 | 9 | No; ROM is app metadata only |
| `BUD87A3U/unverified/log-2026-12-13_10-39-17-9a649336.txt.gz` | **unverified**; app header `6202154007`, JDM Legacy 2.5i 2008 AT / K-Line header; contains CAN frames | 73 | 4 | 3 | 1 | 1 | Yes: `6202154007` |

`Raw CAN AA ROM` means the file contains a reassembled CAN RX payload beginning `EA A2 10 02 62…` after a `7E0` AA request. That proves the ROM bytes for that exchange, not the VIN or the physical vehicle identity. The Dec 13 `02-29-11` and `02-29-21` files do not contain such a response.

## Distinct A8 00 vectors and E8 lengths

### ROM `52421A4007`

All observed requests use TX ID `7E0`; responses use RX ID `7E8`.

| Ordered address count | ISO-TP A8 request payload length | Positive E8 payload length | Exact `ecuReg` joins |
|---:|---:|---:|---:|
| 23 | `0x47` (71 bytes) | `0x18` (24 bytes) | 20 |
| 24 | `0x4A` (74 bytes) | `0x19` (25 bytes) | 21 |
| 46 | `0x8C` (140 bytes) | `0x2F` (47 bytes) | 25 |
| 3 | `0x0B` (11 bytes) | `0x04` (4 bytes) | 0 |
| 1 | `0x05` (5 bytes) | `0x02` (2 bytes) | 0 |

The 23-address vector is:

```text
000008 00000E 00000F 000010 000011 000012 000013 000014 000015
00001C 000020 000022 000023 000024 000009 00000A 000046 000030
000029 00000D 00003C 00003A 0000FA
```

The 24-address vector is exactly that vector with `00010D` appended.

The three-address vector is `0000DA 0000DB 0000DC`; the one-address vector is `000061`.

The 46-address vector is:

```text
000008 00000E 00000F 000010 000011 000012 000013 000014 000015
00001C 000020 000022 000023 000024 000009 00000A 000046 000030
000029 00000D 00003C 00003A 0000FA 00010D 000028 0000F9 000199
000113 000065 FF7F90 FF7F91 FF7F92 FF7F93 FF6778 FF6779 FF677A
FF677B FF6D14 FF677C FF677D FF677E FF677F FF74CC FF74CD FF74CE
FF74CF
```

The exact 25 `ecuReg` matches in the 46-address vector (and in the 620215 29-address vector) are:

| `ecuReg` | Matrix title |
|---|---|
| `000008` | Coolant Temperature |
| `000009` | Air/Fuel Correction #1 |
| `00000A` | Air/Fuel Learning #1 |
| `00000D` | Manifold Absolute Pressure |
| `00000F` | Engine Speed |
| `000010` | Vehicle Speed |
| `000011` | Ignition Timing |
| `000012` | Intake Air Temperature |
| `000014` | Mass Air Flow |
| `00001C` | Battery Voltage ECU-side |
| `000020` | Fuel Injection #1 Pulse |
| `000022` | Knock Correction Advance |
| `000023` | Atmosphere Pressure |
| `000024` | Manifold Relative Pressure |
| `000028` | Learned Ignition Timing |
| `000029` | Accelerator Pedal Travel |
| `000030` | Primary Wastegate Duty Cycle |
| `00003A` | Alternator Duty |
| `00003C` | Variable Valve Timing (VVT) Advance Angle Amount (Right, Intake) |
| `000046` | Air/Fuel Sensor #1 Lambda |
| `0000F9` | IAM (Ignition Advance Multiplier) |
| `0000FA` | Throttle Motor Duty |
| `00010D` | Fuel Level Sensor Resistance |
| `000113` | Oil Temperature |
| `000199` | Fine Learning Knock Correction |

For the 23-address vector, the exact join is the 20 addresses in the table above excluding `000028`, `0000F9`, `00010D`, `000113` and `000199`. The 24-address vector adds `00010D`, for 21 joins. The 46-address vector has all 25 joins; its other addresses do not join the 164-row matrix.

### ROM `6202154007`

The primary vector uses `7E0 → 7E8`; the secondary vector uses `7E1 → 7E9`.

| Endpoint pair | Ordered address count | ISO-TP A8 request payload length | Positive E8 payload length | Exact `ecuReg` joins |
|---|---:|---:|---:|---:|
| `7E0 → 7E8` | 23 | `0x47` (71 bytes) | `0x18` (24 bytes) | 20 |
| `7E0 → 7E8` | 24 | `0x4A` (74 bytes) | `0x19` (25 bytes) | 21 |
| `7E0 → 7E8` | 29 | `0x59` (89 bytes) | `0x1E` (30 bytes) | 25 |
| `7E0 → 7E8` | 1 | `0x05` (5 bytes) | `0x02` (2 bytes) | 0 |
| `7E1 → 7E9` | 12 | `0x26` (38 bytes) | `0x0D` (13 bytes) | 1 |

The 23- and 24-address vectors are the same ordered vectors shown for ROM 52421A above. The 29-address vector is:

```text
000008 00000E 00000F 000010 000011 000012 000013 000014 000015
00001C 000020 000022 000023 000024 000009 00000A 000046 000030
000029 00000D 00003C 00003A 0000FA 00010D 000028 0000F9 000199
000113 000065
```

The 12-address secondary vector is:

```text
000048 00004A 00004B 00004C 00004D 00004F
000050 000051 000056 00006B 00006A 00006D
```

Its only exact matrix join is `00004A` — Gear Position. This is **not** sufficient to label `7E1/7E9` as TCU. Separate K-Line captures explicitly identify `80 18 F0` as TCU, but no equivalent module-identification response was captured for CAN ID `7E1/7E9`. Keep it as a secondary-module endpoint of unknown role; `00004A` is a TCU-side candidate, not a confirmed CAN TCU mapping.

## Duplicate and overlapping capture assessment

Exact overlap means same TX endpoint, timestamp, ordered A8 vector and raw reassembled E8 payload.

| Files | Exact repeated positive exchanges | Assessment |
|---|---:|---|
| 52421A Dec 14:44 and Dec 15:10 | 4 | Dec 15:10 contains the earlier 19:42 CAN transactions in its previous-run/history section. Do not count those four twice. The later 20:07 activity in Dec 15:10 adds its own 46-address responses; two `0000F9` A8 00 requests at 20:07:55.787 and 20:07:57.291 have no length-matched E8 response. |
| 52421A Dec 15:43 and Dec 16:05 | 4 | The four Dec 16:05 CAN exchanges at 20:42:01.123–20:42:01.257 exactly repeat the Dec 15:43 CAN exchanges. Dec 16:05 header identifies ELM327; these inherited CAN lines are not a separate ELM CAN frame capture. |
| 620215 Dec 6 13:16 and 14:52 | 15 | Exact same 5-cycle batches for the 23-, 24- and 1-address vectors are present in both files. Treat the later file as overlapping export/history for those 15 exchanges. Each file also has seven positive 29-address exchanges and one unanswered 29-address attempt. |
| 620215 Dec 11 12:24 and 14:15 | 15 | All 15 positive exchanges (five each of the 23-, 24- and 1-address vectors) are exact repeats. These are not 30 independent confirmations. |
| 620215 Dec 13 02:29-11 and 02:29-21 | 9 request keys | Nine request keys have the same endpoint, timestamp and address vector in both unverified files, but their E8 payload bytes differ. Treat these as conflicting/ambiguous overlapping copies, not independent confirmations and not exact duplicate response evidence. Neither file contains raw AA identity bytes. |

After exact positive-signature de-duplication, the verified archive contains 24 unique 52421A positive exchanges and 47 unique 620215 positive exchanges. The 620215 Dec 13 unverified records and Dec 13 10:39 unverified record remain separate and are not included in those verified totals.

## ROM and vehicle provenance boundaries

### ROM `52421A4007`

- The four source headers report app ROM `52421A4007`; they also report a manual-transmission context, while the car-name field is hidden.
- The CAN frame sets do not contain a reassembled raw AA identity response. The Dec 12 15:10:07 file separately contains raw K-Line SSM initialization identifying `A21002` and ROM `52421A4007` (also documented in `docs/rom-52421a4007-learning-kline-capture.md`). This corroborates the ROM in that K-Line session; do not silently relabel every earlier CAN history record as a separately AA-identified CAN session.
- These logs are not the user's `6202154007` Legacy. Keep the ROM families and their vehicle provenance separate.

### ROM `6202154007`

- Dec 6 13:16, Dec 6 14:52, Dec 11 12:24, Dec 11 14:15, and Dec 13 10:39 files contain raw CAN AA response data whose ROM bytes decode to `6202154007`.
- Dec 13 02:29-11 and 02:29-21 contain only app-header ROM metadata; they have no raw AA response in the captured CAN frames.
- Several headers label the car `JDM Legacy 2.5i 2008 AT`. That is app metadata, not a VIN or independent proof of the physical vehicle. The raw AA response establishes the ECU ROM, not the exact car identity. Do not infer that every BUD87A3U archive record is the user's own Legacy solely from the matching ROM/model string.
- The Dec 13 02:29 pair is explicitly stored under `unverified/`; its traffic must remain unverified even though the app header contains a ROM string.

## Source integrity fingerprints

SHA-256 values below are for the **decompressed UTF-8 text**, not the `.gz` container. Line counts refer to the decompressed text.

| Source file | Lines | SHA-256 (decompressed text) |
|---|---:|---|
| `5ML8A9TR/log-2026-12-12_14-44-31-3c8b93ab.txt.gz` | 1,789 | `10ed1a12b70ab3c3e83f12cc5b94e65fdca6eb709915fddb6ba0be52c11ffcf7` |
| `5ML8A9TR/log-2026-12-12_15-10-07-3c8b93ab.txt.gz` | 3,442 | `803bad2bc9835e013546d9b69376c6645a3df7ea31defdd1e1ba4bd6123c3347` |
| `5ML8A9TR/log-2026-12-12_15-43-16-3c8b93ab.txt.gz` | 655 | `9b340016a715e935767fe38775abbb9c14b2df30082db74f59ae45126458ecbc` |
| `5ML8A9TR/log-2026-12-12_16-05-00-3c8b93ab.txt.gz` | 1,619 | `f6a53ea7eeae7cc848d9e0c3161100608222dc23328cd9513f8ff38bcf7618ed` |
| `BUD87A3U/log-2026-12-06_13-16-53-7170a796.txt.gz` | 3,603 | `899957045dcfdb9ae66a2dfba8e5601c17f87041188725562138ce28635e2a05` |
| `BUD87A3U/log-2026-12-06_14-52-14-7170a796.txt.gz` | 3,693 | `55936838ce6e3a3960baaa1ba0bb6c62c7de6024b6521ba91c5a07580e041a9a` |
| `BUD87A3U/log-2026-12-11_12-24-28-7170a796.txt.gz` | 1,953 | `7d0b42a59213f3a8cf5cdb8237e7f87c83b5e1ed606ba6bb3b8d9ba2df4a8376` |
| `BUD87A3U/log-2026-12-11_14-15-36-7170a796.txt.gz` | 1,714 | `0a306551ddaa738f8e588c97ba84c8de811db4ca1dc957423266abaeff76c076` |
| `BUD87A3U/unverified/log-2026-12-13_02-29-11-9a649336.txt.gz` | 3,465 | `9b70e66c2faae1459c6a7a8f9d278bd8b432dbf0aa168fbe76eecc12b4928327` |
| `BUD87A3U/unverified/log-2026-12-13_02-29-21-9a649336.txt.gz` | 3,502 | `fecac107db4eef36e2ca921218d03d52c73593060b2c7debaf8fcb2705f8a135` |
| `BUD87A3U/unverified/log-2026-12-13_10-39-17-9a649336.txt.gz` | 726 | `5f7e11348f933605bd0ff64e82f5be3fdcecb60fa58bc69a7f73f0ec2ab7d05c` |

## What this does and does not establish

- Establishes the ordered A8 00 vectors physically present in the CAN log records, the complete ISO-TP E8 payload lengths, and exact address joins to the current 164-row `ecuReg` matrix.
- Establishes raw CAN AA ROM bytes for the listed 620215 files that contain the reassembled AA response; does not establish VIN or exact vehicle identity.
- Does not turn the unverified Dec 13 traffic into verified evidence; does not treat duplicated/overlapping logs as independent vehicles or captures.
- Does not prove that every address in a length-matched batch is individually supported. In particular, SubiDash explicitly marks `000022`, `000030` and `00003C` unsupported/ignored in some ROM sessions despite their presence in batch responses.
- Does not resolve the CAN `7E1/7E9` module role. A raw module identification exchange is still needed before calling that endpoint TCU.
- Does not modify or replace the matrix. This is a standalone supplement only.
