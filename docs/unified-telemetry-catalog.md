# Unified Telemetry Catalog — migration contract

**Status:** first RomRaider Watch selection/address-resolution consumer is catalog-backed; ActiveOBD metadata and scheduler migration remain disabled
**Working branch:** `subidash-light-upgrade`
**Baseline:** `de603222cc9652c380522e80d6ee660883cd4867`
**Scope:** SubiDash Light; ActiveOBD 3.8.6 is a researched behavioral reference, not a source-code dependency.

## 1. Goal

Create one explainable catalog boundary for telemetry definitions while keeping three concerns separate:

1. **Definition source:** where a name, address, storage layout, formula or runtime strategy came from.
2. **Evidence:** what is actually confirmed about that definition, and in what scope (source artifact, replay, live capture, or application test).
3. **Runtime eligibility:** whether the currently connected endpoint/ROM/capabilities and transport may read it now.

The catalog must not turn a known source into an assertion that a physical ECU supports the address. One parameter may have confirmed response bytes, inferred scaling and unknown cross-ROM applicability. These are separate claims, not one confidence bit.

## 2. Existing sources and ownership

| Source | Owns | Must not replace |
|---|---|---|
| `EcuParams` | Legacy standard ECU SSM byte-address poll set and its fixed decoder | ROM-specific logger definitions |
| `TcuParams` | Transmission endpoint addresses, capability selection and TCU decoding | ECU address namespace or ECU capability state |
| RomRaider v370 base | Standard/switch definitions, extended ROM RAM definitions, raw layouts, conversions and dependencies | Live ECU identity/capability negotiation |
| User RomRaider XML | User overrides/additions, global or explicit ROM scope | Existing definitions outside its declared scope |
| Custom ECU RAM parameters | User-defined ECU RAM/formula definitions, including explicit ROM scope | TCU definitions |
| OBDb signal sets | Mode 21/22 CAN request/response definitions | Subaru SSM2 A8 reads |
| ActiveOBD 3.8.6 research | Versioned runtime/architecture observations and static metadata where recoverable | RomRaider ROM-specific addresses or undocumented wire semantics |

Current bundled `romraider_ssm.json` inventory: 245 standard parameters, 172 switches, 212 ECU-parameter templates, 615 ROM keys and 30,856 per-ROM extended rows. This is a source-data inventory, not the number of parameters polled in one session.

The fixed legacy ECU poll list is 23 addresses, with two optional fuel-sensor addresses gated by capabilities. Separately, the ROM-specific RomRaider availability catalogue can contain around 140 definitions for a particular ROM/session; that is not the number read on every poll cycle. The active Watch set is only the selected IDs in `Repo.settings.watchIds` plus internal guard IDs, with formula dependencies added. Reproducing an exact ~140-definition catalogue requires the matching live init/capabilities, logger profile, imported user XML and custom definitions; reproducing the actively polled subset also requires the matching watch preferences.

## 3. Endpoint and identity rules

- ECU and TCU are separate namespaces, address spaces, capability records, watch instances and value caches.
- RomRaider target `1` is ECU; target `2` is TCU; target `3` is shared metadata but is read from the engine ECU in the current implementation. Keep that behavior until separately validated.
- Every resolved endpoint catalogue is tied to that endpoint's live ROM ID and SSM ID. A TCU catalogue must not borrow ECU identity.
- ROM-scoped XML and custom definitions retain their existing precedence. Legacy/global definitions remain global only because their original source did not record a ROM; do not silently assign them to a guessed ROM.
- Sibling-ROM extended definitions remain an explicitly labelled inference. Exact ROM definitions always win.
- Formula dependencies resolve only within the same endpoint's current-ROM catalogue. Never satisfy an ECU formula from a TCU parameter with the same ID, or vice versa.

## 4. Evidence vocabulary

Use the repository's established labels:

- **CONFIRMED:** name the scope. A static binary string confirms that string is in that binary; a replay confirms the tested software path; a live capture confirms the bytes recorded for that session. None alone proves universal support or semantic correctness.
- **INFERRED:** interpretation from source definitions, neighboring ROMs, string proximity, or incomplete reverse engineering.
- **UNKNOWN:** evidence is absent or insufficient.

