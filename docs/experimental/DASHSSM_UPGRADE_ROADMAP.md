# SubiDash Light — DashSSM-inspired upgrade roadmap

**Status:** prioritized P0–P2 implementation complete; route/backup/transport, updater/restore and flash-lifecycle reliability follow-ups implemented; debug build and lint succeed; BigScreen firmware source/manifest integrity test is enabled with LF-normalized source hashing
**Working branch:** `subidash-light-upgrade`
**Baseline:** `8bbdb425c0862cbd124330e902ece779dd8aa49a` (`v0.68`)
**Created:** 2026-12-18

This roadmap selects ideas from the recovered DashSSM 0.5.0 APK for possible
adaptation to SubiDash Light. DashSSM is a comparative reference, not a runtime
oracle. Its recovered Java is JADX output from DEX, not original Kotlin source;
its reconstructed project has not been built or exercised on hardware. Every
item below must be validated against SubiDash's own architecture and field data.

## Working rules

- Develop only on `subidash-light-upgrade` (the upgrade branch based on
  `experimental`); do not merge to `master`, tag, or publish a release as part
  of this work.
- Keep changes small and independently reviewable. Prefer one focused change
  set per phase over broad transport/session rewrites.
- Do not copy DashSSM constants, request sizes, retry delays, bus order, or
  lifecycle code without evidence that they fit SubiDash adapters and ECUs.
- Preserve the distinction between ECU refusal, ECU silence, adapter refusal,
  malformed response, and transport I/O failure in code and diagnostics.
- Never restore an automatic DTC clear / OBD Mode $04 action. A field report
  confirmed that Mode $04 erased learned values (IAM 1.00 → 0.50); the UI action
  was hidden in 0.65/0.66. DashSSM's recovered source exposes DTC reading, not
  a proven DTC-clear feature.
- Do not change ECU memory addresses from unverified hypotheses. In particular,
  E51 `FF6778` remains an open MAP-address candidate, not an approved fix.
- Keep the user's field history attached to decisions: Learning JSON/NaN crash
  is fixed in 0.65/0.66; `rememberedBoost` has no field confirmation; CAN
  Learning `7F A8 12` is an ECU-specific refusal handled by `FIXED` stock axes;
  Huawei `NO DATA` has no established root cause.
- Avoid frequent GitHub Actions runs. Prefer static review and focused local
  checks only when authorized; batch CI validation at meaningful milestones.

## Existing SubiDash capabilities — do not rebuild them unnecessarily

SubiDash already has a substantial implementation: SSM K-line/CAN and OBD
transports; adaptive A8 splitting and bounded A0 block fallback; Learning
(IAM/AFL/FLKC); DTC and OBD readiness/freeze-frame information; ECU/ROM and
RomRaider definitions; dashboard presets, custom layouts and gauge editing;
CAN monitor/sniffer/replay/DBC tooling; SensorBox and external sensors; trace,
log viewing/export/reporting; and SHA-256-verified GitHub updates.

The objective is to strengthen correctness, diagnostics, and selected
capabilities — not to port DashSSM wholesale or duplicate features Light
already has.

## Prioritized phases

### P0 — Correctness of diagnostic responses

**Candidate: typed SSM response outcomes and consistent negative-response handling.**

- DashSSM reference: `core/protocol/SsmMessage.java` preserves negative-response
  status/code; `SsmLink.java` logs ECU refusals. Evidence is reconstructed from
  DEX/JADX and must not be overstated as original Kotlin.
- SubiDash gap: `ElmCanTransport.exchange()` previously discarded every parsed
  `0x7F` response, including NRC `0x78`; OpenPort CAN and OBD K-line already had
  separate pending handling.
- Contract requirements: classify positive, pending, terminal ECU refusal
  (SID/NRC), silence/timeout, adapter refusal, malformed frame, and transport
  I/O error at the transport/client boundary. Keep one absolute deadline while
  awaiting repeated `0x78`; never reset it for each pending frame. Preserve the
  nullable compatibility surface where practical without converting a protocol
  refusal into a reconnect-worthy I/O error.
- **Implemented:** `SsmExchangeResult` is the per-exchange contract for positive
  replies, reasoned no-response outcomes, adapter refusal, malformed payload,
  terminal ECU NRC, NRC `0x78` pending, and genuine `IOException`. The additive
  `SsmTransport.exchangeDetailed()` bridge preserves legacy implementations:
  nullable legacy misses become `UNKNOWN`, while legacy `lastNrc` remains a
  terminal refusal. Existing nullable APIs remain compatibility projections;
  K-line legacy exchanges retain the raw negative payload.
- `SsmClient.readDetailed()` / `readBlockDetailed()` and Learning now consume
  typed outcomes. Adaptive split (the request-size learning) is limited to
  `TIMEOUT`, explicit `ECU_SILENT`, and legacy `UNKNOWN`. The one repeat of a
  proven chunk covers a corrupt K-line frame as well (`allowsReadRepeat`): the
  unit answered, the line garbled it, and a read is harmless to ask again, as
  it was in 0.68. Passive/busy line, adapter no-ACK/refusal, corrupt CAN data,
  ECU NRC, pending timeout and I/O failure do not trigger retry or split.
  Split reads remain atomic: if any
  later chunk fails, no partial bytes are returned. Learning's CAN NRC `0x12`
  evidence is per exchange, not a mutable `lastNrc` read after the operation.
- `SsmClient.initDetailed()` now uses the same typed contract. The legacy
  `init()` remains an `EcuInit?` projection and still propagates transport I/O
  exceptions. Its one extra K-line engine-ECU attempt is limited to
  `TIMEOUT`/`ECU_SILENT`/`UNKNOWN` and a corrupt K-line frame; NRC, malformed identity,
  passive/busy line, pending timeout and CAN misses are not resent. The SSM
  `writeDetailed()` now uses the typed exchange contract for B8 and accepts
  only an exact `F8` plus one echoed byte. Its nullable `write()` compatibility
  projection remains; transport I/O failures still propagate. B8 is never
  retried because the ECU may have applied a write even when its reply is lost.
- Legacy nullable transports must keep their `lastNrc` side channel current
  (and clear it when a request has no NRC): a stale non-null value causes the
  default bridge to classify a null exchange as terminal ECU refusal rather
  than retryable `UNKNOWN`.
- Native K-line and ELM K-line both wait for a final response after NRC `0x78`
  without resending the request, using one absolute pending deadline. Native
  K-line reports `PENDING_TIMEOUT`; ELM K-line and ELM CAN retire the ELM link
  and report a transport failure when the prompt/response boundary is no
  longer trustworthy. ELM no-prompt command timeout (ATSH setup, and the one-frame
  count once it is in use) is never treated as retryable ECU silence and never
  triggers a second request. The one exception is the first count probe: a clone
  that gives no prompt to the digit is asked once more without it, as in 0.68
  (one address, a read), and the link is retired only if that gets no prompt
  either. A prompt-delimited `NO DATA`
  remains explicit ECU silence.
