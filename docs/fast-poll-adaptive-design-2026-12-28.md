# Adaptive Fast Poll — design note

**Status:** proposal for review; no production behavior changed.  
**Scope:** K-Line SSM2 continuous polling (`A8 01`) when optional watched/RomRaider addresses are added to the regular ECU stream.  
**Reference research:** CarPulse beta29 `StreamLoad` / `StreamExtras` behavior, reviewed 2026-12-27. The useful design principle is to preserve the known-good base Fast Poll while probing optional extras separately; this note does not assume CarPulse's internal limits or retry timings apply to SubiDash.

## 1. Current SubiDash behavior

- `EcuService.kt` refreshes the ECU watch and, when its addresses have answered an individual `A8 00` read, appends addresses not already in the base `addrs` list to `fastAddrs` (`1621–1648`).
- It starts one `A8 01` stream for the combined `base + extras` list. If `startStream()` returns false, Fast Poll is disabled for the current connection (`1641–1648`).
- If the stream starts but no first frame arrives within the 1.5-second receive window, the current path stops it and disables Fast Poll when no stream frame has ever been seen (`1650–1667`). It does not retry the known-good base list without extras.
- `SsmClient.startStream()` is K-Line-only and validates the response framing/length before forwarding stream values (`1002–1018`). `KLineTransport.startStream()` returning true means the request was sent; it is not proof that the ECU accepted or will answer it (`SsmClient.kt:342–359`).
- `SsmClient.ecuReadLimit` is learned from failed/successful ordinary `A8 00` reads (`846–901`). It is not a proven `A8 01` stream-size limit and must not be reused as one.
- `StreamRestarts` tracks repeated silent stream restarts per ROM and drive (`EcuService.kt:3198–3284`). Optional-extra probing must not consume this ECU-mute budget when the base stream would still work.
- When Fast Poll is off, the existing `SlowPoll` path retains a hot set and rotates the rest (`service/SlowPoll.kt`). Its cadence, value-age behavior and ROM-specific `alsoEvery` set must remain intact.

## 2. Proposed behavior

1. **Keep two explicit address sets:** `baseStreamAddresses` (the existing, selected ECU read closure) and `extraStreamAddresses` (only watched addresses that have already returned a valid individual `A8 00` response). Preserve order and de-duplicate without changing the base order.
2. **Probe the combined stream first** when extras are present. Do not add an extra address merely because it exists in a definition or ActiveOBD catalogue; it must have the existing independent positive-read evidence.
3. **If the combined stream is refused or remains silent before its first valid frame, stop it cleanly and make one bounded base-only attempt.** This is the key fallback missing today. Do not repeatedly retry the same combined list on every poll tick.
4. **If base-only succeeds, keep Fast Poll active for the base set.** Keep optional extras outside the continuous stream and service them through the existing ordinary/SlowPoll path. Their failure must not disable the base stream.
5. **If base-only also fails, use the existing plain-request fallback and existing per-ROM restart policy.** Only a failed base-only attempt may contribute to the existing ECU stream-silence classification. A combined-list failure alone is an extras/list compatibility result, not proof that the ECU cannot stream.
6. **Preserve failure distinctions.** A local precondition/transport refusal, an adapter I/O failure, a timeout with a live line, a passive/foreign tester, and a valid stream frame are different outcomes. Do not turn them all into “ECU does not support Fast Poll.”
7. **Keep all decisions connection- and ROM-scoped.** Do not copy a stream-extra limit from another ROM (for example `4D42594006` to `6202154007`), and do not infer an ECU address limit from one timeout.

## 3. Invariants

- No changes to the existing selected RomRaider parameter set, formula/dependency closure, ECU/TCU separation, or the approximately 140-parameter user watch configuration.
- No splitting of multi-byte values or dependency groups to make a stream fit.
- No use of ActiveOBD static descriptors/AA metadata as automatic stream extras or proof of ECU support.
- Preserve `StreamRestarts`, TCU interleave/gap behavior, passive-line handling, Learning detours, cancellation/session ownership, and existing SlowPoll cadence.
- A stale or unrequested value must not be refreshed merely because its cached byte is included in a composed snapshot.
- No adapter retry after an uncertain partially transmitted exchange unless the transport has been safely retired/reopened by the existing lifecycle.

## 4. Required tests before implementation is accepted

- Combined stream returns a local refusal, base-only stream succeeds: base Fast Poll remains active; extras stay outside it.
- Combined stream sends but produces no first frame, base-only stream succeeds: same result, with one bounded probe only.
- Combined stream succeeds: both base and independently validated extras decode in exact request order.
- Base-only stream fails: existing plain-request fallback occurs; no false success and no repeated combined probes.
- An extra address has no positive individual `A8 00` read: it is never appended to the stream.
- A multi-byte definition and its dependencies remain an indivisible ordered group.
- ROM changes invalidate any cached extra-stream decision; a decision from one ROM cannot affect another.
- Passive/foreign traffic and adapter I/O errors do not increment the ECU-mute restart count.
- TCU interleave and Learning K-Line detours stop/restart the stream without losing the base/extra decision or displaying stale values as fresh.
- Fast Poll disabled by the user still follows the current SlowPoll/ordinary-read behavior unchanged.

## 5. Open questions before coding

- Which exact K-Line result types are available at the stream-start boundary? `startStream()` currently returns `Boolean` and may throw `IOException`; the caller needs to preserve this distinction rather than infer ECU refusal from a boolean.
- What bounded timeout should distinguish a combined-list miss from an ordinary restart silence? The current 1.5-second receive window is existing behavior, not yet a justified adaptive-probe policy.
- Should a successful base-only stream retry optional extras later in the same connection, only after a watch-list change, or not until the next connection? Prefer the least disruptive policy and avoid periodic failed probes.
- How should a stream-extra decision be persisted, if at all? Default to in-memory, exact-ROM/session scope until repeated real captures justify longer persistence.

## 6. Implementation boundary

This is a design-only checkpoint. No production source, tests, polling configuration, APK, adapter settings, or vehicle state were changed for this proposal. Implementation should begin only after the user reviews/approves the behavior and the open questions are resolved.
