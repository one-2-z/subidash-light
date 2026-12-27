# ActiveOBD 3.8.6 — capability gates versus SSM2 A8 address selection

Date: 2026-12-27  
Target: ARM32 Dart AOT in `libapp.so`  
Method: bounded static cross-check of retained A32 disassembly, caller traces, class/object identity, and existing SSM2 A8 evidence. No binary or application changes; no runtime, Bluetooth, or ECU interaction.

## Result

**No direct dataflow edge was found from C59 capability metadata (including `Mode44`, AA-derived response fields, flag arrays, or the nested Map) into the SSM2 A8 address-list selector in the inspected paths.** The A8 request builder selects an address-word list from a request-context Map keyed by the numeric register key. The ECU/CVT header selectors use fields on the separate C5A `ObdConnection` receiver. C59 fields gate sub-branches inside capability acquisition and receive the acquired capability results; the earlier `0x5CECFC` preflight uses two caller-provided objects and is a separate stage.

There are three confirmed gating/selection mechanisms in this area, and they must be kept distinct:

1. **Preflight before capability acquisition:** `0x5CECFC` reads two caller-provided state/session objects, performs candidate checks and may allow `0x5CA0E8` to acquire/rebuild the model. Its second argument is not the newly allocated C59 model. It does not select an A8 address list.
2. **C59 sub-branch gates inside acquisition:** `0x5CA0E8` reads C59 `+0x27`, `+0x37`, and `+0x1B` to decide whether particular capability-acquisition branches run. It does not pass those values into the A8 address-list selector in the inspected path.
3. **C5A ECU/CVT header selection:** `0x5A1E80` and `0x5A2400` derive header index pairs from raw C5A fields. The shared cache-miss guard `0x5A196C` also reads C5A fields. This chooses an `ATSH00` header request, not the A8 `ecuReg` address-word list.

The evidence establishes independent object flows and the absence of a direct edge in the bounded call paths. It does not rule out an indirect relationship through uninspected dynamic code or shared upstream properties on C5A.

## Object identities and acquisition flow

**CONFIRMED — C59 and C5A are different objects.** In `0x5CA0E8`, the call at `0x5CA14C` invokes `0x5CC2B8`; the returned allocation is saved as the capability model. `0x5CC2B8` allocates C59 through `0x5CECF0`, whose class-owned allocation stub and tag identify class `Yx`, CID `0xC59`. Its incoming connection argument is C5A, a separate `ObdConnection` object. At both `0x5CC2B8` calls to `0x5CE064`, the caller forwards C5A and the newly allocated C59 in separate argument registers. `0x5CE064` saves them separately as `[fp-0x4c]` (C5A) and `[fp-0x50]` (C59).

At `0x5CE0B4`, `0x5CE064` calls `0x5A1E80` with C5A as receiver. The C59 argument is saved separately and is not the receiver. The CVT selector call at `0x5CE230` likewise receives C5A; the later calls at `0x5CE578` and `0x5CE650` also reload C5A from `[fp-0x4c]`. This register flow is visible in `AOT_5ce064_capability-command-construction.asm.txt` and is summarized in `supplemental-outer-model-identity-and-catalog-boundaries.md` §1 and §4.

## What the actual A8 address-list selector reads

**CONFIRMED — numeric key → request-context Map → selected descriptor/list → Bz `+0x27`.** The retained SSM2 trace identifies this chain:

1. Sensor/request callers pass a numeric register key in `r2` to `0x5A2638`; the async wrapper calls `0x5A26E0` and later folds the decoded response through `0x3166C4`.
2. `0x5A26E0` uses the numeric key as a lookup key in its request context. The documented lookup sites use request-context fields `+0x17`, `+0x13`, and dependency Map `+0x27`.
3. On a cache miss, it selects a request descriptor and reads the descriptor's `+0x03` context object and `+0x1B` GrowableList.
4. It passes the selected context and list to `0x316BAC`. That builder initializes a distinct Bz request object (CID `0xC70`), stores the context at `Bz+0x0B`, and stores the selected address-word GrowableList at `Bz+0x27`.
5. The A8 response decoder `0x4FCE40` obtains its byte count from `List.length(Bz+0x27)`.

The `SSM2.ecuReg` catalog provides the numeric register keys and separate descriptor metadata (`rsize`, `bytenr`, `bitnr`, formula). `rsize` is used in cache/context eligibility checks in `0x5A26E0`; it is not passed to `0x316BAC`, stored in Bz, or used as the E8 parser count. The parser count is the selected list length.

Primary source: `ReverseAOBD/evidence/ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md` §§2–3 and the raw ARM32 body references recorded there. The bounded SSM2 runtime-mapping audit further states that the IA catalog descriptor instance → A8 caller/key edge remains unresolved for some dynamic callers; do not claim that every catalog row is directly passed through this path.