- Native K-line ordinary timeout remains retryable to preserve silent-ECU and
  line-recovery behavior. Before the next request it quarantines late frames
  until 50 ms quiet or a 250 ms monotonic hard cap. Receive callbacks timestamp
  before taking the inbox lock; inbox reset and request-boundary publication are
  atomic with respect to receive enqueueing. The write itself runs outside the
  lock: the OpenPort's transmit waits for a reply that only the reader thread
  parses, after our own echo records. With the lock held across the write every
  K-line request of an OpenPort 2.0 timed out after 2.5 s and retired the
  transport (a regression test drives the real `OpenPort2` parser). Pending timeout,
  cancellation after request start, and post-request I/O failure retire the
  K-line transport. An interrupted or unsuccessful K-line stream-stop also
  retires the transport, so a later exchange cannot assume a still-streaming
  ECU was stopped. A retired K-line is reopened on the same configured bus;
  retired CAN keeps its separate Auto fallback / explicit-CAN adapter-reopen
  behavior.
- OpenPort's transmit ACK wait now retires the physical CAN receive stream if
  cancellation interrupts the wait after the USB write, restores interruption
  and propagates cancellation. Initial J2534 `ERR_TIMEOUT` remains a distinct
  no-ACK result; other adapter/I/O failures remain transport failures.
- The receive-only ELM continuation is based on the ELM prompt contract and
  still requires bench validation across supported clones. The 5000 ms P2*
  value is a local bound aligned with the existing K-line OBD P2* cap, not a
  guarantee made by every ELM clone.
- The earlier 1500 ms FC overrun caveat is resolved: the OpenPort CAN transmit
  callback, including receiver flow-control frames, uses `commandUntil()` with
  the ISO-TP transaction's monotonic deadline for both USB write and adapter
  ACK. Only the USB API's minimum 1 ms timeout rounding can exceed a
  sub-millisecond remainder; any ACK arriving after the deadline is rejected
  and retires the physical CAN receive stream. Dedicated JVM tests cover the
  deadline-derived USB write timeout, rejection when that write returns late
  with an ACK already queued, and the bounded adapter-ACK wait. The narrow
  dequeue-to-deadline scheduling race is guarded by a post-poll monotonic check
  but is not forced by a deterministic test fixture.
- Focused JVM tests cover classification, legacy bridge behavior, terminal NRC
  no-retry, retry eligibility, atomic split failure, K-line pending/final in one
  USB batch, pending timeout, delayed-frame quarantine, K-line pending/stream-stop
  cancellation, ELM CAN/K-line prompt timeout and pending cancellation, OpenPort
  ISO-TP outcomes and retirement, plus existing Learning/silent-ECU/read-split/
  read-block behavior. Init tests cover safe K-line retry and terminal/no-retry
  cases for ECU NRC, malformed, adapter, passive, pending and CAN.
  Legacy K-line null-to-`UNKNOWN` init retry and `lastNrc` terminal projection
  are also exercised end-to-end.
  `OpenPort2RecordTest` also verifies deadline-bounded USB write timeout and
  rejection of an adapter ACK delivered after the deadline.
- **Local validation passed:** production and unit-test Kotlin compilation;
  focused transport/Learning/read-path/session tests; `:app:assembleDebug`.
  The full `:app:testDebugUnitTest` run completed 1378 tests: 1377 passed and
  the sole failure remains `BigScreenTest.bigFirmwareIsCurrent`, the unchanged
  ESP32 firmware source-manifest hash mismatch documented above. The debug APK
  was rebuilt at 36,303,376 bytes. `git diff --check` passed. No device, ECU,
  USB adapter, Arduino firmware build, or vehicle test was performed.
- Worker-38's read-only reviews of the transport wrappers, session recovery,
  ELM/K-line pending cancellation and K-line receive/send boundary found no
  remaining concrete high/medium issue in those reviewed paths. The subsequent
  stream-stop interruption hardening is covered by its JVM regression test but
  was not part of that review. None of this substitutes for hardware validation.
- Worker-25 independently reviewed `initDetailed()` and confirmed its retry
  gates, FF/EA validation and nullable/IOException compatibility; no blocker
  was reported.

### P0 — OpenPort ISO-TP validation

- DashSSM reference: its ISO-TP implementation demonstrates explicit FC
  handling, but SubiDash must use its own transport contract.
- SubiDash review target: `ssm/OpenPort2.kt`.
- **Implemented in the current experimental patch:** ISO-TP state machine
  extracted to `IsoTpChannel` with injected frame I/O/clock/pacing; classic-CAN
  DLC bounds; SF/FF/CF declared-length validation; CF sequence checking with
  modulo-16 rollover; full 7-byte non-final CF enforcement; FC minimum length,
  status and block-size checks; WFTmax=3 policy; STmin `0x00..0x7F` ms and
  `0xF1..0xF9` 100–900 μs decoding with reserved values rejected; STmin applied
  between CFs even across CTS block boundaries; and one monotonic 1500 ms
  end-to-end budget spanning request TX, FC WAIT, and final response.
- `OpenPort2.commandUntil()` applies the same monotonic deadline to the USB
  write and adapter acknowledgement. The USB API rounds write timeout up to
  at least 1 ms; a sub-millisecond overrun is therefore possible, but any late
  frame result is rejected before use.
- **Late-frame isolation:** retirement is stored on the physical `OpenPort2`
  instance, not only one `Op2CanTransport` wrapper. This also prevents the
  separate OBD fallback factory from creating a fresh CAN wrapper on the same
  USB session after an incomplete SSM transaction. A later CAN `open` or
  `exchangeId` is rejected until a new `OpenPort2` is created by a full USB
  reopen. The failed exchange returns null once so Automatic mode can advance
  to K-line; K-line operations on the same adapter are not blocked. A clean
  terminal ECU NRC is not treated as incomplete, and neither is a fully sent
  request the ECU never answered: that is ordinary silence on a healthy CAN car
  (an OpenPort field trace of 0.62 has six such timeouts in 42 s, each followed
  by a request answered at once), and retiring on each tore the session down.
  Only a response that began and did not finish leaves the boundary uncertain.
  An initial explicit J2534
  no-ACK (before request acceptance) remains a null result so K-line fallback
  for non-CAN vehicles is preserved.
- `commandUntil` also poisons that physical CAN stream on write failure,
  response timeout, non-timeout adapter error, or a sequence-matched adapter
  ACK observed after its deadline. A successful ACK is not mislabeled as
  ordinary no-ACK merely because the caller crossed the deadline immediately
  afterward; the ISO-TP state machine marks that accepted request incomplete
  and retires it. Exceptions from TX/RX/pacing after request acceptance also
  invoke the incomplete callback exactly once before being rethrown, including
  cancellation; an initial TX failure before acceptance does not invoke it.
- Deterministic scripted-frame tests cover request/response SF and FF/CF,
  malformed and oversized frames, short non-final/final CF, CF sequence
  mismatch and wrap, FC WAIT cap/deadline, CTS/block size, STmin encodings and
  pacing/deadline, pending→positive, and transport-retirement decisions.
- **Local validation passed:** `:app:testDebugUnitTest` with filters for
  `SsmCanResponseTest`, `ElmCountTest` and `IsoTpChannelTest` completed
  successfully (43 tests in the first run exposed three test-fixture errors;
  after correcting the receive-side FC fixtures and deadline expectation, the
  rerun passed). The app Kotlin source and unit-test Kotlin source both
  compiled. No GitHub Actions run, release build, or hardware test was used.
- Static review found and fixed the short non-final CF assembly gap; a valid
  short final CF is explicitly tested.
- **Lifecycle integration updated:** `EcuService.session` now distinguishes
  retired K-line from retired CAN. K-line is unpublished/closed and reopened
  on the same configured bus instead of taking the CAN-only `-1` exit path;
  Auto CAN can still move to K-line on the same adapter, while explicit CAN
  requests an outer adapter reopen. The decision is covered by
  `RetiredTransportRecoveryTest`; actual USB/session recovery remains unverified
  without an adapter and vehicle.

