# Diagnostic evidence matrix

This document separates observations from interpretation. `CONFIRMED` always names the scope of the evidence; it does not mean a value or address is universally valid for Subaru ECUs.

## Evidence classes

- **CONFIRMED — live capture:** bytes or application events recorded in a user-supplied vehicle/adapter log. This confirms what the log records for that session; it is not a repeatability study.
- **CONFIRMED — replay/test:** deterministic behavior verified by a test using recorded input. It confirms the tested software path, not a live vehicle transaction.
- **INFERRED:** interpretation derived from bytes, definitions, source code, or neighboring ROMs without direct semantic validation on the target ECU.
- **UNKNOWN:** evidence is absent, incomplete, or insufficient to decide.

## Source artifacts and integrity

| Artifact | Location / identity | Integrity and scope |
|---|---|---|
| Dec 12 OpenPort log | `D:\Progects\SubiDash Light logs-20261215T144820Z-1-001\SubiDash Light logs\5ML8A9TR\log-2026-12-12_15-10-07-3c8b93ab.txt.gz` | SHA-256 `14FA9191ED317A2B8F7F1574D127EC03F918C4476C1DC53C2B2663B31026DB2D`; independently checked against the capture note; 3,442 decompressed lines. The archive is outside this repository and was not modified. |
| Dec 5 ELM log | `D:\Progects\SubiDash Light logs-20261215T144820Z-1-001\SubiDash Light logs\5ML8A9TR\log-2026-12-05_16-25-35-3c8b93ab.txt.gz` | SHA-256 `4D3EC585BCC153433E59EB2939B718531D2415E881BF183ADBA30FF9AA6316D8`; independently checked; 610 decompressed lines. The 40-row fixture matches the first source response for each command, 40/40, with no mismatches. |
| Imported XML / ECUFlash BIN used in the Dec 12 session | `test-52421A4007-from-52521A4007.xml` and `E2TB102L 2007 EDM Legacy MT-52421A4007.bin` as named in the log | **UNKNOWN / unavailable for independent content audit.** The log records them as loaded, but the original files were not found in the supplied log archive or project workspace. The filename/source ROM is not proof that all definitions are valid for the target ROM. |

The source archives are user-provided records. Hash verification establishes that the files inspected match the hashes recorded in the capture notes; it does not independently certify the physical setup or vehicle identity beyond what the logs themselves record.

## Claim matrix — ROM 52421A4007

