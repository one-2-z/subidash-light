# ROM 52421A4007 — Learning K-Line capture

## Provenance

- Source: the user's SubiDash Light log archive, compressed log `log-2026-12-12_15-10-07-3c8b93ab.txt.gz` (the original log is outside this repository and was not modified). SHA-256: `14FA9191ED317A2B8F7F1574D127EC03F918C4476C1DC53C2B2663B31026DB2D`; decompressed source contains 3,442 lines.
- Capture window: 2026-12-12, approximately 20:07:55–20:08:03 local log time.
- Adapter/session: Tactrix OpenPort 2.0, K-Line.
- Raw ECU init identifies SSM `A21002` and ROM `52421A4007` (`52 42 1A 40 07`).
- The same log records a preceding CAN attempt for this ROM where app summaries report no data for the three Learning axis blocks and the A0 fallback; the specific CAN Learning requests/responses for `0x0C6818`, `0x0CB5A4` and `0x0CB588` are not preserved in this gzip. This does not mean CAN was wholly inactive: CAN init succeeded and unrelated polling A8 reads returned data (source lines 2676–2795). The final CAN A8 request appears as two identical textual `CAN TX` records: source lines 3348 (timestamp 20:07:55.787) and 2829 (timestamp 20:07:57.291; file line order is not timestamp order). Only line 3348 has adjacent adapter submit/completion records (`att5`/`ata`, lines 3350–3353); line 2829 follows the logged CAN timeout and has no separate adapter submission record shown. Neither occurrence has a corresponding ECU CAN RX frame. The app then switches to K-Line and completes Learning.

This is a real app/adapter/ECU capture, not a synthetic test fixture. It proves this captured session only; it does not establish another ROM's behavior or a universal Subaru address map.

## Runtime definitions loaded

The log records these user-provided definitions (source gzip lines 37–38):

```text
E2TB102L 2007 EDM Legacy MT-52421A4007.bin: ECUFlash axes for 52421A4007
test-52421A4007-from-52521A4007.xml: added 43, replaced 0, same 0
RomRaider: 140 parameters for ECU ROM 52421A4007
```

The XML filename indicates that its source definitions were adapted from `52521A4007`. The original ECUFlash BIN and imported XML are not present in the available archive/repository, so their full contents, scaling and semantics cannot be independently re-audited. The app's `LearnedValues.kt:208-212` gives exact-ROM user ECUFlash axes precedence over the bundled `learning_axes.json` fallback; because the log explicitly reports the user ECUFlash axes as loaded, the bundled entry is not evidence of which bytes supplied this session's axes. The live responses below independently validate that the four E44–E47 address groups returned data on `52421A4007`; they do **not** validate the other 39 added parameters or transfer their semantics to this ROM.

## Raw K-Line reads

The following OpenPort SSM frames are copied from the capture. `TX` and `RX` are adapter-log directions, not CAN arbitration IDs.

### Four E44–E47 groups

```text
TX 80 10 F0 0E A8 00 FF 2B 64 FF 2B 65 FF 2B 66 FF 2B 67 74
RX 80 F0 10 05 E8 BD 27 ED E8 26

TX 80 10 F0 0E A8 00 FF 2B 6C FF 2B 6D FF 2B 6E FF 2B 6F 94
RX 80 F0 10 05 E8 00 00 00 00 6D

TX 80 10 F0 0E A8 00 FF 2B 74 FF 2B 75 FF 2B 76 FF 2B 77 B4
RX 80 F0 10 05 E8 3B 44 9B A5 2C

TX 80 10 F0 0E A8 00 FF 2B 7C FF 2B 7D FF 2B 7E FF 2B 7F D4
RX 80 F0 10 05 E8 3C 23 D7 07 AA
```

Source gzip transaction pairs: E44 TX/RX lines 3372/3375; E45 3377/3380; E46 3382/3385; E47 3387/3390. Each TX is followed by its adapter `att3` submit and `aro` completion record before the combined raw `RX` line and corresponding `learning: ... answered` summary. These are four observed four-byte responses for the logged E44, E45, E46 and E47 groups. The capture validates that these address groups respond on this ROM; it does not by itself prove every semantic label in the imported XML.

### P90 IAM read; E31 is only a loaded definition

The Learning sequence checks P90 first. Its K-Line read is present in the raw log and answered:

```text
TX 80 10 F0 05 A8 00 00 00 F9 26
RX 10 F0 02 A8 00 2A 80 10 F0 05 A8 00 00 00 F9 26 80 F0 10 02 E8 10 7A
```