### P1 — Session and connection diagnostics

- DashSSM reference: `SessionEngine` uses separate observations for sleeping
  ECU, cable refusal/wedging, and USB bus flapping, with distinct backoff paths.
- Adapt only the *classification model*, not its literal delays or its
  CAN-first connection order. SubiDash has its own K-line-first Automatic
  behavior, OBD/passive fallback and echo recovery; preserve those semantics.
- Explicitly configured CAN/K-line modes must remain explicit and must not be
  silently overridden. Any Automatic fallback must be bounded and visible.
- Add trace/UI diagnostics that distinguish ignition/ECU silence, adapter
  command refusal, repeated USB disconnects and transport I/O failures.
- Measure before changing reconnect intervals; field case `MHBNKLYX` on 0.66
  (`NO DATA / UNABLE TO CONNECT`) remains unexplained and must not be assigned
  a guessed cause.
- Treat DashSSM's lifecycle as a caution, not a template: its stop path uses
  interrupt + a bounded join and pending work can outlive a stop/restart; the
  learned-values K-line detour also has a stale-link hazard. Any SubiDash
  lifecycle work must prove cancellation, ownership and teardown ordering.
- **Implemented in the current experimental patch:** `SsmTransport` has an
  explicit `retired` signal. After an incomplete OpenPort CAN transaction,
  `EcuService.session` unpublishes `EcuLink.client` before closing the old
  transport. In Auto mode it switches to K-line on the same USB adapter; in
  explicit CAN mode it exits the session so the outer USB loop reopens the
  adapter. This also handles exceptions during init and active polling without
  presenting an ordinary ECU-silence result or reusing the poisoned stream.
- SubiDash does **not** have DashSSM's generic pending-request queue: UI access
  is serialized by `EcuLink.mutex`, and `releaseAdapter()` uses
  `cancelAndJoin()` before releasing the cable. Preserve this simpler model;
  do not add a queue just for parity. `EcuLink.client` must always be cleared
  before closing a transport.
- **Implemented diagnostics:** `Failure.link()` now translates the known
  Android Bluetooth `read failed, socket might closed` failure, `ElmTimeout`,
  and USB `SerialTimeoutException` into useful device-specific messages. No
  retry/backoff constants were changed. This does not diagnose the Huawei
  `NO DATA / UNABLE TO CONNECT` case; its root cause remains unknown.
- The retired-bus recovery decision is factored into pure
  `retiredTransportRecoveryIndex()` / `retiredTransportFallbackIndex()` helpers
  and has focused JVM tests. Full `EcuService`/USB lifecycle integration and
  actual vehicle fallback remain unverified without a connected adapter/car.
- **Local validation passed:** 61 targeted JVM tests across `FailureTest`,
  `SsmCanResponseTest`, `ElmCountTest`, `IsoTpChannelTest`,
  `RetiredTransportRecoveryTest` and `OpenPort2RecordTest`; `EcuService.kt`
  and all changed production/test Kotlin sources compiled. No CI or device
  validation was run.

### P1 — Explicit poll-plan model (only if profiling shows a benefit)

- DashSSM reference: `PollPlan` closes derived-parameter dependencies,
  partitions by device, groups consecutive RAM addresses, and has a bounded
  gap-bridging heuristic for block reads.
- SubiDash already has adaptive A8 splitting and A0 block fallback in
  `SsmClient`, plus session-side parameter/address selection in `EcuService`.
  Do not replace these with DashSSM's 32/37/64 limits or gap-bridging policy.
- First map the current dependency closure, address grouping, device partition
  and stream behavior. If a standalone per-session plan is still useful,
  extract it without changing the existing request-size policy. Any bridged
  filler addresses need a conservative RAM-only allowlist and ECU-specific
  evidence; never bridge ROM or unknown address ranges.
- Tests must cover derived dependencies, duplicate addresses, device
  partitioning, sparse maps, block boundaries, missing/cyclic dependencies,
  and the current adaptive split/fallback behavior.
- **Evaluation complete; no planner rewrite is justified now.**
  `EcuService.choosePollAddresses()` tries the full list, the ECU capability
  list, then individual addresses (`EcuService.kt:2231–2253`). `SsmClient.read()`
  already adapts A8 request sizes per destination and per ECU connection, with
  even chunking and proof from actual responses (`SsmClient.kt:701–743,
  758–769`). `RomRaider.readList()` builds an ordered, de-duplicated dependency
  closure for calculated parameters (`RomRaider.kt:439–450`). This is already
  the relevant value of DashSSM's dependency-aware planning without importing
  its transport-specific heuristics.
- A0 block reads are deliberately scoped to Learning's contiguous table
  fallback (`LearnedValues.kt:181–247`), not generic polling. The source itself
  records uncertainty about whether a particular ECU answers those addresses
  (`LearnedValues.kt:221–224`). Do not generalize A0 to arbitrary poll ranges.
- DashSSM's bridge-gap planner reads filler addresses as part of the block;
  without a Subaru RAM allowlist this is unsafe. Its 32/37/64 numbers are
  planner policy, not wire limits. Its `RequestSizer` also has a proven state
  caveat: a successful 33-address request can leave a 37 cap in place and
  suppress fallback after a later 37-address failure. Do not port either
  PollPlan bridging or RequestSizer as-is.
- Revisit only if SubiDash logs/profiling show a concrete cost from repeated
  address planning or request grouping; until then preserve the existing
  response-driven strategy and avoid a behavior-neutral abstraction refactor.

### P1 — Consolidated support / diagnostics report

- DashSSM reference: `DiagnosticsActivity` gathers app/device/build, ECU and
  transport state, poll configuration, definition summary and bounded logs;
  it offers preview, save/share and optional report submission.
- SubiDash already has the equivalent user-controlled flow in `LogUploadUi`,
  `LogUpload`, `LogReport` and `SsmTrace`; a second diagnostics screen would
  duplicate it. Strengthen this existing path instead of porting DashSSM's UI.
- **Existing-flow audit:** SubiDash already has a support-report path in
  `LogUploadUi` / `LogUpload` (manual preview and send, optional auto-send),
  `LogReport` (save to Downloads), and `SsmTrace` (bounded event/poll/gap
  rings, including retained run/exit context). A second diagnostics screen
  would duplicate it; the work here strengthens that path instead.
- **Implemented privacy policy (updated 2026-12-19):** saved and manual
  support reports include VIN and only configured adapter MACs by default;
  the manual preview can turn them off. Other BLE sensor MACs, IPv4/IPv6
  endpoints and USB serial suffixes remain redacted. Automatic reports always
  redact identifiers and their retry queue accepts only redacted payloads.
  The device upload key is added to the saved-report scrub set; upload failure
  logs retain only exception type, never a throwable message or authenticated
  URL. Manual CSV-file upload remains a separate explicit action whose dialog
  discloses that the original file (including its VIN/address fields) is sent
  unchanged; this preserves the user's CSV field-log workflow. Manual report
  sends are never queued for auto retry; automatic retry accepts only payloads
  marked `auto-redacted-v1`, discards legacy unclassified pending payloads
  without sending, and refuses a `Prepared` object marked as containing
  identifiers.
- **Implemented report context:** reports now include live link state,
  fast-poll setting, adaptive read limit, base/current address counts, selected
  watch IDs and RomRaider available/polled counts. `SsmTrace.log()` and
  `SsmTrace.gap()` cap individual messages at 2048 characters; report payloads
  retain their existing total-size cap. The UI's auto-upload frequency text
  now matches the configured 3/hour and 15/day limits.
