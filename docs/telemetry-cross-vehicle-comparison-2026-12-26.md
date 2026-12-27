# SubiDash telemetry — cross-session and cross-ROM comparison (2026-12-26)

**Status:** CSV telemetry analysis only. No production polling or source-code changes.

## Scope and provenance

Three CSV telemetry files were found in `D:/Progects/LOGS` among the recently added files. The two `b1d288af` files share the same VIN and automatic-transmission header; the `3c8b93ab` file is a separate manual-transmission vehicle. VINs and GPS coordinates are intentionally not repeated here.

| File | ROM header | Gearbox | Data rows | Elapsed (`epoch_ms`) | Median row interval |
|---|---|---:|---:|---:|---:|
| `log-2026-12-07_09-29-33-b1d288af.txt` | `-` (not identified) | AT | 6,153 | 1,427.0 s | 222 ms |
| `log-2026-12-07_09-29-38-b1d288af.txt` | `5242164007` | AT | 807 | 2,163.8 s | 2,275.5 ms |
| `log-2026-12-06_12-28-51-3c8b93ab.txt` | `52421A4007` | MT | 2,925 | 2,295.8 s | 674 ms |

SHA-256:

- `log-2026-12-07_09-29-33-b1d288af.txt`: `8fd951038c10c51e10c18fc7e9f1cb45ba3f31f54d11ca38e27c268b29efd399`
- `log-2026-12-07_09-29-38-b1d288af.txt`: `6a9a63ae7c4b269b942e544bdd11727e288ad1ca32853671e02b9c8ddc61e6cd`
- `log-2026-12-06_12-28-51-3c8b93ab.txt`: `97f5e5a22c10c4dbb872ef9bbc810fd51b1e87ed83228d28f5a02f06305dcd59`

All three files have the same CSV schema. They contain sampled/derived telemetry values and timestamps, not raw SSM frames. Searches found no raw `A8`, `E8`, `CAN TX/RX`, or K-Line transaction records in these CSVs. Consequently this analysis cannot count protocol requests, map each CSV column to a specific wire address, or prove ECU response semantics from the CSV alone.

## Coverage shared by all three sessions

All three files contain non-empty values for these 26 columns:

`Time`, `rpm`, `speed_kmh`, `coolant_c`, `intake_c`, `battery_v`, `throttle_pct`, `pedal_pct`, `load_grev`, `maf_gs`, `af_corr_pct`, `af_learn_pct`, `afr`, `fuel_lh`, `timing_deg`, `atm_kpa`, `map_kpa`, `boost_kpa`, `gps_speed_kmh`, `gps_alt_m`, `gps_lat`, `gps_lon`, `oil_c`, `oil_estimated`, `ve_pct`, `epoch_ms`.

This is useful application-level evidence that SubiDash can produce a substantial common engine-telemetry surface across both ROM families and both gearbox types. It is **not** evidence that all three ECUs use identical addresses, capability bits, formulas, or calibration semantics. GPS columns are present but are not analyzed here.

## Same-VIN AT comparison: ROM unidentified vs `5242164007`

The two `b1d288af` files have the same VIN and AT header, but they are separate recording windows. The first has no ROM identity in its header; the second explicitly identifies `5242164007`. They must not be treated as two independent vehicles or as a controlled same-condition comparison.

| Signal | ROM-unidentified session | `5242164007` session |
|---|---:|---:|
| RPM | 287–3,004; 6,153/6,153 rows | 365–4,125; 807/807 rows |
| Vehicle speed | 0–51 km/h | 0–77 km/h |
| Coolant | 39–96 °C | 58–97 °C |
| MAF | 1.70–57.27 g/s | 2.21–83.81 g/s |
| A/F correction | −7.81…+11.72% | −11.72…+7.03% |
| A/F learning | +3.13…+13.28% | +1.56…+11.72% |
| Oil temperature | 35–100 °C; `oil_estimated=1` in every populated row | 47–96 °C; `oil_estimated` changes between 0 and 1 |
| IAM | no values | 803/807 rows; always `0.0` |
| FLKC | no values | 803/807 rows; −4.25…0° |
| Injector pulse width | no values | 807/807 rows; 0.77–15.10 ms |
| ATF / turbine / lockup / gear | no values | populated in 804/807 rows |

The most important difference is not the operating range; it is the telemetry surface. The ROM-unidentified session contains the common base signals but no populated IAM/FLKC/injector-pulse-width or TCU/AT channels. The identified-ROM session includes those additional engine and transmission fields. This is consistent with a difference in ROM recognition, parameter selection, session configuration, or logger behavior, but the CSVs alone do not isolate which cause is responsible.

