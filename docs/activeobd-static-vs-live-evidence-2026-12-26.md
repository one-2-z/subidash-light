# ActiveOBD static applicability vs real SubiDash captures — 2026-12-26

**Status:** cross-evidence synthesis; no production polling or decoder changes.

## Executive conclusion

The real captures materially corroborate the static ActiveOBD analysis. They are not merely anecdotal: across three ROMs and both CAN and K-Line, the logs show repeated A8/E8 activity, substantial overlap in the requested address set, and direct values for several addresses that also exist in the recovered ActiveOBD SSM2 catalog. The strongest result is the agreement around the ordinary SSM2 address set and the explicit negative capability evidence for `0x22`, `0x30`, and `0x3C`.

This is enough to treat the overlapping addresses as evidence-backed candidates and, where a target-ROM response is present, as transport-confirmed for that ROM/session. It is **not** enough to declare all 164 ActiveOBD descriptors universally applicable, nor to claim that the recovered B70 `+0x4B` predicate has been reconstructed end-to-end. The static predicate's exact bitset source/semantics and its join to the physical requests remain unresolved.

## 1. What the static analysis predicts

The recovered ActiveOBD 3.8.6 SSM2 catalogue contains 164 descriptors. Static comparison with RomRaider finds:

- all 164 `ecuReg` values have a global standard-parameter address candidate;
- 146 are exact start-address matches and 18 are component-byte overlaps;
- 161/167 candidate pairs have algebraically matching formula strings;
- 164 candidate rows have a matching capability byte/bit coordinate under `ActiveOBD.bytenr + 7 = RomRaider.b` and `ActiveOBD.bitnr - 1 = RomRaider.cb`; two descriptor records lack an exact selector pair;
- on the two ROM snapshots actually evaluated (`6202154007` and `52421A4007`), the mapped selector state is identical: 44 true and 118 false among 162 comparable descriptors.

These are structural/catalogue results. The coordinate correspondence is strong, but it does not prove that ActiveOBD's private `PIDFlags` arrays are populated from the same raw AA capability bytes. Nor does it prove that the static B70 `+0x4B` bitset is that same selector set.

Separately, the B70 `+0x4B` reverse-engineering result has a confirmed branch polarity: a set bit rejects a key; a clear bit appends the key to the list. The exact C59 bitset selected for each descriptor and the semantic meaning/provenance of that bit are still unknown. Do not silently equate this predicate with RomRaider's capability filter.

## 2. Direct comparison with real request/response logs

### ROM `6202154007`: real ELM/HCI A8/E8 samples

The real-car HCI/SPP transcript contains 2,990 serialized A8 requests and 2,990 terminal responses. Twenty positive `(header, address)` keys were isolated; 14 directly match ActiveOBD SSM2 `ecuReg` values after zero-extension (13 under `7E0`, one under `7E1`).

Examples with direct address and raw-value evidence:

| Address | ActiveOBD descriptor | Real capture | Static/RomRaider comparison |
|---|---|---|---|
| `08` | Coolant Temperature | 226 samples, `57..68` | P2, exact address, `raw-40` |
| `0A` | A/F Learning #1 | 359 samples, `92` | P4, exact address, same arithmetic |
| `11` | Ignition Timing | 191 samples, `9B..AB` | P10, exact address, same arithmetic |
| `12` | Intake Air Temperature | one sample, `3B` | P11, exact address, `raw-40` |
| `14` | Mass Air Flow | one sample, `F8` | P12 starts at `13`, so this is only a component-byte overlap; no complete MAF value inferred |
| `29` | Accelerator Pedal Travel | one sample, `00` | P30, exact address, same arithmetic |
| `3A` | Alternator Duty | one sample, `00` | P46, exact address, identity conversion |
| `F9` | IAM | 48 samples, `10` | P90 is the selector-compatible candidate; `/16` gives 1.0 |
| `113` | Oil Temperature | 227 samples, `52..62` | P122, exact address, `raw-40` |
| `199` | FLKC | 390 samples, `80` | P91, exact address; ActiveOBD `(raw-128)/4` and RomRaider `raw*0.25-32` are algebraically equivalent |