- **Local validation passed:** privacy, upload, DTC, transport, trace and
  Learning tests are included in the 151-test targeted JVM run. No CI or device
  validation.

### P1 — Adapter diagnostics: reuse existing evidence, no active probe

- DashSSM's `ElmProbe` is not adapter-only. It sends adapter reset/configuration
  commands (`ATZ`, `ATE0`, `ATL0`, `ATS1`, `ATH1`, `ATI`, `AT@1`, `STI`,
  `ATRV`, `ATSP6`, `ATSH7E0`, `ATCRA7E8`, `ATCAF0/1`) and ECU reads (`0100`,
  SSM `AA`, multiple `A8` requests and manual ISO-TP frames). Its call site is
  the explicit Bluetooth cable-test action, not normal connection. The manual
  ISO-TP portion is only medium/low confidence because of JADX CFG warnings.
- SubiDash already probes USB ELM with `ATI` before any other reader starts
  (`ssm/UsbStreams.kt:52–80`), performs its normal adapter setup in
  `Elm327.open()` (`ssm/Elm327.kt:19–34`), logs the ELM version and link path
  (`service/EcuService.kt:1034–1046`), logs USB baud/ATI response, and records
  ELM command/reply frames. The existing support report includes adapter,
  selected bus, current link, poll configuration and the bounded trace.
- **Decision:** do not port `ElmProbe`, add a second diagnostics screen, or
  send extra AT/ECU traffic now. In particular, do not launch a second reader
  against a port after `UsbStreams` owns it, and do not interleave a multi-command
  probe with the live ELM session; `Elm327.cmd` is synchronized per command,
  while a probe needs whole-session serialization.
- If future field logs demonstrate a concrete gap, add a structured summary
  derived from already-captured data (transport path, ELM version, USB VID/PID
  and baud, selected bus, last failed phase and timings) with zero new wire
  commands. Huawei 0.66 `NO DATA / UNABLE TO CONNECT` remains unexplained; do
  not attribute it to the adapter or change retry policy without a new trace.

### P2 — Definition quality and ECU-specific confidence

- DashSSM reference: RomRaider XML parsing supports grouped ECU IDs but trusts
  the definition author's grouping; the recovered parser does not prove that
  grouped calibrations share addresses.
- SubiDash already has `RomRaiderXml` parsing and a separate curated catalogue.
  Improve diagnostics for conflicting definitions, duplicate IDs and
  multi-ECU grouped mappings; retain source provenance and intentional
  source-priority overrides.
- Source-order review: `RomRaider.load()` merges the bundled curated catalogue
  first, then XML files from `Android/media/.../defs` in case-insensitive
  filename order, then imported files in their saved settings-list order.
  Later definitions intentionally win. The bundled catalogue itself is built
  from RomRaider v370, adds TD-D ROM mappings only for ROMs not already known,
  and adds community definitions under their own IDs. CarBerry channels are
  appended only when the stock/merged list does not already contain that ID.
  These priorities are intentional and are not changed by the diagnostics.
- Definition diagnostics implementation started: XML parsing now reports
  repeated parameter/switch/ecuparam IDs, repeated ROM IDs inside one ECU
  group, and repeated per-parameter ROM mappings (distinguishing identical
  repeats from conflicting addresses). The parser preserves existing
  last-definition-wins behavior; the settings screen surfaces warnings rather
  than rejecting a file. `RomRaiderXml.same()` now compares every conversion
  expression and the display format, so a change to a secondary unit
  conversion is not silently treated as an identical definition.
- Static review confirms that a winning custom definition carries its file
  provenance in the parameter description (`из файла ...`); per-file `Stats`
  now also records the exact prior source (`база` or the earlier filename) for
  each standard or ROM-specific mapping it replaces. The settings screen shows
  those overrides alongside added/replaced counts. Cross-file replacement is
  the documented priority mechanism, not a duplicate warning: users may
  intentionally correct a curated mapping with a later file.
- Static scan of the shipped v370 source found one real duplicate ECU mapping:
  E152 / ROM `7412587207` appears twice with `FF6620` and `FF8C68`; the bundled
  asset reflects the existing last-entry-wins result (`FF8C68`). This change
  makes the ambiguity visible when that logger is imported, without changing
  the bundled mapping or claiming either address is correct.
- Never silently replace a curated ECU address with a generic grouped XML
  address. Treat E113 `FF62C4` (known bad for the affected ECU) and candidate
  E51 `FF6778` as explicit regression fixtures, without changing production
  mappings absent verified evidence.

### P2 — Export cached diagnostic snapshots

- DashSSM offers share/save for DTC and Learned Values screens. SubiDash's
  `DtcScreen` and `LearningTab` already expose richer read/interpretation
  workflows; the apparent gap is exporting the data already on screen.
- Candidate additions: (a) share/save the currently cached DTC report with
  ECU/unit, ROM/VIN when the user explicitly includes them, timestamp, current
  vs stored status, descriptions and already-read OBD readiness/freeze-frame;
  (b) share/save the cached Learning result with ROM/calibration, IAM, AFL/FLKC
  tables, axis availability and partial-read warnings.
- Export must not initiate another ECU request. Make identifier inclusion
  explicit and default to redaction where practical. Do not silently label a
  partial read as a complete/clean ECU result.
- Important negative lesson from DashSSM: its DTC decoder treats a missing
  address as zero, and its chunk loop may return decoded bytes alongside a
  failure. Do not copy that ambiguity. If SubiDash has partial DTC data, expose
  an explicit `INCOMPLETE` state and the range/count actually read.
- **DTC export implemented:** `DtcReport` formats the DTC result already held
  by `DtcScreen`, including current/memorized flags, hints, ROM/SSM IDs, and
  any already-read OBD readiness, freeze frame, vehicle IDs and Mode 06 tests.
  Save/share actions do not invoke the ECU; VIN is hidden unless the user
  explicitly enables the report toggle. `DtcRepo.read()` currently returns no
  DTC list if a read chunk fails, so the export action is enabled only for a
  completed result (including a completed empty result). Refresh and Engine /
  TCU selection clear cached OBD/Mode 06 adjuncts to prevent mixed snapshots.
  Read-generation guards prevent late Mode 06 results from repopulating a
  refreshed or changed-unit snapshot; reconnect, ROM/SSM ID or OBD/SSM mode
  changes invalidate the old snapshot. Unit selectors and report actions are
  disabled while their relevant read is in progress.
- No DTC clear/reset behavior was added; the Mode $04 / IAM field incident
  remains a hard non-goal.
- **Learning export implemented:** `LearningReport` saves/shares only the
  current cached `LearnedValues.Result`; it never calls `LearnedValues.read`.
  The report includes ROM/CAL, snapshot time, IAM, A/F banks, FLKC axes/grid,
  missing-value count and partial-read reasons. `Result.toJson()` now persists
  `flkcError`, `axesError` and `missed`, while `fromJson()` remains compatible
  with older snapshots that lack these fields. The restored UI status now
  surfaces partial-read warnings; non-finite numbers render as `—`, and demo
  snapshots are labeled as demo. No VIN is included.

### P2 — Learning read completeness and cross-bus recovery

- DashSSM reference: missing learned-value tables can be retried over K-line
  while the primary CAN session exists. The recovered lifecycle has a known
  stale-link hazard around its detour; do not copy that implementation.