The sampling cadence also differs substantially: approximately 4.5 rows/s in the unidentified-ROM file versus 0.44 rows/s in the identified-ROM file. These are export/log row intervals, not proven ECU polling intervals. Do not infer that the underlying ECU polling became ten times slower without transport logs.

## Separate MT vehicle: ROM `52421A4007`

The `3c8b93ab` file is a distinct MT vehicle and must remain separate from the AT vehicle above.

- RPM: 277–5,289; speed: 0–99 km/h.
- Coolant: −17…88 °C; intake air: −14…9 °C.
- MAF: 0.01–123.34 g/s; injector pulse width: 0.77–18.43 ms.
- A/F correction: −12.50…+14.06%; A/F learning: −8.59…+3.91%.
- IAM is populated in all 2,925 rows and remains `1.0`.
- `knock_deg` and `fbkc_deg` are populated in 1,450 rows (both −1.05…0°); `flkc_deg` is populated in all 2,925 rows (−0.75…0°).
- ATF/turbine/lockup/gear fields are empty, consistent with the MT header; this is not a failed TCU read claim.
- `oil_estimated=0` in all populated rows, unlike the two AT sessions.

This adds application-level evidence that SubiDash emits IAM and knock-learning-related channels on ROM `52421A4007`. It complements, but does not replace, the separate real K-Line Learning capture documented in `rom-52421a4007-learning-kline-capture.md`, which contains raw A8/E8 responses for Learning memory blocks. The CSV itself contains no raw Learning-axis/table reads.

## RomRaider and previous protocol evidence cross-reference

### ROM `5242164007`

- The current bundled `app/src/main/assets/romraider_ssm.json` contains 44 exact-ROM `ecuparams` rows for `5242164007`.
- The earlier K-Line protocol report `rom-5242164007-kline-a8-e8-crosswalk-2026-12-26.md` documents 145 length-matched E8 responses from 148 A8 00 requests, 24/29 overlap with the `6202154007` CAN vector, and 10 exact-ROM catalog rows represented in the A8 01 request payload.
- The current CSV with ROM `5242164007` shows values for some corresponding high-level telemetry concepts (for example IAM/FLKC and AT data), but it does not expose raw addresses or prove that any particular one of the 44 extended rows returned a value. The previous A8 01 log had no RX stream response; do not upgrade those request-only matches to response-confirmed on the strength of this CSV.
- The CSV's constant IAM `0.0` and populated FLKC are output observations, not proof that the raw extended definitions E30/E39/E40 or any particular address supplied them.

### ROM `52421A4007`

- The current bundled `romraider_ssm.json` has no exact `52421A4007` `ecuparams` rows. This does **not** mean the ROM has no custom definitions: the separate earlier Learning capture explicitly records a user-imported XML with 43 additions and documents direct K-Line responses for E44–E47 and the three Learning memory blocks.
- The new CSV shows IAM, FBKC, and FLKC output values, consistent with the existence of those application-level channels on this vehicle. It does not identify the addresses or establish that the bundled definitions apply.
- Keep the imported user XML provenance and the bundled asset provenance separate. Do not transfer the 44 `5242164007` extended definitions to `52421A4007`.

## Evidence classification

### CONFIRMED

- Three SubiDash CSV sessions exist with the ROM/gearbox headers and row counts shown above.
- The two `b1d288af` sessions share the same VIN; one is ROM-unidentified and the other identifies `5242164007`.
- All three sessions emit a shared base set of engine telemetry fields.
- The identified `5242164007` AT session emits IAM, FLKC, injector pulse width, and multiple AT/TCU-facing columns.
- The `52421A4007` MT session emits IAM, knock/FBKC, and FLKC columns with values.
- These CSVs do not contain raw A8/E8 or CAN/K-Line frame records.

### INFERRED

- The difference between the same-VIN AT sessions likely reflects a difference in recognized parameter set, session configuration, or logging behavior; the available files do not identify the exact cause.
- The common field set suggests a useful shared application-level telemetry surface across these ROMs, suitable for further cross-vehicle validation.

### UNKNOWN

- Exact ROM identity of the first `b1d288af` session.
- Whether the first session's missing IAM/FLKC/AT fields were not polled, unsupported, filtered, or simply omitted by the exporter.
- Exact SSM addresses and formulas behind each CSV column.
- Whether the observed `5242164007` IAM/FLKC values came from standard A8 00 data, extended A8 01 RAM reads, cached values, or derived logic.
- ECU polling cadence; CSV row cadence is not a substitute for transport timestamps.

## Integration decision

**Do not change production polling from these CSVs alone.** Preserve the existing polling set and the ROM-specific catalog boundaries. Use the files as cross-session/application-output evidence, not as raw protocol proof. The next high-value capture would pair a diagnostic log with a CSV from the same session, especially for the ROM-unidentified AT session, or capture an actual A8 01 response on `5242164007`.