Source gzip transaction lines: TX 3367, adapter submit/completion 3368–3369, RX 3370, Learning result 3371. The response data byte `10` is the observed P90 value used for IAM `1.00`. `E31 yes` in the Learning-start line means an E31 definition is available; `LearnedValues.read` tries P90 first and uses E31 only as fallback (`LearnedValues.kt:428-435`). Since P90 answered, no live E31 request to `0xFF2BFC` appears in this capture.

### Three learning-memory blocks

The log sends A8 reads for consecutive byte ranges beginning at `0C6818`, `0CB5A4` and `0CB588`. The captured response payloads are:

```text
0C6818 (32 bytes):
40 90 00 00 41 20 00 00 41 B0 00 00 42 70 00 00
C2 20 00 00 C1 F0 00 00 00 00 00 00 00 00 00 00

0CB5A4 (32 bytes):
44 A2 80 00 44 E1 00 00 45 16 00 00 45 2F 00 00
45 48 00 00 45 61 00 00 45 89 80 00 C0 E0 00 00

0CB588 (32 bytes):
3F 2E 14 7A 3F 59 99 99 3F 80 00 00 3F 99 99 99
3F C0 00 00 3F D9 99 99 3F F3 33 33 44 A2 80 00 5E
```

Source gzip transaction pairs: `0x0C6818` TX/RX lines 3392/3395; `0x0CB5A4` 3396/3399; `0x0CB588` 3400/3403. Each request has a matching adapter `att3` submit/`aro` completion and a combined raw `RX` record containing the echoed request plus `E8 21` and 32 response bytes. All three reads received data in this K-Line attempt.

### FLKC sparse-table reads

The same session then performs four sparse A8 reads, each requesting 64 addresses. Raw log line references are TX/RX `3404/3407`, `3408/3411`, `3412/3415`, and `3416/3419` in the source gzip; each has a corresponding adapter `att3` submit and `aro` completion between the TX and RX lines. The requested address ranges span `FF2C10..FF2C8B`, `FF2C90..FF2D0B`, `FF2D10..FF2D8B`, and `FF2D90..FF2E0B`; each response is `E8 41` followed by 64 zero bytes. The app reports an 8-wide by 8-row FLKC table with minimum `0.00`.

The exact table base source is unresolved: the code can use E173 or fall back to E31+`0x14` (`LearnedValues.kt:514-523`), but this log does not establish which definition supplied it.

## Observed application result

The same log records:

```text
20:08:03.593 learning: done 52421A4007 in 3798 ms:
IAM 1.00, A/F 1 bank(s), af 4.50-60.00 (4),
rpm 1300.00-4400.00 (7), load 0.68-1.90 (7),
FLKC 8 wide, 8 rows, min 0.00
```

This proves the application completed and interpreted the captured K-Line reads for this session. It is not evidence that CAN can read the same blocks: the preceding CAN app summaries report `A8 gave nothing` for the three axis ranges and no A0 blocks, but the raw CAN requests/responses for those ranges are absent from the archive. The final CAN attempt is preserved as two identical textual `CAN TX 7E0 05 A8 00 00 00 F9 00 00` records (source lines 3348 and 2829). Only line 3348 has the adjacent adapter submit/completion sequence at lines 3350–3353; line 2829 follows `CAN timeout` and has no separate adapter submission record shown. No ECU RX frame corresponds to either occurrence before the app switches to K-Line. These log entries do not establish two distinct ECU requests and do not constitute a positive CAN read.

## Explicit unknowns and ROM boundaries

- The log reports `E31 yes` as definition availability, but P90 answered and E31 is a fallback; no raw transaction reading `0xFF2BFC` was found. Do not claim `0xFF2BFC` is live-validated by this capture.
- The four E44–E47 groups are live-validated as responding addresses; their full cross-ROM semantics and the remaining imported XML definitions are not.
- The runtime log's imported XML came from a `52521A4007`-named definition file. Only the groups shown above have direct target-ROM response evidence here.
- `52421A4007` and `6202154007` retain separate exact-ROM learning-axis entries (`E2TB102L` and `E2SB001K` respectively). No `6202154007` values are transferred by this capture.
- The K-Line A8 block at `0x0C6818` contains four rising AF thresholds (4.5, 10, 22, 60). The historical 52421 CAN `FIXED` fallback and generated manual axis entry contained only three; the current source now carries all four for `52421A4007` in both the generator and CAN fallback. The separate `6202154007` fallback remains unchanged at three thresholds; this capture does not justify transferring the fourth limit to that ROM.
- The bundled ECU identity database has no exact `52421A4007` entry. The generic ROM-byte engine heuristic is not proof of a particular vehicle model/year or ECU part number.
- No CAN arbitration ID, CVT/TCU identity, or other module association is established by this K-Line capture.