Record evidence modality and reference separately: `LIVE_CAPTURE`, `REPLAY_TEST`, `APPLICATION_TEST`, `SOURCE_DEFINITION`, `STATIC_BINARY`, or `UNKNOWN`. For vehicle evidence also retain ROM ID, SSM ID, transport, adapter/session and exact capture line/byte reference when available. See `diagnostic-evidence-matrix.md` for the canonical evidence boundaries.

## 5. ActiveOBD 3.8.6: safe transfer boundary

Research source: recovered `com.activeobd.app`, versionCode 143, Flutter/Dart 3.9.2, and the read-only evidence package under `D:\Progects\REA\rea-work\ReverseAOBD`.

The A8/E8 path is now materially established, with bounded gaps:

- ARM32 analysis ties SSM2 `ecuReg` register keys to an A8 request builder, serializer, positive E8 response validator and raw-byte extractor. A single-key request matches SubiDash's `A8 00` + 24-bit address form (for example `A8 00 00 01 13`). Multi-key serialization stride has not yet been proven equivalent; do not reuse ActiveOBD batching or infer parity with SubiDash's multi-address requests.
- Two real-car HCI/RFCOMM captures contain 2,990 A8 TX commands and 2,990 corresponding RX terminal responses. The capture is ELM ASCII terminal traffic, not raw CAN/ISO-TP. The native Android `OutputStream` writer edge from the analyzed request object remains UNKNOWN.
- The recovered SSM2 metadata payload has 164 records, 164 unique `SSM2.ecuReg` values, and fields `rsize`, `bytenr`, `bitnr`, and `formula`. Fourteen register keys directly match captured positive A8/E8 pairs (13 under header `7E0`, one under `7E1`). This is strong per-key capture evidence, not proof that every descriptor instance follows the same UI→request object path.
- The 164 formula fields contain 37 distinct literal strings. Their text is static evidence only: the parser scan found no formula evaluator, and no ARM32 dataflow connects these fields to the post-processing stage. Preserve exact strings; do not execute them or translate them into `RrExpr`.
- ActiveOBD's E8 parser consumes the selected-list byte count, rejects negative `7F` responses, tolerates extra normalized suffix after the required bytes, then folds unsigned bytes big-endian into an integer. SubiDash instead preserves ordered raw bytes and requires exactly the requested count. This is a stricter local contract, not exact parser parity.
- All 2,990 captured ActiveOBD A8 transactions are single-address. Multi-address serializer stride is UNKNOWN; do not infer that ActiveOBD's list serializer matches SubiDash's 3-byte-per-address batching. ActiveOBD A8 01 behavior is also UNKNOWN. SubiDash A8 01 remains K-Line-only.
- `rsize` participates in upstream range/cache eligibility; it is not the E8 response byte count. The E8 parser consumes the selected request list length. `bytenr`, `bitnr`, and `formula` have not been instruction-by-instruction connected to post-processing. Preserve these fields literally; do not treat them as response width, byte offset, bit mask or executable `RrExpr` yet.
- The global 45-row UI metadata catalog is a separate source from the 164-row SSM2 table. The 86-row SSM4 table is a third source. Do not join any of these by numeric ID; the proposed SSM2↔SSM4 alias crosswalk remains a candidate, not a proven constructor join.
- Two additional captured `7E1` values strongly correlate with AWD clutch duty (`0000004D`) and ATF temperature (`00000056`), but neither has a direct SSM2 `ecuReg` match. The role of header `7E1` is unknown; do not call it TCU based on these correlations.

Capability and non-SSM2 boundaries:

- The proprietary `AA` capability exchange writes C59 identity/version fields (`CapsVer`, `ECUID`, `ECUSYSID`, `TCUID`). It does not write the B70 resolver's numeric `+0x4F` list. The other C59 PID/extended-PID flag arrays are separate; their per-row mapping remains unknown.
- `obdConnectionCaps.json` has a confirmed local read/parse and delete/invalidation path, but no writer/provisioner or field-to-catalog mapping has been found. Do not synthesize it or implement a persistent capability cache from guessed fields.
- A standard `0100` supported-PID exchange appears in the real capture, but a standard PID bitmap parser and a catalog-row mapping were not recovered. `FETCH_MODE1..8` is not a proven Mode 01/PID map.
- The SSM4 provider label is a diagnostic/context label, not proof of an authentication algorithm. SSM4-A authentication remains out of scope until exact invocation, credentials, request grammar and validation are independently established.

