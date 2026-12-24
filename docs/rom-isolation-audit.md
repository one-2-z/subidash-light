# ROM isolation audit — Learning and custom ECU parameters

This document records application-side findings only. It does not establish that a physical ECU supports a requested address or returns a meaningful value. Captured bytes are cited separately in `rom-52421a4007-learning-kline-capture.md`.

## Learning result isolation

- Persisted Learning results are filtered by the current or last known ROM ID in `LearningTab.kt` / `LearnedValues.kt`.
- `LearnedValuesRomIsolationTest` covers keeping results from `52421A4007` out of `6202154007` and retaining the last known ROM while disconnected.
- The `52421A4007` K-Line capture contains four rising AF thresholds: `4.5, 10, 22, 60`.
- The historical `52421A4007` CAN `FIXED` fallback and generated `learning_axes.json` entry had only three. The current source now uses four for `52421A4007` in `tools/romraider/build_learning.py`, `app/src/main/assets/learning_axes.json`, and `LearnedValues.kt`.
- `6202154007` remains at its own three thresholds. No fourth value is copied across ROMs.

## Custom ECU RAM parameter scope

### Previously proven leakage

The previous implementation stored every `CustomParam` in one global JSON list with no ROM key. `RomRaider.available()` appended every custom definition to every engine ROM, and the watch builder included every custom definition in formula dependencies. `EngineGuard` also selected custom role overrides from the same global list. A watched custom ECU address could therefore be polled on a different live engine ROM; a custom IAM/FBKC/FLKC role could also be applied there.

Evidence from the pre-scope source:

- `data/CustomParams.kt`: the KDoc describes ECU RAM addresses for ROMs missing from the base; the JSON model previously had no ROM property.
- `ssm/RomRaider.kt`: `available()` appended the whole custom list for each engine ROM.
- `service/EcuService.kt`: the watch definition builder included all custom definitions; selected watch IDs were intersected with the current `avail` list before requests were built.
- `service/EngineGuard.kt`: custom roles were merged without a ROM predicate.
- `ui/CustomParamsUi.kt`: the UI describes these as the driver's own ECU addresses and gives a firmware/ECU-specific example (`572`).

This proves app-side request construction, not ECU acceptance or response correctness.

### Current scoped behavior

- `CustomParam` now has an optional `romId` JSON field. It is normalized to uppercase and matched case-insensitively.
- Missing `romId` remains `null`, meaning legacy/global. Existing settings are not silently migrated or assigned to a guessed ROM. Explicit global scope is stored as `"*"`, keeping it distinguishable from legacy entries.
- New custom parameters created while connected default to the current ROM; when no ROM is known they default to explicit global `"*"`. The editor offers legacy-global, explicit `All ROMs`, current-ROM, and saved-ROM scope choices.
- The list labels unscoped legacy definitions as `Все ROMы (legacy)` so their global effect is visible; explicit global entries are labelled `Все ROMы`.
- `RomRaider.availableBase()` exposes current-ROM base definitions without custom parameters; `RomRaider.available()` appends only legacy/global `CustomParams` plus entries scoped to that ROM.
- User RomRaider `<parameter>` and `<switch>` definitions may now carry the app-specific `rom="52421A4007"` attribute (comma-separated IDs are accepted). Missing `rom` preserves the old global behavior. Scoped standard definitions overlay the global catalogue only for matching ROMs; calculated definitions and their dependencies resolve against that same merged current-ROM catalogue. A later global definition supersedes an earlier scoped definition of the same ID; a later scoped definition supersedes the global definition only on its listed ROMs. `<ecuparam>` keeps its existing nested `<ecu id="...">` address scoping.
- The ECU watch's formula dependency universe is the same ROM-filtered `avail` list, not the full all-ROM base database. The custom-parameter editor validates against `availableBase()` when editing a definition scoped to the live ROM; global or different-ROM scopes use the full merged catalogue and show a warning. Runtime still resolves dependencies only through current-ROM `avail`.
- `EngineGuard` filters `CustomParams` role overrides by ROM and refreshes roles when custom definitions, user RomRaider definitions, or the live ROM changes.
- `EcuDefs.roles(romId)` now overlays ROM-specific role assignments (`role@ROM`) on legacy global role keys. New assignments made while connected are ROM-specific; removing one masks a legacy-global role for that ROM only, while removing a ROM override reveals the legacy fallback. Existing `role -> parameter id` settings remain global and are labelled as legacy/global in the UI; they are not silently migrated because no ROM provenance was stored.
- Cached custom values are discarded when a definition/scope/role changes or the engine ROM changes; on a ROM switch the old and new engine-parameter IDs are removed from the shared value map before new polling. `Watch.refresh()` also discards old/new available IDs when user definition files or logger profile changes, preventing stale values after an address is edited or removed. `Watch.clear()` evicts the watch's current `avail` IDs and resets its cached init/catalogue/selection state when switching transport/unit.
- The global `watchIds` preference is unchanged. A scoped definition absent from another ROM's `avail` list cannot enter that ROM's polling addresses through the existing availability intersection.