This is direct real-traffic corroboration of the ActiveOBD address catalogue for these keys. It also validates the raw values and the consistency of the candidate arithmetic. It does **not** prove that ActiveOBD's descriptor formula is the code actually applied after its raw E8 integer fold; static tracing still stops before that post-processing join.

The same capture has two dashboard/catalog correlations on `7E1` (`4D` AWD duty and `56` ATF temperature), but neither is a direct SSM2 `ecuReg` join. The `7E1` module role remains unknown; do not label it TCU solely from those correlations.

### ROM `6202154007`: SubiDash CAN 29-address batch

The separate SubiDash CAN trace records one reassembled A8 00 request containing 29 addresses and a length-matched E8 response containing 29 data bytes. Cross-referencing the recovered ActiveOBD descriptor inventory finds 21 distinct addresses in that batch that also have ActiveOBD SSM2 descriptors.

For that 29-address vector, the static candidate export contains **26 candidate rows covering 25 distinct ActiveOBD descriptor addresses**. The duplicate is `F9`: P90 has the matching selector, while P153 is an alternative candidate with a selector mismatch. Of the 25 distinct descriptor addresses, 22 have a true mapped selector state and three are false:

- true: `08`, `09`, `0A`, `0D`, `0F`, `10`, `11`, `12`, `14`, `1C`, `20`, `23`, `24`, `28`, `29`, `3A`, `46`, `F9` (via P90), `113`, `199`, `FA`, `10D`;
- false: `22`, `30`, `3C`.

`0F` and `14` are component-byte overlaps with two-byte RomRaider definitions (`P8` at `0E` and `P12` at `13` respectively); they are address-catalogue correlations, not proof that ActiveOBD requests the same multi-byte response layout as RomRaider.

The log itself explicitly says `not supported by this ECU, ignored: 22 30 3C`. This independently agrees with the three false capability states in the static/RomRaider comparison. Importantly, those addresses still occur inside a successfully sized batch response. Therefore a successful batch E8 is **not** proof that every returned position is a supported sensor. Capability filtering and per-definition eligibility matter.

### ROM `5242164007`: real K-Line A8 00 routine batches

The K-Line log contains 148 standard A8 00 requests: 39/39 ECU responses and 106/109 TCU responses were length-matched. The routine ECU polling batch contains 23 addresses, then the same 23 plus `0x10D` (24 addresses); every one of those repeated ECU batches received a correctly sized E8 response.

Comparing this routine batch with the `6202154007` 29-address CAN vector gives **24/29 shared addresses**. That is meaningful cross-ROM, cross-transport evidence that the ordinary address batch is reused beyond one vehicle and one bus. The 24 shared addresses also cover the same ordinary telemetry region represented in the static ActiveOBD/RomRaider crosswalk.

The K-Line log independently reports `22`, `30`, and `3C` as unsupported/ignored, despite their presence in the batch. This repeats the negative result seen on `6202154007`: transport-level response length and per-address capability are different questions. The 524216 log's own seven-byte init vector is not the same 96-byte AA capability snapshot used by the offline static comparison, so do not claim a full bit-for-bit cross-check for this ROM.

The same `5242164007` log sends an A8 01 stream request containing 22 high-memory bytes that overlap eight distinct ranges in the current exact-ROM RomRaider catalogue. There is no RX stream response. These are **request/catalog matches only**, not successful reads. Its separate CSV shows IAM/FLKC/AT values, but those sampled outputs cannot be assigned to any one of those A8 01 ranges without a paired raw response.

### ROM `52421A4007`: real K-Line Learning capture and CSV

The real K-Line Learning capture directly reads P90 at `0x00F9`; the ECU returns raw `0x10`, and the application reports IAM `1.00`. The recovered ActiveOBD SSM2 catalogue independently has IAM at `0xF9` with `/16`; the RomRaider P90 candidate has the same address and arithmetic and the matching selector. The separate CSV from this ROM also contains IAM `1.0` in every row.