Transfer independently implemented behavior only. Keep source facts, wire mapping, endpoint identity, availability and formula semantics as separate evidence claims. Never copy guessed enum values, capability flags, request sizes or authentication bytes.

The detailed ActiveOBD evidence package remains in the separate REA research workspace; this repository records conclusions and references, not a copied proprietary implementation.

## 6. Runtime read path to preserve

SubiDash's current SSM2 path is:

`resolved endpoint definitions → ordered 24-bit addresses → A8 00 request → validated E8 + exact payload length → raw storage decode → formula/dependency evaluation → endpoint-local publication`.

Preserve these constraints:

1. `SsmClient` validates `E8` and exactly one byte per requested A8 address; no partial data is published as a successful sample.
2. A8 01 streaming is a native K-Line capability only. Do not enable it on ELM transports.
3. Keep the existing stream-health fallback and per-ROM stream-off behavior.
4. Preserve multi-address reads where the transport supports them; ELM SSM transports remain one address per request.
5. Preserve `SlowPoll`: moving gauges/alert roles each round, grouped adjacent addresses, four-address slices for the remainder, cached values between slices, and cache clearing after a lost round.
6. Keep the existing ECU base poll selection and TCU cadence. A catalog refactor must prove ordered address parity before changing either.
7. Preserve typed transport outcomes, request serialization, cancellation/session ownership, Learning detours and stale-value invalidation.

## 7. First implementation slice

The initial Kotlin foundation is intentionally additive:

- `TelemetryCatalog.kt` defines endpoint namespaces, source lineage, evidence modality/level and resolved endpoint snapshots.
- `ActiveObdSsm2Catalog.kt` parses the recovered 164-row SSM2 metadata asset. It preserves all source fields verbatim and attaches the 14 capture-backed register/header/sample-range matches.
- A unified snapshot holds the ActiveOBD SSM2 metadata separately from endpoint-resolved `RrParam` entries. No ActiveOBD row is automatically assigned to ECU/TCU, evaluated, selected or polled.
- `candidateDefinitionsForActiveObdSsm2()` performs exact register-address candidate lookup across ECU and TCU definitions, including secondary bytes and duplicate IDs. It preserves all candidates and never infers the ActiveOBD header's endpoint.
- The RomRaider snapshot wraps already-resolved `RrParam` instances. `EcuService.Watch` now builds an endpoint-local snapshot from the exact `RomRaider.available()` result and uses its `watchSelection()` for selected definitions and dependency-address order. This changes the resolver boundary, not the result: the legacy selection path remains as a defensive fallback if an endpoint snapshot cannot be built.
- Existing duplicate base/custom IDs are retained in snapshot order. The catalog selection uses the same ordered filter and `RomRaider.readList()` closure as the legacy Watch resolver; no source precedence or formula semantics are changed. Provenance defaults to `UNKNOWN` because merged `RrParam` rows do not yet retain reliable per-row origin.
- `RomRaiderXml.Merged` exposes the merge's final source filename maps for global definitions, per-ROM extended definitions, and ROM-scoped standard/switch overrides. `EcuDefs.Loaded` now retains the SHA-256 of the exact bytes parsed for each user XML file; the bundled base and CarBerry JSON artifacts are hashed from their packaged bytes. Runtime `Watch` catalog entries receive provenance aligned to the exact resolved `RrParam` row instances, not looked up by ID. The resolver distinguishes bundled v370, user XML, ROM-scoped user XML, sibling-ROM fallback, Custom ECU RAM settings, and CarBerry 4.2. If a source filename is ambiguous or a row cannot be tied to an artifact, its source remains `UNKNOWN`. Source identity does not upgrade vehicle evidence: evidence level remains `UNKNOWN` unless a separate evidence record exists.
- Detailed CSV trip logs append one `# Telemetry provenance: {…}` JSON comment after the existing ROM/VIN/car/gearbox preface and before the unchanged CSV header. The metadata describes the appended extra-parameter columns, including their column index, ECU/TCU scope, endpoint ROM/SSM identity, register byte addresses, source artifact/version/hash and evidence fields. `LogViewer` already filters `# ` comments before parsing; clipped-log export retains the preface comments. Existing measurement column order, header, row values and cadence are unchanged. Built-in aggregate columns are not attributed to one `RrParam` because their values may combine snapshots, guard calculations and derived values; they are not falsely assigned a single definition source.
- The wrapped `RrParam` remains the sole authority for read-address order, byte layout, formula evaluation and conversions in this slice.
- `activeobd_ssm2_catalog_3_8_6.json` is a byte-preserved export from the recovered evidence workspace (SHA-256 recorded in code and asserted by a golden unit test). It is data metadata, not copied ActiveOBD implementation code. The golden test also asserts 37 distinct formula literals. Missing `unitLabel` and an explicitly empty `unitLabel` remain distinct; missing `diesel` remains null.
- `activeobd-ssm2-crosswalk.md` records all 14 direct capture matches against EcuParams/RomRaider plus the separate non-direct `7E1` correlations and the exact unresolved boundaries.
- `RomRaiderXmlTest.runtimeProvenanceTracksExactRowsAcrossEveryRomRaiderOrigin` uses explicitly synthetic resolver fixtures to verify bundled, global user XML, scoped user XML, extended user XML, sibling fallback, CarBerry, custom duplicate-ID and unknown-source attribution. These are source-lineage unit fixtures, not vehicle captures. `UnifiedTelemetryCatalogTest` verifies literal ordered address closure and decode, ECU/TCU namespace isolation, target-3 behavior, duplicate-ID compatibility, per-occurrence provenance, provenance/evidence separation, opaque ActiveOBD metadata import, and byte-for-byte ordered parity between legacy Watch selection and catalog selection for ECU and TCU definitions. `TelemetryCsvMetadataTest` verifies the comment JSON schema, endpoint identities, duplicate IDs, unknown metadata defaults and old-header parsing compatibility.
- `CapturedSsmDecoderComparisonTest` replays captured single-byte values from ROM `6202154007` through the existing `EcuParams` and bundled RomRaider standard decoders. It covers the unambiguous single-byte candidates, keeps the D0/F9 collisions unresolved, treats `7E1/1C` as numeric-only with no endpoint assignment, and deliberately asserts no MAF value without a paired `13+14` sample.
- `ElmCapturedTranscriptTest` now replays the complete captured AA response for ECU ROM `52421A4007` through the production ELM/CAN and `SsmClient.init()` parsers, asserting all 96 capability bytes. With the bundled RomRaider base, no imported user XML/custom definitions and an explicitly selected `stock` logger profile, the captured init resolves to 97 available ECU definitions and a 63-address all-available Watch closure. SHA-256 baselines pin the ordered definition rows (`C0A19F079FA0401103F4EAEB276C01F2100C64A60AF606DCD87C9C113CE842CC`) and ordered address list (`13332AE247917416D935B63F411F70FA15489C6E20C5469112E765A27F75AB22`). The test also compares legacy and catalog selections. This is a reproducible bundled-stock baseline, not the historical ~140-row user-customized session; its missing XML, profile and Watch preferences remain unavailable.
- The same test replays the complete captured AA response for ECU ROM `6202154007` from the 2026-12-21 real-car Samsung S21 HCI/SPP capture, asserting all 96 capability bytes. With the same bundled-only `stock` test profile, it resolves to 139 available ECU definitions and a 191-address all-available Watch closure; ordered definition and address SHA-256 baselines are `C80939C1F391696340004685E7B885D5F103CD7D41FCFBCC9028CEC7A53A9EE7` and `C310CB83B0A07B225FF28EBF44B16B47D43BF6211AF8489E7EE7DAF9D59B43BF`. The exact ELM AA response is preserved separately in `app/src/test/resources/elm/6202154007-aa-2026-12-21.tsv`, with its capture provenance. Selecting every available ID in these golden tests pins the full dependency closure; it is not a claim that the live user selected or polled every address.