- First inspect SubiDash's current `LearnedValues`/`EcuService` path and
  determine whether the missing-table behavior is still relevant. If pursued,
  design a separately owned short-lived link/session with strict serialization
  and guaranteed cleanup; never poll a closed or replaced transport.
- Preserve partial-success information (which tables/axes were read, refused,
  or unavailable) and never serialize NaN/Infinity into JSON. The 0.65/0.66
  crash fix and raw-dump logging are regression requirements.
- **Cancellation hardening implemented:** Learning now checks its owning
  coroutine between SSM exchanges, including the chunked A8 and A0 fallback
  paths. Cancellation is rethrown rather than converted to a partial FLKC
  error, and the UI always clears its busy state in `finally`. An in-flight
  synchronous transport exchange is not forcibly interrupted; cancellation is
  observed immediately after it returns. A focused regression test was added
  but has not been executed.
- **Typed refusal evidence implemented:** OpenPort 2.0 and ELM CAN now expose
  the last explicit terminal NRC; `SsmClient` does not repeat a clean refusal
  as though it were a lost request or size-limit miss. Learning records an
  ephemeral `canRefused` hint specifically for NRC `0x12`; it is not persisted
  in the cached snapshot. Even when all attempted IAM/A/F scalar reads return
  NRC `0x12`, Learning now returns a partial result carrying that hint instead
  of misreporting ECU silence. Regression tests were added, not executed.
- **Owner-mediated retry implemented:** LearningTab queues one bounded
  deferred request; only the EcuService session owner claims it at a poll-loop
  boundary. A detour is allowed only for a clean NRC `0x12`, Automatic mode,
  a supported OpenPort 2.0/ELM CAN transport, and an unshared K-line. The owner
  unpublishes/closes the CAN client, opens a temporary K-line client, verifies
  both ROM and SSM ID, reads Learning, closes K-line in `NonCancellable`, then
  reopens CAN. The recovered result is delivered only after CAN init verifies
  the same ECU; otherwise the original CAN snapshot is retained. Timeouts and
  cancellation are checked before teardown and before opening K-line; the
  owner resolves queued/active/pending requests on session exit.
- **Shared-line safety:** OpenPort 2.0 may still listen passively on a shared
  K-line during normal polling, but Learning recovery is rejected before
  CAN teardown whenever `lineShared` is enabled. ELM K-line has no passive
  implementation: Auto mode therefore uses CAN only while the line is shared,
  and explicit ELM K-line mode reports that it cannot safely listen.
- A/F and FLKC snapshots are merged only where their axis shapes are
  compatible; primary CAN values win and only missing cells are filled.
  Regression tests cover refusal classification, recovery hints, merge
  compatibility, and session bus selection. Tests/builds have **not** been
  executed; no device/ECU validation was performed.

### P3 — Optional features, only after reliability work

- **Alarm hysteresis/debounce:** DashSSM's `AlarmEngine` has threshold
  hysteresis, optional condition gates and hold-time debounce. Compare with
  SubiDash's existing warning/health logic first; add only missing behavior and
  avoid duplicate alert engines.
- **RaceChrono BLE bridge:** a separate CAN telemetry bridge, not an SSM
  diagnostic transport. Consider only if there is a concrete user workflow.
- **External ASCII sensor channels:** DashSSM has a generic line decoder;
  compare with existing SensorBox/external-sensor support before extending.
- **User gauge packs:** explicitly excluded by product direction; do not
  implement or port `.dashgauge` packages.
- **Virtual dyno / sprint timing:** intentionally outside Light's lean feature
  scope for now; do not port without a separate product decision and safety
  review.
- **Canary update channel:** unnecessary for the current branch workflow;
  experimental development stays a Git branch, not an in-app update channel.

## Explicit non-goals

- No DTC clear / Mode $04 UI or automatic DTC clearing.
- No ECU writes, adaptation resets, actuator tests, flashing, or arbitrary CAN TX.
- No copying DashSSM reconnect constants, RequestSizer thresholds, PollPlan
  grouping, or bus-selection order without SubiDash-specific evidence.
- No bulk port of DashSSM UI, gauge engine, dyno, or settings architecture.
- No release, tag, or merge to `master` during the experimental phase.

## Validation gates

1. **Static review:** inspect exact call paths and existing tests; no build/test
   execution required.
2. **Focused JVM tests:** add deterministic tests for each changed behavior.
   Run Gradle/build/tests only with explicit user authorization; the current
   upgrade task authorizes local Gradle builds and JVM tests.
3. **Local compile/test milestone:** batch after a coherent phase, not after
   every small edit. Prefer local execution; avoid GitHub Actions unless a
   release or important integration checkpoint requires CI.
4. **Adapter bench:** only with separate authorization; record adapter model,
   VID/PID, firmware and raw trace.
5. **Vehicle validation:** separate explicit authorization; begin read-only,
   one transport at a time, no ECU writes or resets.

## Initial sequence

1. **Completed:** compare DashSSM static evidence with current SubiDash and
   field-log history.
2. **Completed:** classify SSM negative responses including NRC `0x78`, harden
   OpenPort ISO-TP, and add retired-transport/session recovery guards.
3. **Completed:** strengthen the existing privacy-safe support-report flow and
   add cached DTC/Learning save/share without extra ECU reads.
4. **Completed:** add non-blocking diagnostics for duplicate/conflicting ECU
   definitions while preserving intentional file-order overrides and the
   field-verified MAP behavior.
5. **Completed:** Learning cancellation, typed CAN NRC `0x12` evidence and
   owner-mediated CAN→K-line recovery are implemented. The UI never closes or
   replaces the active client; the session owner performs and restores the
   temporary bus transition.

## Experimental implementation status (2026-12-19)

- **Completed:** P0 NRC `0x78` response handling and OpenPort ISO-TP validation;
  typed SSM transport outcomes and typed initialization retry policy; P1
  retired-transport/session recovery and error classification; PollPlan
  comparison (no rewrite); existing support-report privacy/metadata upgrade;
  cached DTC report save/share; cached Learning report save/share and partial
  result persistence; RomRaider duplicate/conflict/provenance diagnostics;
  Learning cancellation and session-owned cross-bus recovery.
- **Recent completed commits:** `493e2a5` typed SSM transport outcomes;
  `df0d583` OpenPort ISO-TP deadline tests; `46234c3` typed SSM init retry;
  `896d97a` final validation/scope correction. Earlier milestones include
  `acb64c4` upgrade foundations, `4778f0d` Learning cancellation,
  `4da9dfe` typed CAN refusal evidence and `ac9e7d6` session-owned Learning
  K-line recovery. All are on `subidash-light-upgrade`.
- **Deferred:** adapter-probe parity. DashSSM's probe resets/configures the
  adapter and sends ECU reads; SubiDash already records equivalent connection
  evidence in its existing support report.
- **Validation:** the earlier 151 targeted JVM test milestone predates the
  RomRaider and Learning recovery changes and must not be attributed to the
  current tree. Current compile, focused tests, full-suite result and debug
  build are recorded in the final validation section below. No GitHub Actions,
  adapter bench or vehicle tests were run.