## Capability and selector candidates

### C59 flag arrays

**CONFIRMED — C59 sub-branch gate; no A8 selector consumer found.** The cached JSON parser maps:

- `PIDFlags` → C59 `+0x27`, `Ky` (`List<bool>`, capacity argument 44, resulting capacity 1408);
- `VDCExtPIDFlags` → C59 `+0x37`, `Ky` (`List<bool>`, capacity argument 4, resulting capacity 128);
- `ECUExtPIDFlags`, `CVTExtPIDFlags`, and mirror arrays to other C59 fields/types as documented in the parser crosswalk.

The live acquisition body `0x5CA0E8` reads C59 `+0x27` and `+0x37` at `0x5CA198–0x5CA1B0`, and reads them again at `0x5CA3BC–0x5CA3D0`; it also checks C59 `+0x1B` at `0x5CA3D4–0x5CA3DC`. These values influence whether particular capability-acquisition branches run. The actual producer of C59 `PIDFlags` and `VDCExtPIDFlags` remains unresolved in the live path.

Separately, the earlier gate `0x5CECFC` is called by `0x5C03B8` at `0x5C07EC`. It receives two different objects: first argument `+0x27` is compared with Dart `true`; second argument owns candidate lists at `+0x43/+0x47` and `+0x4B/+0x4F`, with `+0x27/+0x2B` used as null guards. It issues paired `0x314D28` requests with argument tuples `F1 82 22` and `F1 00 22`, awaits their response objects, and dispatches on the candidate runtime classes using response field `+0x23`. The caller skips `0x5CA0E8` on a true result and invokes it on the normal false result. The second preflight object comes from `[[fp-0x6C]+0x13]` in `0x5C03B8`; the preflight report explicitly establishes that it is not the newly allocated C59 model. No direct edge from either preflight input/candidate list to the SSM2 A8 request-context Map/list selection was found. See `supplemental-5c03b8-5cecfc-preflight-gate.md` §§1–3.

No load of these C59 list fields is present in the documented `0x5A26E0` request-context Map lookup or selected-list handoff. Equal offset `+0x27` is coincidental across three different objects: C59 `PIDFlags` (`List<bool>`), the A8 request-context dependency Map, and Bz's selected address-word list (`GrowableList<int>`). Their object bases, roles, and element types differ.

### AA response-derived values

**CONFIRMED — AA response data populates C59; no selector edge found.** In `0x5CE064`, the ECU-labelled command result is sliced and stored at C59 `+0x43` and `+0x47`; the CVT-labelled result is sliced and stored at `+0x4B` and `+0x4F`. The parser crosswalk associates these with `CapsVer`/`ECUID`/`ECUSYSID`/`TCUID`, subject to the documented `CapsVer` offset discrepancy. Additional ECU/CVT-labelled response prefixes populate C59 `+0x1B` and `+0x1F` through the `Jy` wrapper.

These are assignments into the C59 output model. The ECU/CVT selector calls are separately made with C5A as receiver (`0x5CE0B4` → `0x5A1E80`; `0x5CE230` → `0x5A2400`). The selectors inspect C5A `+0x23` bit 3. No dataflow from the C59 AA-derived String fields to those selector inputs, or from those C59 fields to `0x5A26E0`, was found.

### C5A ECU/CVT selector and shared guard

**CONFIRMED — these are real selectors, but they operate on C5A.** `0x5A1E80` (ECU category) and `0x5A2400` (CVT category) inspect C5A `+0x23` bit 3 and produce index pairs:

| Selector | C5A `+0x23` bit 3 clear | Bit 3 set |
|---|---:|---:|
| ECU `0x5A1E80` | `0x7A2` | `0x7E0` |
| CVT `0x5A2400` | `0x7A3` | `0x7E1` |

Both pass through cache helper `0x5A18A0`. On a cache miss, guard `0x5A196C` checks C5A `+0x27` bit 3. If clear, it additionally requires C5A `+0x2B/+0x2F` to equal `(6,0)` or `(8,0)` and the requested pair to be `(0x7E0,0)`. If C5A `+0x27` bit 3 is set, those additional checks are bypassed. The accepted pair is formatted by `0x314818` into an `ATSH00` header String.

The selector bit at C5A `+0x23` and guard bit at C5A `+0x27` are distinct raw connection-object fields. Their semantics are unknown. Neither is a C59 field. The cache key is the 64-bit index pair at isolate state `+0xC60`; a cache hit skips the miss-guard operation.