The ActiveOBD SSM2 metadata importer is deliberately non-pollable. Fourteen captured register keys have direct A8/E8 evidence; the remainder retain static metadata only until endpoint/availability and post-processing rules are established. The initial single-byte decoder comparison verifies SubiDash's existing decoder outputs on recorded capture inputs; it does not prove ActiveOBD executes its descriptor formulas. Only the existing RomRaider Watch selection/address-resolution boundary is now catalog-backed; ActiveOBD rows do not enter the polling loop.

## 8. Migration gates

1. **Golden baseline:** captured-init ECU baselines are now pinned for `52421A4007` (97 bundled definitions, 63-address all-available dependency closure) and `6202154007` (139 bundled definitions, 191-address all-available dependency closure), both under an explicit `stock` test profile with no user XML/custom rows. Both assert complete 96-byte capability vectors and SHA-256 hashes for ordered definitions and address closure. Add a TCU baseline only when a real TCU init is available, and an unknown sibling-fallback ROM only when its actual identity/capabilities are captured. The historical ~140-definition user-customized availability snapshot remains unreconstructable without its original XML, profile and preferences; do not interpret that count as 140 addresses polled each cycle.
2. **Provenance propagation:** runtime Watch entries now receive occurrence-aligned source metadata for bundled, user XML, scoped, sibling, custom ECU RAM and CarBerry rows, with exact source artifact hashes where available. CSV extra-parameter columns serialize that metadata in a backward-compatible comment block. Remaining `UNKNOWN` values are intentional when the resolver cannot prove the row's source, when a filename is ambiguous, and for vehicle evidence not independently established. Add broader tests for each runtime resolver origin and CSV fixtures from real legacy/new files before considering this gate complete.
3. **Resolver parity:** initial Watch selection/address parity is implemented and tested against the legacy resolver for ECU and TCU snapshots, including dependency order and duplicate IDs. Still add golden comparisons using real resolved ROM/init/profile/preference snapshots (including `52421A4007`, `6202154007`, `52521A4007` and a sibling-fallback ROM) before broadening consumers.
4. **ActiveOBD import:** add only a family whose ID, endpoint, protocol, raw layout, address/request mapping and formula semantics are individually evidenced. Unknown fields stay unknown and such entries remain non-pollable.
5. **Decoder parity:** initial single-byte captured-input comparison is complete for the documented candidates. The gate remains open until ActiveOBD formula-consumer/post-processing semantics are proven, the MAF pair/cardinality is established, and D0/F9 plus `7E1` endpoint ambiguities are resolved before any affected consumer migrates.
6. **Consumer migration:** Watch selection/address resolution is the first migrated consumer. Move logging and diagnostics behind the catalog separately; preserve cache invalidation by endpoint + ROM + catalogue revision.
7. **Scheduler changes:** only after parity and measured adapter/vehicle traces. The current implementation is not a named `STREAM_MULTI_PID → STREAM_SINGLE_PID → SlowPoll` three-stage scheduler: eligible K-Line sessions try continuous A8 stream mode 1, then fall back to ordinary A8 mode-0 reads; `SsmClient` can adaptively split eligible reads after refusal, while transports limited to one address use `SlowPoll`. Preserve these existing branches and their cadence; do not infer transport capability from a descriptor source.
8. **Hardware gate:** validate selected stream modes, request cadence, ECU/TCU identity and actual values on a physical adapter/vehicle. JVM replay is not hardware confirmation.

## 9. Non-goals and safety rails

- No wholesale replacement of RomRaider or the existing ~140 selected/internal watch set.
- No guessed Subaru RAM addresses, copied neighboring-ROM addresses without an inference label, or assumed ActiveOBD SSM2 wire format.
- No merging ECU and TCU identities, caches, dependencies or read queues.
- No change to Learning/K-Line recovery, transport retry rules or DTC clear/reset semantics as part of catalog scaffolding.
- No release/version change. This work remains on `subidash-light-upgrade` until explicitly approved for release.
