# ROM 52421A4007 — ELM327/CAN transcript replay fixture

## Source provenance

- Original user log: `D:\Progects\SubiDash Light logs-20261215T144820Z-1-001\SubiDash Light logs\5ML8A9TR\log-2026-12-05_16-25-35-3c8b93ab.txt.gz`.
- SHA-256: `4D3EC585BCC153433E59EB2939B718531D2415E881BF183ADBA30FF9AA6316D8`.
- The decompressed source contains the ELM initialization exchange at lines 24–46, `AA` identity/capability response at lines 47–50, and the first A8 sample at lines 51–154.
- Source line 50 parses the `AA` response as SSM `A21002`, ROM `52421A4007`; the captured adapter setup includes `ATSP6`, `ATSH7E0`, and `ATCRA7E8` at lines 37–46.
- The log records a user ECUFlash axes file `E2TB102L 2007 EDM Legacy MT.xml` for `52521A4007` at line 49. This definition provenance is separate from the live ROM identity and does not validate calibration semantics for `52421A4007`.

## Replay fixture

`app/src/test/resources/elm/52421A4007-can-2026-12-05.tsv` preserves the first observed response for each of 40 ELM commands: 11 adapter setup commands, one `AA` request, and 28 single-address `A8` requests. A comparison against the first source-log response for each command found 40 rows and zero mismatches. Later reads of some of the same addresses differ in the source session; the fixture intentionally keeps only the first pass rather than treating values as fixed defaults.

`ElmCapturedTranscriptTest` feeds these exact captured strings through the production `Elm327`, `ElmCanTransport`, and `SsmClient` code. It asserts the parsed ROM/SSM identity, the first seven capability bytes, the 28-value A8 result, and that the production path emitted `AA` and the expected number of A8 requests. The replay adapter is a test double; this is a parser/transport regression test, not a live ECU test or a new vehicle capture.

The ELM wake-up blank line is not present in the source log and is deliberately left unanswered by the replay adapter. The test does not infer calibration meaning from the A8 values, establish a general Subaru address map, or transfer any data to `6202154007`.

## Raw capture boundaries

- `AA`: TX/RX source lines 47–48; ECU init summary line 50.
- ELM adapter setup: source lines 24–46.
- First A8 sample: source lines 51–154; each command and response is logged as a separate `>>` / `<<` pair.
- The fixture stores ELM text responses (including indexed `AA` formatting), not reconstructed raw CAN arbitration frames.