**CONFIRMED — one C59 metadata field is copied into the C5A selector input.** The parsed capability object at outer-state `+0x13` is C59 (CID `0xC59`). In `0x5C03B8`, the code reads its `+0x73` value at `0x5C0760`, then passes that value in `r2` and the C5A connection object in `r1` to setter `0x3FACF4` at `0x5C077C`. The setter compares `C5A+0x23` with `r2` and, when different, writes `r2` to `C5A+0x23` and invalidates the cached pair at isolate state `+0xC60` (`0x3FACF4–0x3FAD14`). The parser crosswalk labels C59 `+0x73` `FuelType`; the live acquisition path initially stores the incoming context's `+0x23` into C59 `+0x73` at `0x5CCAAC`. Thus the field value flows `incoming context+0x23 → C59+0x73 → C5A+0x23 → bit-3 ECU/CVT header selection`. The meaning/encoding of the copied value and whether the FuelType label captures its runtime semantics remain **UNKNOWN**.

This is a real capability-model-to-connection-selector edge, but it reaches the **header index selector** (`0x7A2/0x7E0` or `0x7A3/0x7E1`). No edge from this field to the numeric-key request-context Map or selected address-word list inside `0x5A26E0` was found. Therefore it does not change the bounded conclusion about A8 address-list selection.

Primary source: `ReverseAOBD/evidence/ecu-cvt-header-selection-5a1e80-5a2400.txt`. The `0x5CE064` register setup is independently visible in `AOT_5ce064_capability-command-construction.asm.txt`.

### Mode44 and C59 nested Map

**CONFIRMED — two distinct C59 producers; no A8-list edge found.** The async result stored at C59 `+0x63` comes from `0x5B6D3C`, called with C5A as its sole explicit object argument at `0x5CA48C–0x5CA4A8`. The inspected body of `0x5B6D3C` does not load C59 `+0x3F`.

The separate 28-callback path populates the object at C59 `+0x3F`: `0x5CA75C` invokes callbacks through `0x5CB49C`; `0x5CB49C` preserves C59 and calls `0x3F8C34`; `0x3F8C34` explicitly loads `[C59+0x3F]` and forwards it to the collection mutation helper `0x3F8C74`. The callback wrapper carries selector string `FetchSequenceMode44Command`, but its final dynamic target and value semantics remain unknown.

The 27 decoded string keys overlap with 27 keys in the `Mode44` JSON object. This is a key-name comparison only. The `+0x63` result and `+0x3F` Map have separate producer paths, and no Map→Mode44 edge is present in the inspected call graph. No direct path from either producer into the A8 request-context Map/list selection was found.

Primary source: `supplemental-mode44-vs-nested-map-producer-separation.md`, especially §§1–3.

### C5A `+0x33` resolver helper `0x5B5640`

**CONFIRMED — separate range/cache/predicate path; not the SSM2 `ecuReg` list selector and not the LA/SSM4 mirror reader.** Resolver `0x5C69B8` iterates its input `+0x4F` GrowableList and calls `0x5B5640` with the helper object loaded from `ObdConnection+0x33`. That child/helper object is treated as a range/predicate request record. Its cache helper `0x5B7BB4` uses the helper object's `+0x03` as a request identifier with internal service selector `0x3E` through `0x31464C` / `0x5A15A0`; `0x5B5640` performs range checks and converter/callback dispatch on its own helper argument fields.

This path is distinct from the SSM2 A8 builder `0x5A26E0` (service selector `0xA8`) and from the LA/SSM4 mirror callers `0x5C6E40` / `0x5C7F24` that also use `0x5A26E0`. The global 45-row catalog and the child object passed to `0x5B5640` have not been proven to alias. No direct path from `0x5B5640` or its internal selector `0x3E` to the SSM2 `ecuReg` request-context Map/list selection was found.

Primary sources: `ReverseAOBD/docs/request-response-pipeline.md` §§2–3 and `ReverseAOBD/docs/capabilities-emulation.md` §§145–151. The latter explicitly distinguishes the global 45-row catalog, C5A `+0x33` child, and helper argument.

## Evidence matrix

