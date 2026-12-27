# ActiveOBD 3.8.6 — A8 address-list selection and builder dataflow

Date: 2026-12-27  
Target: `libapp.so`, ELF32 little-endian ARMv7, SHA-256 `E58F58940B7DF5E5C7AE73173F594074272A836444C5F2D4C8EED6782D2FB4BC`.  
Scope: read-only trace of the A8 request-context argument, key/range lookup, address-list handoff, Bz construction, and the possible relationship to AA/C59 capability data. Addresses are ELF VAs unless stated otherwise.

## Result

**CONFIRMED:** the A8 builder receives a request-context object, uses the numeric register key supplied by its caller to perform Map lookups and range/cache checks, then passes that same context object's `+0x1B` list to `0x316BAC`. `0x316BAC` stores the list reference at Bz `+0x27`; `0x316E80` serializes its elements as 16-bit big-endian address words. The response parser later uses the length of this Bz list as its byte count.

**UNKNOWN:** the concrete runtime class and constructor/source Map that populate the A8 request-context object's `+0x1B` list. The inspected path proves that the list is already present when `0x5A26E0` builds the request; it does not prove which catalog transformation or producer populated it.

**No direct edge found:** C59 `PIDFlags`, other C59 capability arrays, AA response bytes, and B70 resolver input lists are not shown feeding the selected A8 address list. Matching field offsets do not identify matching objects.

## 1. Caller input and key selection

`0x5A2638` is the async wrapper. It forwards its context argument, numeric key, and two stack words unchanged to `0x5A26E0`; after the awaited request it calls `0x3166C4` to fold decoded bytes into the returned integer. The two stack words form a 64-bit range size used in eligibility checks; they are not passed to the Bz builder and do not determine the E8 parser count.

The ten recovered immediate-key callers pass these SSM2-catalog-matching values: `0x08`, `0x29`, `0x1C`, `0x1EA`, `0x12`, `0x14`, `0x113`, `0x3A`, `0x10A`, and `0xF9`. Their key and `rsize` arguments are documented in `ReverseAOBD/evidence/ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md`, table “Static SSM2 caller path”. For example, caller `0x5A2568` obtains the context as `[input+0x03]+0x43`, then passes key `0x08`, `rsize=1`, and second stack word zero to `0x5A2638` (`0x5A25BC–0x5A25C8`). Other direct callers use the same nested-context pattern with their own key/rsize constants. This establishes where the key enters the shared builder, but does not identify the runtime class of the nested context.

Inside `0x5A26E0`, the incoming context pointer is saved at `[fp-0x10]` and the key at `[fp-0x18]` (`0x5A26F8–0x5A2700`). The helper:

- Reads context `+0x17` and performs a Map lookup using the key (`0x5A2730–0x5A2768`).
- On the alternate path reads context `+0x13` and performs another Map lookup (`0x5A277C–0x5A27B0`).
- Looks up the key in context `+0x17` again (`0x5A2848–0x5A285C`), obtains a numeric base, adds the caller's 64-bit range size (`0x5A28B0–0x5A28BC`), and checks the resulting interval against context `+0x1F/+0x23` (`0x5A28C0–0x5A28D8`).
- Checks the context `+0x2B` list and looks up a range-related entry in context `+0x27` (`0x5A28DC–0x5A2948`). These `+0x13`, `+0x17`, and `+0x27` accesses are Map operations on this request-context instance; they are not the C59 or Bz `+0x27` fields described below.

The raw helper establishes the lookup and range/cache logic. The source-level semantic names of these context Maps and the context class are not recovered. `0x3170CC`, called at `0x5A2994`, only subtracts two 64-bit integer pairs and returns the difference; it is not a descriptor selector.

## 2. The `0x5A3070` branch is a separate index/cache check

At `0x5A2B34`, `0x5A26E0` calls `0x5A3070` with the saved request-context object. `0x5A3070` is a short async wrapper: it loads `[argument+0x03]`, calls `0x5A1E80`, awaits the result, and returns it (`0x5A3070–0x5A30B8`).

`0x5A1E80` reads bit 3 of its receiver `+0x23`; it derives index pair `0x7A2` when clear or `0x7E0` when set, then calls `0x5A18A0` (`0x5A1EB0–0x5A1EDC`). In the separate capability-setup path, `0x5A1E80` receives ObdConnection C5A. The C5A-based header-selection report documents the resulting `ATSH00` header path and the distinct raw C5A guard fields. In the A8 call chain, the receiver is the request-context object's child at `+0x03`; its runtime class is not proven here.

This helper performs an index/cache operation. Its body does not read or select the address list at request-context `+0x1B`, and its selector bit is not shown to be sourced from AA response bytes or C59 `PIDFlags`.