Legacy definitions remain global until the user explicitly binds them to a ROM in the editor. This preserves existing settings and avoids inventing provenance. Formula-only definitions may still be global by explicit choice; formula dependencies are checked against the selected scope's custom definitions and current-ROM available base parameters at runtime. Editing a legacy entry while connected exposes a `Текущий ROM` scope choice so the user can bind it without recreating the definition.

## Capture provenance: 52421A4007

See `rom-52421a4007-learning-kline-capture.md` for raw request/response references and qualifications. Key boundaries:

The source gzip archives are available in the user's adjacent `SubiDash Light logs-20261215T144820Z-1-001` folder outside this repository. Their SHA-256 hashes were independently rechecked against the capture notes; see `diagnostic-evidence-matrix.md` for the claim-by-claim classification and the limits of each evidence type. The imported XML and ECUFlash BIN named by the Dec 12 log were not found in that archive or project workspace and remain unavailable for independent content review.

- P90 was read and answered; E31 is a loaded fallback definition, not a live read in this capture.
- E44–E47 each returned a four-byte response.
- Three axis A8 blocks and four 64-address FLKC sparse-table reads returned data over K-Line.
- The final CAN A8 request appears twice as identical textual `CAN TX` records (source lines 3348 and 2829); only the first has adjacent adapter submit/completion records. Neither has a corresponding ECU RX frame, so this is not a successful CAN read or proof of two distinct ECU requests.
- The XML definitions were user-supplied and adapted from another ROM. The captured P90, E44–E47, three axis blocks and four sparse FLKC blocks have live response evidence; that validates returned bytes for those reads, not all 43 imported definitions or their semantic labels/scaling.

The separate Dec 5 ELM327/CAN transcript replay fixture is documented in `rom-52421a4007-elm-can-capture.md`. Its 40 command/response rows match the first source-log occurrence for each command; it tests the production ELM/SSM parser path using a test adapter, not a live ECU session. Its user ECUFlash axes file is labelled for `52521A4007`, despite the live `AA` identity reporting `52421A4007`; do not infer calibration semantics from this replay.

## ROM identity, bus selection and capability provenance