| Claim | Classification | What the evidence actually establishes | Boundary / remaining question |
|---|---|---|---|
| SSM identity `A21002`, ROM `52421A4007` | **CONFIRMED — live capture** | Dec 12 K-Line init and Dec 5 ELM `AA` response both record this identity. | Does not identify exact vehicle model/year or prove every calibration definition. |
| Dec 12 session used OpenPort 2.0 and switched from CAN attempt to K-Line Learning | **CONFIRMED — live capture** | The log records adapter/session labels, CAN activity, then K-Line requests and completed Learning. | A log is evidence of the recorded session, not an independent physical inspection. |
| P90 at `0x00F9` returned byte `0x10` | **CONFIRMED — live capture** | K-Line request/response and `learning: P90 ... answered` are adjacent in the source log. | The IAM `1.00` is the application's interpretation of that byte using its conversion logic. |
| E44–E47 address groups returned four-byte payloads | **CONFIRMED — live capture** | Four K-Line request/response pairs and corresponding `answered` summaries are present. | Response existence is confirmed; semantic labels and cross-ROM meaning are not thereby proven. |
| Learning memory blocks at `0x0C6818`, `0x0CB5A4`, `0x0CB588` returned 32 bytes each | **CONFIRMED — live capture** | Each request has adapter submit/completion and a raw K-Line response payload. | Interpreting them as AF/RPM/Load axes depends on definitions and decoding. |
| AF axis values are `4.5, 10, 22, 60`; RPM and load axes have seven rising values | **CONFIRMED — bytes; INFERRED — semantics** | The captured payloads decode to the documented numeric sequences; the application reports the resulting ranges. | The target ROM's original XML/BIN definitions are unavailable for independent calibration audit. Do not treat numeric plausibility as proof of labels/scaling. |
| Four sparse FLKC reads returned 64 zero bytes each | **CONFIRMED — live capture** | Four K-Line responses contain 64 zero bytes and the app reports an 8×8 table with minimum 0.00. | The table's exact base source (E173 vs E31+`0x14`) is **UNKNOWN** from this log; semantic interpretation as FLKC relies on application definitions. |
| E31 at `0xFF2BFC` was read successfully | **UNKNOWN / not observed** | `E31 yes` in the start line means a definition was available. The sequence reads P90 first, which answered. | No E31 request/response is present in this capture. |
| CAN init and unrelated polling reads worked | **CONFIRMED — live capture** | CAN init identifies the same ROM, and unrelated polling A8 reads have ECU responses in source lines 2676–2795. | This confirms CAN traffic for those operations only; it does not prove Learning RAM-block access. |
| CAN read of the same Learning blocks succeeded | **UNKNOWN / not demonstrated** | The app reports no useful CAN data for the three Learning axis blocks; their specific CAN Learning requests/responses are not preserved. The final logged CAN A8 attempt has no ECU RX response. | Do not generalize this to total CAN failure, and do not claim a successful Learning CAN read or a definitive ECU refusal. |
| Two distinct final CAN A8 ECU requests occurred | **UNKNOWN / not demonstrated** | Two identical textual `CAN TX` records are present, but only one has the adjacent adapter submit/completion sequence and neither has ECU RX. | The duplicate text does not prove two distinct physical transmissions. |
| All 43 imported definitions are valid on ROM 52421A4007 | **UNKNOWN** | The log says the XML added 43 definitions; the capture directly exercises only a subset of addresses. | Original XML is unavailable. Four E44–E47 groups responding does not validate the remaining definitions or their scaling. |
| Definitions adapted from ROM 52521A4007 are valid on ROM 52421A4007 or 6202154007 | **UNKNOWN; must not be assumed** | Only the source filename and loaded-definition count are recorded. | No blanket cross-ROM transfer is justified. Each address, scaling, and semantic role needs target-ROM evidence or explicit scoped provenance. |

## Claim matrix — Dec 5 ELM/CAN replay

| Claim | Classification | What the evidence actually establishes | Boundary |
|---|---|---|---|
| Fixture reproduces the first captured response for each of 40 ELM commands | **CONFIRMED — source comparison** | Independent comparison against the original gzip gives 40 rows, 40 unique commands, 0 mismatches, 0 missing commands. | Later repeated reads may differ; fixture intentionally preserves only the first pass. |
| Production ELM/SSM parsing handles the captured `AA` identity and 28 A8 values | **CONFIRMED — replay/test** | `ElmCapturedTranscriptTest` checks SSM/ROM identity, first seven capability bytes, ordered 28-byte A8 result, presence of `AA`, and A8 request count. | It uses a canned test adapter; it does not exercise Bluetooth, a physical ELM, CAN wiring, or a live ECU. It does not assert all capability bytes or raw CAN frames. |
| The Dec 5 capture proves calibration meaning or a general Subaru address map | **UNKNOWN / not established** | It records ELM text responses and parsed bytes. | No units, sensor labels, calibration semantics, live repeatability, or cross-ROM validity follows from parser replay. |

## Implementation evidence is a separate category

Source code and JVM tests can confirm application behavior such as ROM filtering, selection precedence, parser behavior, or cache invalidation. They cannot prove that a physical ECU supports an address or that returned bytes have the intended meaning. Keep these claims explicitly labelled as **application/test evidence**, not live ECU evidence.

## Required evidence before stronger claims

1. Recover the exact imported XML and ECUFlash BIN used in the Dec 12 session; record their hashes and inspect all 43 definitions, including addresses, scaling, formulas, and dependencies.
2. For a CAN-support claim, obtain a capture that preserves each raw request, adapter submission/completion, and corresponding ECU response (or a clearly classified negative outcome) for the same target ROM and addresses.
3. For cross-ROM reuse, obtain independent target-ROM evidence or keep the definition explicitly ROM-scoped and marked inferred/unknown until validated.
4. For semantic confirmation, correlate raw bytes with the exact definition/calibration source and, where practical, an independently observable ECU value or controlled change.