## 3. Address-list handoff and Bz construction

After the `0x5A3070` Future completes, `0x5A26E0` reloads the saved request-context pointer and reads:

- `[context+0x03]` at `0x5A2B48`;
- `[context+0x1B]` at `0x5A2B50`.

It allocates Bz through `0x5A3064` at `0x5A2B58`, then passes the Bz object, the loaded `context+0x03` object, and the loaded `context+0x1B` list to `0x316BAC` (`0x5A2B5C–0x5A2B6C`). Thus the list handed to the builder is read directly from the saved request-context instance after the index/cache check. There is no intervening C59 field read or AA-byte conversion in this handoff block.

The Bz allocation tag is `0x00C7061C`; allocator stub `0x5FD48C` stores this header tag and its CID bits identify Bz, CID `0xC70` (class `Bz`, superclass `Ux`).

`0x316BAC` performs the following stores and calls (`0x316BAC–0x316C54`):

| Bz field | Value / role | Evidence |
|---|---|---|
| `+0x2B` | New empty GrowableList for decoded response bytes | `0x316BE0–0x316BF0` |
| `+0x27` | Exact list reference passed from request-context `+0x1B` | `0x316C0C–0x316C10` |
| `+0x0B` | Context object passed from request-context `+0x03`, via `0x316C58` | `0x316C3C–0x316C48`, then `0x316D00–0x316D04` |
| `+0x17` | Service selector `0xA8` | `0x316C40–0x316C48`, then `0x316C8C` |
| `+0x23` | Current Thread context | `0x316C64`, `0x316C88` |
| `+0x03` | Timeout `0x7D0` (2,000 ms) | `0x316D48–0x316D50` |
| `+0x07` | Retry/count value zero | `0x316D48–0x316D54` |
| `+0x0F` | Generated A8 request String | `0x316CEC–0x316D24` |

`0x316E80` iterates the exact GrowableList passed as its argument, converts each source integer to a 16-bit word, formats each as hex, and concatenates the pieces after a zero 16-bit prefix. For a list element `0x0113`, the address text is `00000113`; `0x316C58` combines it with service `A8`, yielding terminal text `A800000113` (then CR in the later String callback path). This is ASCII ELM terminal text; the corresponding raw CAN bytes are inferred, not present in the HCI capture.

The Bz response parser at `0x4FCE40` derives positive response service `E8` from request service `A8`, then sets `count = List.length(Bz+0x27)`. It parses exactly `count` two-character hex pairs into Bz `+0x2B`; `0x3166C4` folds those bytes big-endian into the raw integer. Consequently, Bz `+0x27` is both the source of the A8 address words and the response parser's cardinality control.

## 4. Three different `+0x27` fields

| Object identity | Field `+0x27` | Actual content and role | Evidence |
|---|---|---|---|
| C59 / `Yx`, CID `0xC59` | `PIDFlags` | JSON nullable String converted to `Ky` (`List<bool>`); helper capacity 44 gives 1,408 Boolean slots. The live producer for this field remains unknown; preflight reads it. | `supplemental-outer-model-identity-and-catalog-boundaries.md`, sections 1 and 3; `static-trace-notes.md` |
| A8 request-context object | Request-context Map | Used by `0x5A26E0` for Map lookup/cache/range-related operations. The concrete context class and producer are unknown. | `ssm2-runtime-parser-fold-arm32-2026-12-21.txt`, `0x5A26E0` body |
| Bz / CID `0xC70` | Address GrowableList | Exact reference copied from request-context `+0x1B`; `0x316E80` serializes its words and `0x4FCE40` uses its length. | `0x5A26E0`, `0x316BAC`, `0x316C58`, `0x316E80`, `0x4FCE40` |

These are three distinct object bases and three different runtime roles. The fact that each access is described as `+0x27` does not establish aliasing.

## 5. Candidate list producers and capability/AA relationship

**A8 address-list producer — UNKNOWN.** The builder reads the list from request-context `+0x1B`; the inspected `0x5A26E0` body does not allocate or populate that list. The caller path supplies a context obtained through `[input+0x03]+0x43`, but the nested context's runtime class and the constructor/source Map that writes its `+0x1B` field have not been established. The SSM2 catalog payload and IA construction are recovered separately, but there is no proven LA↔IA join or object-flow edge from an IA/catalog object into this request-context list. Do not assign the request-context class to IA from field-offset resemblance.