- **Remaining nullable callsite audit:** no in-scope SSM diagnostic read bypasses
  `exchangeDetailed()`. B8 now uses `SsmClient.writeDetailed()` and validates
  the exact two-byte F8 acknowledgement without retrying. The only remaining
  direct production `.exchange()` calls are `CanObd.request()` (standard OBD-II)
  and the optional `EcuService` VIN fallback (OBD mode 09 PID 02). These are
  read-only OBD paths whose current positive-service/PID checks and best-effort
  VIN semantics are already correct; converting their nullable OBD interface
  solely for parity would add API churn without a correctness gain. Concrete
  K-line, ELM and OpenPort transports
  all route their legacy `exchange()` wrappers through typed outcomes; the
  interface default adapter remains for external/legacy implementations.
  A shared typed OBD helper remains separate scope.
- All results are code/test evidence only. No ECU write, DTC clear, reset,
  actuator or flashing command was added or exercised.

## Definition diagnostics follow-up (2026-12-19)

- **Implemented and regression-tested:** duplicate-ID and conflicting
  grouped-ROM diagnostics in `RomRaiderXml`; warnings are shown alongside each
  imported/open-folder file in Settings. Conflicting definitions remain
  importable and retain last-wins behavior, but the ambiguity is visible.
- Per-file merge statistics now retain the previous source for each actual
  override, and Settings displays up to 12 override details per file (plus a
  remaining-count indicator). The open-folder README now states the complete
  precedence order, including imported files.
- `RomRaiderXml.same()` now treats changed secondary conversions and display
  formats as a real change. Regression tests were added for duplicate IDs,
  repeated/conflicting ROM mappings and these comparison semantics.
- Static source-priority audit found no reason to reorder sources: bundled
  curated base → alphabetically ordered open-folder files → saved imported-file
  order. The v370/TD-D/community build rules and CarBerry add-only behavior are
  preserved. No production ECU address was changed; E113 `FF62C4` remains a
  known-bad regression case and E51 `FF6778` remains unverified.
- DashSSM's recovered SAX parser also trusts grouped ECU IDs and resolves
  multiple matching ECU groups by the last matching address; it exposes only
  a total parameter count, not duplicate/conflict or source-provenance
  diagnostics. This is comparative static evidence, not runtime verification.
- The 2026-12-19 Gradle validation is recorded in the final validation section
  below; the earlier 151-test milestone predates these edits and must not be
  attributed to this tree.

This file is a living plan. Update phase status and evidence as work proceeds;
do not describe static analysis as runtime validation.

## Learning cancellation follow-up (2026-12-19)

- `SsmClient.read()` and `readBlock()` accept an optional cancellation check
  and invoke it before/after transport exchanges and between chunked requests.
  `LearnedValues` propagates the check through grouped/single reads, axes,
  FLKC and A0 block fallback.
- The Learning UI binds the check to its coroutine `Job`, rethrows
  `CancellationException` instead of converting it into a failed/partial
  result, and resets its busy state in `finally`. A currently blocking
  synchronous transport exchange remains non-preemptible; cancellation is
  observed when that exchange returns.
- Regression tests cover cancellation after a read and cancellation during
  FLKC decoding; see the final validation section for the executed JVM suite
  and debug build results. No device/ECU validation was performed.
- Partial-read audit confirmed existing behavior: individual IAM/A/F misses
  and axis/FLKC failures are retained when other values succeed. Total silence
  still fails without replacing the prior cached snapshot; explicit CAN NRC
  `0x12` now returns an ephemeral recovery hint rather than being mislabeled
  as silence.
- OpenPort 2.0 and ELM CAN expose explicit terminal NRC evidence, and
  `SsmClient` does not retry a clean refusal as though it were a lost request.
  LearningTab queues one bounded deferred request; only the EcuService session
  owner performs a K-line detour. ROM and SSM ID are checked on K-line and
  again after the original CAN session is reopened. The result is published
  only after the same ECU is verified on CAN; otherwise the primary snapshot
  remains. Cleanup is `NonCancellable`, and queued/active/pending requests are
  resolved on timeout, cancellation or session exit.
- Shared-line protection is explicit: Learning recovery is disabled whenever
  K-line is marked shared. OpenPort 2.0 may listen passively during ordinary
  polling; ELM has no passive K-line implementation, so Auto mode uses CAN
  only and explicit ELM K-line mode reports the limitation.
- Regression tests were added for cancellation, NRC refusal/retry behavior,
  partial recovery merge/axis compatibility and session bus selection; see
  the final validation section for execution results. No device/ECU validation
  was performed.
- **Transport I/O partial-result hardening:** a genuine adapter/USB `IOException`
  after at least one Learning scalar has been received now stops all further ECU
  requests, retains the values already read, and records a transport-failure
  explanation in the result JSON and exported report. A failure before any
  scalar value still fails the read, so an empty result cannot replace the last
  useful snapshot. Regression tests cover failures during A/F and axis reads,
  request-stop behavior, JSON round-trip and the no-data failure case.

## P3 scope decisions (2026-12-19)

- **Generic AlarmEngine parity: deferred.** The independent comparison confirms
  that SubiDash already has per-rule timed
  debounce and context gates in `Analyzer.Hold`, notification cooldown and
  severity escalation in `Alerts`. Separately, `RelayEngine` applies per-rule
  threshold hysteresis and on/off delays (`RelayEngine.kt:39–52`). DashSSM's
  generic configurable alarm engine has clear-threshold
  and condition-gate hysteresis, but Light has curated diagnostic rules rather
  than a user-configurable alarm editor. A narrow possible warning-tint flicker
  at exact thresholds (`ui/Warn.kt`) has no field reproduction; add targeted
  hysteresis only if a specific metric demonstrates chatter. Preserve the
  immediate coolant-danger path.
- **Generic ASCII USB-serial sensor sources: deferred as a separate optional
  capability.** The independent comparison confirms a real capability gap, but
  no current Light workflow or device justifies expanding this upgrade. Current
  Light external sensors are SensorBox-specific
  (`data/SensorBox.kt`, `service/SensorBoxLink.kt`) with configurable physical
  inputs and CAN lines. DashSSM's generic VID/PID/baud/channel ASCII decoder
  would support arbitrary third-party serial devices, but no such workflow or
  device is currently documented for Light. If prioritized later, implement
  independent USB ownership, bounded CR/LF decoding, per-channel index/scale/
  offset/unit, preview and publication through existing dashboard/log/alarm
  paths; do not graft it into the SensorBox protocol.
- RaceChrono BLE remains a separate integration; gauge packs, virtual dyno and
  sprint timing remain outside Light's intentional scope. No generic feature
  is being ported solely for parity with DashSSM.

## Gradle validation (2026-12-19)

- Android SDK 37.1 was selected through process-local `ANDROID_HOME` /
  `ANDROID_SDK_ROOT`; no `local.properties` was created. Gradle wrapper is
  9.9.4. No device, ADB, adapter or ECU command was run.
- `:app:compileDebugKotlin` and `:app:compileDebugUnitTestKotlin`:
  **BUILD SUCCESSFUL** after the typed transport and initialization changes.
  The public Kotlin `LearnedValues.read` overload retains the original
  three-argument JVM entry point via `@JvmOverloads`.
- Targeted `RomRaiderXmlTest`, `RomRaiderStorageTest`, `I18nCoverageTest` and
  `YaDeviceTest`: **BUILD SUCCESSFUL**. XML tests cover Long-to-Int overflow
  rejection and display-name-only definition overrides. English coverage is
  complete according to `tools/i18n/scan.py` (4663/4663 keys).