| Candidate | Proven consumer / role | A8 address-list selector edge | Assessment |
|---|---|---|---|
| C59 `PIDFlags` (`+0x27`) | `0x5CA0E8` sub-branch gate | None found in inspected `0x5A26E0` path | **CONFIRMED acquisition gate; A8 relationship UNKNOWN / unsupported** |
| C59 `VDCExtPIDFlags` (`+0x37`) | `0x5CA0E8` sub-branch gate | None found | **CONFIRMED acquisition gate; A8 relationship UNKNOWN / unsupported** |
| Other C59 flag/extension/mirror arrays | Parser fields; several producers unresolved | None found | **UNKNOWN** |
| C59 AA-derived `+0x43/+0x47/+0x4B/+0x4F` | Stored from ECU/CVT-labelled AA command responses | None found | **CONFIRMED C59 assignment; no selector edge found** |
| C59 `+0x1B/+0x1F` AA-derived wrappers | Stored from ECU/CVT-labelled response prefixes; `+0x1B` also read by an acquisition sub-branch gate | None found | **CONFIRMED source/store; no A8 edge found** |
| C5A `+0x23` bit 3 | ECU/CVT header selector input | Not the `ecuReg` list selector | **CONFIRMED header selection** |
| C59 `+0x73` (`FuelType` parser label) | Copied by `0x5C03B8` / `0x3FACF4` into C5A `+0x23`; read by the header selector | No edge to the A8 request-context Map/list found | **CONFIRMED metadata→header-input edge; field semantics UNKNOWN** |
| C5A `+0x27` bit 3, `+0x2B/+0x2F` | `0x5A196C` cache-miss header guard | Not the `ecuReg` list selector | **CONFIRMED header guard** |
| C59 `Mode44` (`+0x63`) | Result from C5A-driven `0x5B6D3C` | None found | **CONFIRMED producer; A8 relationship UNKNOWN** |
| C59 nested Map (`+0x3F`) | 28 callback updates via `0x3F8C34/0x3F8C74` | None found | **CONFIRMED producer; A8 relationship UNKNOWN** |
| C5A `+0x33` child / `0x5B5640` | Range/cache/predicate resolver; internal selector `0x3E` | None found | **CONFIRMED separate request path; not proven A8 applicability** |
| A8 request-context Map/list | `0x5A26E0` key lookup and selected descriptor context/list | Directly feeds `0x316BAC` → Bz `+0x27` | **CONFIRMED address-list selection path** |

## Bounded conclusion and limits

Within the inspected A32 caller/callee paths, the address-list selector is driven by the numeric request key and its request-context Map/descriptor/list. The ECU/CVT header selector is driven by C5A fields; C59 `+0x73` is copied into C5A `+0x23` and therefore participates in that header selection. The earlier `0x5CECFC` preflight gates whether capability acquisition runs; C59 fields gate sub-branches within acquisition and receive the acquired capability data. No direct caller/callee, receiver, argument, captured-closure, or field-load/store edge was found connecting C59 `Mode44`, AA-derived fields, flag arrays, nested Map, or `+0x73` to the selected A8 address-word list.

This is a bounded negative result. It does not prove that no indirect or dynamically dispatched relationship exists elsewhere. In particular, the final callback target behind `FetchSequenceMode44Command`, the live producers of some C59 arrays, and some dynamic SSM2 register-key producers remain unresolved. Do not convert this report into a PID applicability mapping or infer A8 addresses from C59 flag positions.

## Source artifacts

- `diagnostics/samsung/caps-capture-2026-12-26/AOT_5ca0e8_live-capability-acquisition.asm.txt` — preflight reads and capability acquisition continuation; especially `0x5CA198–0x5CA1B0`, `0x5CA3BC–0x5CA3DC`, and `0x5CA46C–0x5CA4A8`.
- `diagnostics/samsung/caps-capture-2026-12-26/AOT_5ce064_capability-command-construction.asm.txt` — separate C5A/C59 arguments and ECU/CVT selector calls; especially `0x5CE078–0x5CE0B4`, `0x5CE128–0x5CE160`, and the later CVT branch.
- `diagnostics/samsung/caps-capture-2026-12-26/supplemental-outer-model-identity-and-catalog-boundaries.md` — C59/C5A identities, parser field types, preflight and selector boundaries (§§1, 3–4).
- `diagnostics/samsung/caps-capture-2026-12-26/supplemental-json-field-provenance-crosswalk.md` — C59 JSON parser/live producer crosswalk and explicit A8 non-equivalence.
- `diagnostics/samsung/caps-capture-2026-12-26/supplemental-mode44-vs-nested-map-producer-separation.md` — `+0x63` versus `+0x3F` producer separation.
- `ReverseAOBD/evidence/ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md` — numeric key lookup, selected descriptor/list, Bz `+0x27`, and E8 response count.
- `ReverseAOBD/evidence/ecu-cvt-header-selection-5a1e80-5a2400.txt` — C5A ECU/CVT index selection and cache-miss guard.
- `ReverseAOBD/evidence/capability-state-provenance-disasm.txt` and `ReverseAOBD/evidence/receiver-provenance-and-outer-field-0x33.txt` — `0x5C077C` C59 `+0x73` → C5A `+0x23` setter call and setter body `0x3FACF4`.
- `ReverseAOBD/evidence/ssm2-runtime-mapping-audit-2026-12-21.md` — remaining descriptor-instance/caller mapping limits.