**B70 resolver input lists — CONFIRMED as separate list producers, not proven A8 address-list sources.** `ObdServiceIsolate` B70 (CID `0xB70`) owns isolate-static resolver input lists at `+0x4B` and `+0x4F` under owner `[isolate+0xF50]`. The `+0x4F` list is initialized at `0x3F1824`; the sibling `+0x4B` list at `0x3F17F4`. After `0x5C03B8` clears the list, closures `0x4021B8` and `0x401EEC` append numeric Smi/Mint values after filter paths. Their numeric producer semantics and runtime branch selection remain unknown. The retained resolver audit does not show either B70 list being passed to `0x5A26E0` or copied into request-context `+0x1B`; they must remain separate candidate-list families.

**AA/C59 capability data — no direct feed established.** C59 is `Yx`, CID `0xC59`. Its `PIDFlags` field is hydrated from JSON as a `Ky` Boolean list; its live producer remains unknown. The AA command path populates identity String fields and other response-derived slots on C59, including `CapsVer`, `ECUID`, `ECUSYSID`, `TCUID`, and `VDCSYSID`/`ECUFlags`-related data. The capability setup calls `0x5A1E80` with C5A as receiver; C59 is a separate argument and is not used by that selector. The supplemental cross-check found no direct producer/consumer edge from C59 `PIDFlags`, `ECUExtPIDFlags`, `CVTExtPIDFlags`, `Mode44`, mirror arrays, or AA response bytes to the SSM2 `ecuReg` catalog or A8 address-list applicability. C59 preflight reads prove participation in an acquisition gate, not that these flags select A8 list entries.

## 6. Evidence status

| Claim | Status |
|---|---|
| Caller supplies numeric key and `rsize` to `0x5A2638`; wrapper forwards to `0x5A26E0` | **CONFIRMED** |
| `0x5A26E0` uses context `+0x13/+0x17/+0x27` for Map/range/cache operations | **CONFIRMED** |
| `0x5A3070` calls `0x5A1E80` on context child `+0x03`; selector reads child `+0x23` bit 3 | **CONFIRMED** |
| Builder reads request-context `+0x03/+0x1B` and passes them to Bz builder | **CONFIRMED** |
| Bz `+0x27` receives the address GrowableList and controls E8 parser count | **CONFIRMED** |
| Request-context runtime class and constructor/source of its `+0x1B` list | **UNKNOWN** |
| B70 `+0x4B/+0x4F` resolver lists alias or feed A8 request-context `+0x1B` | **UNKNOWN; no edge found** |
| C59 `PIDFlags`/AA data feeds A8 address-list selection | **UNKNOWN; no edge found in inspected paths** |
| C59 `+0x27`, request-context `+0x27`, and Bz `+0x27` are the same storage/object | **Contradicted by distinct object bases and roles** |

## Sources

- `ReverseAOBD/evidence/ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md` — caller key/rsize table, Bz CID, request builder, serializer, E8 parser and fold.
- `ReverseAOBD/evidence/ssm2-runtime-parser-fold-arm32-2026-12-21.txt` — complete ARM32 disassembly for `0x5A2638`, `0x5A26E0`, `0x316BAC`, `0x316C58`, `0x316E80`, `0x4FCE40`, and `0x3166C4`.
- `ReverseAOBD/evidence/ssm2-runtime-mapping-audit-2026-12-21.md` — known SSM2 callers, rsize semantics, response cardinality and unresolved producer boundaries.
- `ReverseAOBD/evidence/ssm2-ia-descriptor-producer-arm32-2026-12-21.txt` and `ReverseAOBD/evidence/catalog-alias-and-unknown-a8-keys-2026-12-22.md` — IA producer and unproven LA/IA source Map join.
- `ReverseAOBD/evidence/spp-request-to-writer-lineage-bounded-2026-12-22.md` — Bz request String callback and unresolved native TX object edge.
- `ReverseAOBD/experiments/capabilities-emulation/static-trace-notes.md` — C59 parser fields and `PIDFlags` conversion.
- `ReverseAOBD/evidence/ssm2-ia-la-aa-transform-followup-2026-12-25.md` — IA/LA descriptor-to-AA map transforms; neither is established as the A8 address-list producer.
- `ReverseAOBD/evidence/ecu-cvt-header-selection-5a1e80-5a2400.txt` — C5A-based ECU/CVT index selector and `ATSH00` path.
- `ReverseAOBD/docs/capabilities-emulation.md`, especially lines 123–124 and 145–149 — B70 resolver input-list ownership/population and separation from C59/C5A/Catalog structures.
- `diagnostics/samsung/caps-capture-2026-12-26/supplemental-outer-model-identity-and-catalog-boundaries.md` — exact C59 identity, PIDFlags and A8/B70 cross-check.

No APK, ELF, production source, device, emulator, Bluetooth state, or ECU state was modified. Only this report was added.