- `SsmClient.init` parses the live SSM identity response: SSM ID from bytes 1–3, ROM ID from bytes 4–8, capability bytes thereafter (`app/src/main/java/com/o2z/subidash/light/ssm/SsmClient.kt:820-843`). `initDetailed` validates the transport framing and expected positive init response code (`FF` on K-Line or `EA` on CAN), and selects the corresponding `BF`/`AA` init command. This live response is the runtime ROM identity source.
- `EcuService.sessionBuses` selects transport from the user's `Repo.settings.bus` (`EcuService.kt:129-135,1161`): `auto` (default, `Repo.kt:528-531`) tries K-Line then CAN; explicit `kline`/`can` constrain it. The shared-line policy is separate (`Repo.kt:538-544`). The bus preference does not identify a ROM.
- `Repo.settings.lastRomId` is written after a live ECU init and used to reset per-car state on change (`EcuService.kt:1900-1908`); it is not a ROM selector or source of live ECU identity (`Repo.kt:617-619`). `EngineId.detect` uses live ROM ID first, then `ecu_ids.json` / byte heuristic, and saved engine-model inference only when live init is absent (`EngineId.kt:113-153,164-169`).
- Current `ecu_ids.json` has no exact `52421A4007` entry. It has `6202154007` as JDM Legacy 2.5i 2008 AT and `52521A4007` as ADM Liberty 2.5i 2008 MT (`RomRaider.kt:487-499`; asset `app/src/main/assets/ecu_ids.json`). Therefore the captured `52421A4007` identity falls through to the byte heuristic (EJ25, non-turbo; `EngineId.kt:113-134`); the capture's MT vehicle setup is user-selected metadata, not a ROM-database detection result.
- Current `romraider_ssm.json` has zero extended-parameter entries for `52421A4007`, 42 for `6202154007`, and 42 for `52521A4007` (the asset's `ecuparams[].r` keys). `RomRaider.availableBase()` uses the exact live ROM, with a sibling fallback only when the first seven and final two hex digits match (`RomRaider.kt:350-368,377-383,420-425`); `52421A4007` is not a sibling of either `6202154007` or `52521A4007`.
- `EcuCaps` forced capability bits are keyed by uppercase ROM ID and applied only when they match the live init ROM (`Repo.kt:261-264`; `EcuCaps.kt:14-31,61-72`). `learning_axes.json` also has separate exact keys: `52421A4007` uses E2TB102L AF/RPM/load addresses `0x0C6818/0x0CB5A4/0x0CB588` with counts `4/7/7`; `6202154007` uses E2SB001K `0x0C6780/0x0CB53C/0x0CB520` with counts `3/7/7`.
- `EcuService` keeps the raw ECU init in `Repo.ecuInitRaw` and the per-ROM forced-bit copy in `Repo.ecuInit` (`EcuService.kt:1418-1434`). Live init capability bits feed `EcuParams` polling selection (`EcuParams.kt:129-145`) and the base RomRaider availability filter (`RomRaider.kt:351-356,416`). User-forced `EcuCaps` bits are a separate per-ROM override. The Dec 12 capture contains live init bytes; it does not prove any forced override was present.
- `EcuCaps.hidden()` now requires the raw init ROM to match the currently published applied init; the normal connection loop clears both init flows before attempting a new connection. The capability dialog also refreshes when user RomRaider definitions change, rather than keeping a stale hidden-sensor list.
- New `EcuCapsRomIsolationTest` and `RomRaiderRomIsolationTest` cover exact-ROM forced bits, immutable capability application, capability grouping, the 524-vs-620 extended catalogue boundary, sibling fallback, formula dependency address selection and watch-cache eviction. `EcuDefsRoleRomScopeTest` covers legacy/global fallback, per-ROM overrides and masking. `RomRaiderXmlTest` now covers ROM-scoped standard/switch overrides and later-file precedence.

### Remaining global XML override surface

Historically, RomRaider XML `<parameter>` / `<switch>` overrides merged globally by parameter ID, while `<ecuparam>` address entries were explicitly per-ROM. The parser now supports an explicit `rom` attribute for standard parameters and switches, but old files remain global until their owner edits them. The Dec 12 log confirms that `test-52421A4007-from-52521A4007.xml` was imported and added 43 definitions, but the XML source content is not present for an independent audit. Its filename shows it was adapted from `52521A4007`; do not infer that every imported entry is valid for `52421A4007`. Its actual scope and correctness remain UNKNOWN until that XML is recovered and inspected.

An unscoped legacy `<parameter>` / `<switch>` remains an explicit shared definition and can still replace a same-ID base definition on multiple ROMs. Whether the imported 524-from-525 file actually changes either 524 or 620 depends on its unavailable XML contents and overlapping IDs, which remain UNKNOWN. Legacy role mappings also remain global until explicitly overridden or masked per ROM; new role assignments are ROM-scoped. No existing file or preference was silently assigned a ROM.

## Validation

`CustomParamsRomScopeTest` covers legacy JSON compatibility, explicit-global and exact-ROM filtering, scoped custom roles, JSON round-trip, and cache invalidation IDs. `LearnedValuesRomIsolationTest` covers persisted Learning isolation. The extracted watch-selection and cache-eviction functions are exercised by `RomRaiderRomIsolationTest`; `Watch.clear()` now also nulls its init and catalogue so a later refresh cannot revive the prior unit. After this step, `:app:testDebugUnitTest --rerun-tasks` completed with 1,444 tests, 0 failures, 0 errors, and 0 skipped. `git diff --check` also passed. These are JVM/unit checks; a physical ECU session and Samsung Galaxy S21 smoke test remain outside this step.