This is strong, independent same-address/same-value corroboration for IAM on `52421A4007`. It validates the target-ROM read and application interpretation in that capture. It still does not prove that ActiveOBD's own request was generated by the same descriptor or that its formula field is the executed decoder.

The same K-Line capture directly reads Learning axis blocks and FLKC sparse-table ranges. Those are ROM-specific high-memory reads supplied by the user-imported definitions, not addresses in the recovered 164-row ActiveOBD standard SSM2 descriptor catalogue. Keep them as a separate Learning/RAM evidence family; do not force them into the standard SSM2 crosswalk.

## 3. What the CSV telemetry adds — and what it cannot add

The three real CSV sessions (ROM unidentified AT, `5242164007` AT, and `52421A4007` MT) all contain a common set of 26 populated base telemetry columns. The identified `5242164007` AT session additionally contains IAM, FLKC, injector pulse width and AT/TCU-facing fields; the `52421A4007` MT session contains IAM, knock/FBKC and FLKC fields.

This establishes that SubiDash produces a broad and partly shared application-level telemetry surface across these sessions. It is useful corroboration that the relevant signals exist in the app's output on those vehicles. However, the CSVs contain no raw A8/E8 transactions, so they cannot identify the exact source address, endpoint, formula, capability bit, or whether a value came from A8 00, A8 01, a cache, or derived logic. The first AT session has no ROM identity in its header and must not be counted as an independent ROM validation.

## 4. Combined evidence assessment

| Claim | Assessment after static + real-log comparison |
|---|---|
| ActiveOBD's ordinary SSM2 address catalogue corresponds to real Subaru A8 traffic | **Strongly corroborated** for the directly joined keys; 14 exact positive capture joins plus the cross-ROM routine-batch overlap |
| Ordinary A8 address batches are reusable across ROMs/transports | **Strongly corroborated** for the 24/29 overlap between `6202154007` CAN and `5242164007` K-Line |
| Capability filtering must be applied per definition, not inferred from batch success | **Directly corroborated** by the same `22/30/3C` negative set on both ROMs and successful length-matched batch responses containing those positions |
| IAM `0xF9` is a real, readable parameter on `52421A4007` | **Directly confirmed** by K-Line request/response, app IAM result, matching ActiveOBD descriptor and CSV output |
| All 164 ActiveOBD descriptors are applicable to all these ROMs | **Not established**; static candidates and two capability snapshots do not prove universal physical support |
| B70 `+0x4B` exactly implements the RomRaider/AA capability selector | **Not established**; branch polarity is known, exact bitset source and semantics are not |
| ActiveOBD executes every descriptor's `formula` after E8 decoding | **Not established**; raw parser/fold is recovered, downstream formula consumer is not |
| A8 01 high-memory catalog matches returned values on `5242164007` | **Not established**; transmit payload exists, response is absent |

## 5. Practical decision for SubiDash

1. Treat direct raw request/response matches as `LIVE_CAPTURE` evidence scoped to the recorded ROM, endpoint and session.
2. Treat repeated address overlap across `6202154007` CAN and `5242164007` K-Line as cross-ROM/cross-transport corroboration for the ordinary batch set. It is substantially stronger than a static-only candidate.
3. Keep `22`, `30`, and `3C` excluded when the target ROM's capability evidence says unsupported, even if they appear in a batch that receives a length-matched E8 response.
4. Treat `F9`/IAM on `52421A4007` as a confirmed target-ROM read with corroborated semantics; do not transfer that conclusion to every other descriptor or ROM without equivalent evidence.
5. Keep A8 01 high-memory definitions and Learning axes in their own ROM-scoped evidence family until a matching response and semantic cross-check exist.
6. Do not expand production polling to all 164 ActiveOBD descriptors. The evidence supports a selective, capability-aware candidate process—not bulk adoption.

No production code or polling set was changed during this comparison. The detailed source reports remain the per-capture records: `activeobd-ssm2-crosswalk.md`, `rom-5242164007-kline-a8-e8-crosswalk-2026-12-26.md`, `telemetry-cross-vehicle-comparison-2026-12-26.md`, and `rom-52421a4007-learning-kline-capture.md`.