- Final full `:app:testDebugUnitTest`: 1382 tests completed, **1381 passed, 1 failed**.
  The sole failure is `BigScreenTest.bigFirmwareIsCurrent`: the committed
  `hardware/usbscreen/bin/manifest-big.json` source hash is
  `236b4fc5…16faf2`, while the current committed `bigscreen.ino` +
  `big_boards.h` hash is `8e59ed07…fcaf82c`. No hardware firmware build was
  run and the manifest was not edited: changing that hash without rebuilding
  the firmware would falsely claim the shipped binaries match the source.
- Final targeted transport/Learning regression run passed for
  `SsmExchangeTest`, `LearnedValuesTest`, `LearningReportTest` and
  `TcuResetTest`. New coverage checks exact B8 acknowledgement framing and
  no-retry behavior, plus Learning partial-result preservation and stopping
  further ECU requests after an I/O failure.
- Final code commits: `0eefb98` (typed B8 acknowledgement validation) and
  `44ae572` (Learning partial results on transport failure); both were pushed
  to `origin/subidash-light-upgrade`.
- **Scope note:** BigScreen is a standalone ESP32 USB display, not ECU firmware
  or a requirement for normal Android diagnostics. The user confirmed these
  displays are not used. Their existing support and integrity test remain in
  the repository; this upgrade does not remove a product capability merely
  because it is outside the current user's setup. An Arduino rebuild (which
  regenerates the seven display images and manifest) is therefore not part of
  this validation and was not authorized. Keep the manifest mismatch recorded
  as the sole known full-suite failure; do not change its source hash alone.
- Final `:app:assembleDebug`: **BUILD SUCCESSFUL** after the final audit fixes.
  Artifact: `app/build/outputs/apk/debug/app-debug.apk` (36,303,419 bytes;
  SHA-256 `7438E3E80303D166AB91DB1EED9381E3AF8F19A050678588E8370A1EDFF2B666`).
  It was not installed or run on a device.
- Gradle reports existing deprecated features that will be incompatible with
  Gradle 10, and Java reports deprecated `TRIM_MEMORY_RUNNING_LOW` use in
  `EcuService.kt`. These are warnings, not build blockers; lint was not run.

## Software reliability follow-up (2026-12-19)

- **Navigation request ordering:** `Routing.build()` now assigns a monotonically
  increasing generation to each request. Both success and failure publication
  are ignored when a newer destination or `clear()` has superseded that request.
  `clear()` invalidates pending work and clears route, progress and status under
  the same lock. This prevents a slow earlier OSRM response from replacing a
  newer destination or resurrecting a route after the user cleared it.
- **Automatic backup eligibility:** the previous gate considered only trips and
  refills, so a user with only battery/voltage or chart history could go without
  daily backups. `Db.hasBackupData()` now checks all five persistent history
  tables (`trips`, `refills`, `battery`, `volts`, `buckets`); the table list is
  shared by the production query and its eligibility tests. Backup still copies
  the complete database and the existing settings/files set.
- **ESP ROM USB ownership:** `CloseableOwner` keeps the USB byte link owned by
  the loader until a successful transfer to `burn()`. Failed initial sync,
  re-enumeration, permission, second sync or other loader exceptions close the
  currently owned link. `burn()` now owns the link before chip identification
  and `attach()`, so those failures also close it. Partial port setup/start
  failures close the port in `open()`.
- **Compose correctness/lint:** the CAN wizard and preset preview now collect
  their `StateFlow` values as observable Compose state. The boost history time
  formatter uses `LocalLocale`, so locale changes are observed. Media3 unstable
  API use is locally opted in at the two affected implementation methods rather
  than marking whole service objects unstable.
- **Regression tests:** added route request ordering and clear invalidation tests,
  five-table backup eligibility tests, and `CloseableOwner` failure/transfer/
  replacement tests. The focused run passed.
- **Code commits:** `3e8cf34` (route ordering and backup eligibility),
  `ca495d8` (ESP ROM USB ownership), and `c90889d` (Compose observability and
  Media3 lint opt-ins); each is a separate commit on the upgrade branch.
- **Validation:** `:app:lintDebug` succeeds with **0 errors, 377 warnings and
  52 hints**. Full `:app:testDebugUnitTest` completed **1389 tests: 1388 passed,
  1 failed**. The only failure remains `BigScreenTest.bigFirmwareIsCurrent`:
  manifest expects `236b4fc5…16faf2`, while current sketch sources hash to
  `8e59ed07…fcaf82c`. No manifest-only edit or Arduino build was made.
  `:app:assembleDebug` succeeded; APK is 36,304,042 bytes, SHA-256
  `7203EE9B8286E63347FB4ADF093D96E4832500CE1EEB7AD2420D13828545464C`.
  It was not installed or run. `git diff --check` passed. No ADB, USB, ECU,
  vehicle or firmware operations were performed.

## Updater, restore and firmware coordination follow-up (2026-12-19)

- **APK updater range recovery:** malformed `206 Content-Range` responses can
  no longer trigger unbounded recursive restart. A partial download may be
  discarded and restarted from byte zero once; a second invalid range fails
  explicitly. A server that continually lies about the range is bounded to two
  requests rather than exhausting the stack.
- **Updater cancellation/handoff:** `UpdateRunGate` assigns each operation a
  token and keeps the updater busy until blocking download cleanup finishes.
  Cancellation is serialized with installer handoff and is disabled once the
  installer owns the APK. Late completion callbacks cannot release a newer
  operation or clear its UI. If cancellation wins immediately after a verified
  download, the APK remains available and the UI reports that installation was
  cancelled rather than claiming the download was lost.
- **Backup creation:** the database is checkpointed and copied to a private
  snapshot while all `Db` entry points share the same instance monitor. ZIP
  compression runs after the monitor is released, so the snapshot is
  consistent without holding up live polling for the whole archive write. A
  busy checkpoint now fails the backup instead of silently producing a stale
  database. The writer enforces the same entry-count and expansion limits as
  the reader.
- **Backup restore validation:** only members emitted by the backup writer are
  accepted (`forester.db`, the three app-owned preference XMLs, `plate.png`,
  and immediate files under `gauges/` or `defs/`). Traversal, duplicate and
  unknown entries are rejected. Streaming extraction is bounded to 4096
  entries, 128 MiB per file and 512 MiB total. The database must pass SQLite
  `quick_check`, supported user-version checks and required-column validation.
  Historical schemas are version-aware: v1 predates battery/volts; v2/v3 have
  those tables before `battery.info`; `trips.idle_l` is present from v3 and
  `battery.info` from v4.
- **Restore lifecycle/rollback:** restore runs on IO and is non-cancellable
  after user confirmation. The UI keeps its modal open during the operation.
  `EcuService` cancels and joins its service scope, flushes the tracker exactly
  once and waits for `onDestroy` before the database is closed. Every public
  `Db` instance operation and `Db.exclusive` share the same monitor; failed
  replacement rollback remains inside that monitor. Each target is staged in
  its own directory and atomically renamed into place, with a retained old
  inode/copy for rollback. Failed restore restarts a previously running
  service only after rollback completes.
- **Firmware concurrency and ownership:** `FlashOperationGate` serializes the
  two firmware-flashing entry points, so separate driver/port instances cannot
  concurrently flash the same physical device through the two UI flows.
  `openPortWithOwnership` also serializes use of a shared port object, closes
  an unadopted raw connection when an already-open port rejects it, relies on
  usb-serial 3.8.1's self-cleanup after adopted `openInt` failure, and closes
  the port on later setup/reader-start failure. Existing device-level USB
  reservations remain in place.
- **Regression tests:** added invalid-range bounded restart, updater run-token
  cancellation/handoff/stale-completion, backup archive allowlist/path/size and
  historical schema fixtures, synchronized DB monitor coverage, flash gate
  serialization, and raw USB connection ownership/partial setup failure tests.
  All focused tests passed.
- **Validation:** full suite completed **1411 tests: 1410 passed, 1 failed**.
  The only failure remains `BigScreenTest.bigFirmwareIsCurrent`: committed
  manifest expects `236b4fc5…16faf2`, current sketch sources hash to
  `8e59ed07…fcaf82c`. No manifest-only edit or Arduino build was made.
  `:app:lintDebug` succeeds with **0 errors, 377 warnings and 52 hints**;
  `:app:assembleDebug` succeeds. APK is 36,326,057 bytes, SHA-256
  `EFA6905167FC850BAF42D4A415981F3D3F72DF04CEDD967830BCB875EA160720`.
  It was not installed or launched. No ADB, USB, ECU, vehicle or Arduino
  firmware operations were performed.

## BigScreen firmware integrity test: CRLF false alarm resolved (2026-12-19)

- The apparent source mismatch was a checkout line-ending artifact, not a
  changed sketch: the manifest's `236b4fc5…` hash matches the repository LF
  bytes; the `8e59ed07…` value was produced by hashing the same two files with
  CRLF. No firmware rebuild or manifest edit is needed for this correction.
- Removed the Gradle quarantine for `BigScreenTest.bigFirmwareIsCurrent`.
  The test hashes LF-normalized bytes, matching the existing `EspBoxTest`
  approach. `.gitattributes` pins both `hardware/usbscreen/bigscreen/bigscreen.ino`
  and `big_boards.h` to LF on checkout.
- The integrity test continues to verify all seven committed images against
  their manifest entries; no image or manifest bytes are changed here.

## GitHub Actions failure and deterministic ESP image fixture (2026-12-19)

- GitHub Actions run `180` for commit `477c7117f7674b1cfe4c99cab8922bed5c42a9e1`
  was **failure**, not green. The `Release APK` job succeeded, but
  `Модульные тесты (JVM)` failed: 1410 tests completed, 1 failed.
- The failing test was `EspBoxTest.otherImagesAreToldApart`, at
  `EspBoxTest.kt:40`. Its fixture used `listFiles { *.bin }!!.first()`, assuming
  filesystem enumeration order selected a valid merged ESP32-S3 colour-screen
  image. That order is not stable across Windows and Linux; the CI runner chose
  an image for which `FirmwareCheck.ofEsp()` correctly returned `ok == false`.
- Replaced the arbitrary directory-first choice with the explicit, checked-in
  `usbscreen-ws_amoled_143.bin` fixture. No firmware or manifest bytes changed.
- Local validation after the fix: `:app:testDebugUnitTest` **BUILD SUCCESSFUL**;
  1410 tests, 0 failures, 0 errors; `git diff --check` passed. A green GitHub
  Actions run for the fix is still required; local Windows success alone does
  not close the CI failure.

## Upgrade build identity and report identifiers (2026-12-19)

- The experimental branch now uses `versionName = "0.69-upgrade"` and
  `versionCode = 69`, so it installs over the released 0.68 while remaining
  distinguishable in Android package metadata and tester logs.
- Added the missing 0.68 user-facing changelog (media/Zaycev, Internet Radio,
  queue/favourites, artwork bounds and CI mapping diagnostics), plus a concise
  0.69-upgrade entry for the reliability work.
- Saved and manual support reports now include VIN and configured adapter MACs
  by default, with a manual opt-out. Arbitrary BLE sensor MACs, IP addresses
  and USB serials remain scrubbed. Automatic reports explicitly request
  `includeIdentifiers = false`; their pending/retry privacy boundary is intact.
- **Validation:** `:app:testDebugUnitTest` **BUILD SUCCESSFUL**; 1411 tests,
  0 failures, 0 errors, 0 skipped. `BigScreenTest` ran all 14 tests including
  `bigFirmwareIsCurrent`; the manifest source hash and all seven committed
  image hashes matched. No Arduino build, firmware writes, ADB, USB, ECU or
  vehicle operations were performed.

## Review of the branch against field behaviour (2026-12-19)

A read-only review of the transport, session, Learning, log, backup and UI
changes against the released 0.68 and the testers' traces, then corrections.
Nothing was run on hardware; JVM tests and CI only.

- **OpenPort 2.0 on the K-line did not work at all:** the request was written
  with the inbox lock held, and the adapter's reply to its own transmit is
  parsed by the USB reader thread, which needs that lock for the echo records
  that come before the reply. Every request timed out and retired the
  transport. The bookkeeping stays under the lock, the write does not.
- **OpenPort CAN was retired on every unanswered request.** Ordinary silence
  after a fully sent request no longer retires the receive stream; a response
  that began and did not finish, a request that could not be sent whole, a
  pending timeout and exceptions still do.
- **A corrupt K-line frame gets its one repeat back** (init, a proven chunk,
  the Learning step-down), as in 0.68. Over CAN and for refusals nothing is
  resent. Request-size learning is not started by a corrupt frame.
- **The first ELM count probe may time out without retiring the link:** the
  plain request is tried once, as in 0.68. A missing prompt at any other moment
  still retires the transport.
- **The Learning detour from CAN to the K-line keeps the last values** on the
  dash for 12 s (`LEARNING_DETOUR_HOLD_MS`). Without it the detour's
  «connecting» cleared the gauges after 2 s as a lost link and could queue an
  «ECU silent» log upload.
- A retired K-line is reopened on the bus the ever-growing `busIdx` names
  (`busIdx % buses.size`); before, after a bus rotation it reopened the whole
  adapter under a «CAN exchange incomplete» message.
- Learning: an adapter failure in the middle of a read is asked once more
  before the partial reading is shown, as a closed link always was.
- The Learning detour to the K-line is asked for only when a refusal of CAN hits
  what the reading needs: IAM, the first A/F bank, the axes, or the table at its
  own address. A refused second bank, or the table at the guessed address
  (0x14 after IAM without `E173`), no longer starts it.
- `DtcScreen` no longer logs «read failed» when the screen is simply left
  (`CancellationException` is rethrown).
- Report texts tell the truth again: the saved exchange log does include the
  VIN and adapter MAC (the hint said they were hidden); the automatic upload
  stays anonymized (its hint said identifiers were included); a log file over
  the receiver's limit is said with its size, not «could not read the file».
- Before Android 10 a report that cannot go into the public Downloads (no
  storage permission is asked for anywhere) is saved into the app's own
  external Download folder instead of failing.
- Routing: arriving clears the route through `clear()`, so a rebuild still in
  flight cannot bring it back. Updater: a cancel that wins right before the
  install handoff always ends with «file kept», never a stuck «cancelling».
- English: every display string of the branch has its line in `en.tsv` again
  (29 were missing, 3 described the old identifier policy).

- **Not changed, for the owner to decide:** the restore of a backup is not
  sealed against a service restarted mid-restore or a late preferences write
  (suspected, not reproduced); flashers catch `Exception` only, so an `Error`
  leaves `FlashState.Working`.
- **Validation:** no Gradle build was run on the reviewing host; the corrections
  are compiled and tested by GitHub Actions on the `upgrade-review` branch.
  Vehicle checks still required: OpenPort 2.0 K-line and CAN, an ELM327 on CAN,
  and «Обучение» over CAN with the K-line detour.
