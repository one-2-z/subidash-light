# ActiveOBD 3.8.6 — A8 address-list to E8 response dataflow

**Date:** 2026-12-27  
**Scope:** read-only ARM32/AOT reconstruction of the selected SSM2 request list, A8 serialization, endpoint/header selection boundary, and E8 response parsing.  
**Binary:** `activeobd_3.8.6_recovered/extracted/lib/armeabi-v7a/libapp.so`, SHA-256 `e58f58940b7df5e5c7ae73173f594074272a836444c5f2d4c8eed6782d2fb4bc`.  
**Address convention:** ARM32 ELF virtual addresses.

## Result

**CONFIRMED:** the selected request descriptor's GrowableList is passed into the Bz A8 request object as `Bz+0x27`. The A8 serializer walks that list in index order and serializes its address words in that order. The E8 response parser obtains `count` from the length of that same `Bz+0x27` list and consumes exactly `count` data bytes after normalizing the positive response. Thus selected-list cardinality, rather than descriptor `rsize`, determines the expected E8 data-byte count.

**CONFIRMED:** the SSM2 A8 builder does not show a capability-array filter or a sorting/reordering pass over the selected address list. C59 `PIDFlags`, extension arrays, Mode44 and its nested Map have no demonstrated producer/consumer edge into this selection path. A separate C5A connection capability guard affects whether an ECU/CVT `ATSH` header selection operation is allowed on a cache miss; it does not rewrite the A8 address list.

**CONFIRMED with boundary:** ECU/CVT header selection is a separate connection setup operation. It constructs `ATSH00...` command strings from internal selector values and updates the connection/adapter state. The A8 request string itself contains the service and address list, not an `ATSH` header. Real SPP/RFCOMM capture transactions retain the most recently acknowledged header (`7E0` or `7E1`), but the static evidence does not establish a per-A8-call pointer from the selected descriptor to a particular selector operation. Do not treat the internal selector values as proven physical CAN arbitration IDs.

## 1. Selection and A8 request construction

### Caller and descriptor lookup

- Sensor-specific callers invoke `0x5A2638` with a numeric register key in `r2`, `rsize` in the first stack argument, and zero in the second stack argument. Ten direct caller sites and their register keys are tabulated in `ReverseAOBD/evidence/ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md:36-53`.
- `0x5A2638` is an async wrapper. It forwards the key and stack arguments to `0x5A26E0`, awaits the Future, then calls `0x3166C4` to fold the returned byte list into an integer (`ssm2-runtime-parser-fold-arm32-2026-12-21.txt:8-53`).
- `0x5A26E0` uses the numeric key for Map lookups in its request context (`+0x17`, `+0x13`, and dependency Map `+0x27`). On a cache miss it resolves a selected request descriptor. The selected descriptor's `+0x03` value and `+0x1B` GrowableList are loaded at `0x5A2B48-0x5A2B54`; they are passed to the Bz builder at `0x5A2B6C` (`ssm2-runtime-parser-fold-arm32-2026-12-21.txt:334-352`).
- The two stack arguments, including `rsize`, participate in the upstream 64-bit range/cache eligibility calculation (`0x5A28B0-0x5A28D8`, compared against selected-context `+0x1F/+0x23`). They are not forwarded to `0x316BAC` or the E8 parser and are not stored in Bz. The selected context's `+0x1B` list is the parser-width source (`ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md:92`).

### Bz request object and list identity

- `0x5A26E0` allocates Bz through `0x5A3064` at `0x5A2B58`, then calls `0x316BAC` at `0x5A2B6C` and dispatches through `0x5A15A0` at `0x5A2B74`.
- The allocation header is `0x00C7061C`; the class is CID `0xC70` (`Bz`). `0x316BAC` stores the selected context in `Bz+0x0B`, the selected address-word GrowableList in `Bz+0x27`, and an initially empty decoded-result list in `Bz+0x2B`. This is a direct field assignment from the descriptor's `+0x1B` value; no intermediate filter or sort is visible in this builder path (`ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md:63-68`).
- `0x316C58` stores service selector `0xA8` in `Bz+0x17`, timeout `2000` ms in `Bz+0x03`, retry/count zero in `Bz+0x07`, Thread context in `Bz+0x23`, and the formatted request String in `Bz+0x0F`.
- `0x316E80` serializes the request GrowableList by iterating its elements and formatting each address word as a 16-bit big-endian value, after a zero 16-bit prefix. For example, source value `0x0113` becomes bytes `00 00 01 13` and text `00000113`; with service `A8`, the captured terminal command is `A800000113` followed by CR. The loop's indexed traversal preserves the source list order. This is ASCII hex sent through the ELM SPP/RFCOMM terminal channel; the corresponding raw CAN payload is inferred, not directly present in the HCI capture (`ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md:66-71`).

**Ordering conclusion:** the same selected GrowableList is stored in Bz, and the serializer visits it sequentially. There is no observed address sorting, de-duplication, or capability-based filtering between descriptor selection and Bz serialization. This conclusion is about the recovered A8 builder path; it does not prove every runtime request in the capture came from one of the ten immediate-constant sensor callers.

## 2. E8 response length and byte parsing

- Bz's `+0x3A8` GDT target is `0x5EA4F8`; it awaits the response stream through `0x5E9F48` with the Bz timeout and stores the raw response String at `Bz+0x13`.
- Bz's `+0xE2C` GDT target is `0x4FCE40`, the E8 normalizer/parser. It calls `0x4FD25C`, which reads the request service from `Bz+0x17`, adds `0x40`, and therefore expects `0xE8` for service `0xA8`. It rejects a `0x7F` negative response and stores the normalized positive-response String at `Bz+0x23` (`ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md:73-90`).
- Raw instructions in `0x4FCE40` load the list length from `Bz+0x27` (`0x4FCE74-0x4FCE88`), compare the normalized String length against `2*count` (`0x4FCEA8-0x4FCEB0`), then loop while the index is less than `count` (`0x4FCEE0-0x4FCEEC`). Each iteration slices two hex characters at offsets `2*i` and `2*i+2`, converts that pair to one byte, and appends it to `Bz+0x2B` (`0x4FCEF0-0x4FD044`). The raw listing is `ReverseAOBD/evidence/ssm2-runtime-parser-fold-arm32-2026-12-21.txt:510-672`.
- A normalized String shorter than `2*count` takes the short-response error path (`0x4FCEB0` → `0x4FD058`). The loop reads exactly `count` bytes; any suffix beyond the first `2*count` hex characters is ignored. A zero-length list yields an empty result list.
- `0x3166C4` then masks each parsed element to 8 bits and folds bytes in iteration order as an unsigned big-endian accumulator: `acc = (acc << 8) + byte`. Empty list returns zero (`ssm2-runtime-parser-fold-arm32-2026-12-21.txt:674-749`).

Therefore, for selected-list length `N`, the E8 parser requires at least `2N` normalized hex characters and emits exactly `N` bytes. This is a direct dataflow relation between the selected list and response parser count. The SSM2 descriptor's `rsize` does not set `N` or the E8 parser width. The observed MAF caller with `rsize=2` and a one-byte captured response is consistent with this distinction; its selected list cardinality was not recovered, so no two-byte MAF decode is claimed.

## 3. Header / endpoint selection and capability checks

Header setup is a separate C5A connection path:

- ECU selector `0x5A1E80` reads `C5A+0x23` bit 3 and derives internal index `0x7A2` when clear or `0x7E0` when set. CVT selector `0x5A2400` uses the same bit and derives `0x7A3` or `0x7E1` (`ecu-index-helper-0x5a1e80-disasm.txt:7-36,236-265`).
- Both selectors call `0x5A18A0`, which caches the 64-bit selector pair in isolate state `+0xC60`. On a cache miss, it invokes `0x5A196C`; a cache hit returns without rerunning the guard (`ecu-index-helper-0x5a1e80-disasm.txt:38-89,1240-1244`).
- On a cache miss, `0x5A196C` tests the distinct `C5A+0x27` bit 3. If set, it bypasses the remaining guard. If clear, it requires `(C5A+0x2B, C5A+0x2F)` to equal `(6,0)` or `(8,0)` and the requested pair to equal `(0x7E0,0)`. Thus with bit 3 clear only the `0x7E0` pair can pass this miss guard; with bit 3 set all four selector outcomes can pass it. These are C5A connection fields and internal selector predicates, not C59 PIDFlags elements (`ecu-index-helper-0x5a1e80-disasm.txt:91-143,1241-1248`).
- Accepted selector setup allocates C7E and calls `0x314818`. That builder formats the selector index with the `ATSH00` prefix and stores the command String in `C7E+0x0F`; selector `0x7E0` yields `ATSH0007e0`, `0x7E1` yields `ATSH0007e1` (`ecu-cvt-header-selection-5a1e80-5a2400.txt:19-57`).
- The A8 Bz builder stores the selected request context at `Bz+0x0B`; its A8 request String at `Bz+0x0F` is formed from service `0xA8` and the selected address list. No `ATSH` text or selector index is inserted into that A8 String. The captured HCI/RFCOMM evidence correlates A8 transactions with the last acknowledged ELM header: 2,094 under `7E0`, 896 under `7E1` (`ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md:9-14`).

**Endpoint/header conclusion:** the selected header is adapter/connection state established by the separate selector command. It accompanies subsequent A8 commands at the ELM transport level. The capture confirms both headers were active for A8 reads, but the static A8 builder does not itself select or encode the header. The internal `0x7E0/0x7E1` values are operands for Dart-side `ATSH` Strings; this evidence alone does not identify physical ECU roles or establish a raw CAN arbitration-ID mapping.

## 4. Capability-filter question

Three distinct mechanisms must remain separate:

1. **C5A header-selector guard — CONFIRMED.** `0x5A196C` gates whether a header selection operation proceeds under the connection fields described above. It can reject a requested selector pair on a cache miss. The guard does not read or mutate the selected SSM2 address GrowableList passed to `0x316BAC`.
2. **C59 capability-model preflight — CONFIRMED, limited.** Acquisition code `0x5CA0E8` checks C59 `PIDFlags` (`+0x27`), `VDCExtPIDFlags` (`+0x37`) and `VDCSYSID` (`+0x1B`) for null/non-null participation in setup. The inspected path does not index those Boolean lists or map an element to an SSM2 `ecuReg` or selected-list entry (`capability-metadata-vs-ssm2-audit.md:13-31`; `supplemental-outer-model-identity-and-catalog-boundaries.md:54-82`).
3. **A8 request-context eligibility/cache checks — CONFIRMED.** `0x5A26E0` compares the request range against context `+0x1F/+0x23`, checks dependency/cache structures (`+0x2B`, `+0x27`), and may take a cache path or construct a Bz request. Those fields belong to the selected request-context object. They are not C59 capability arrays, and the selected descriptor's `+0x1B` address list is passed intact to `0x316BAC`.

No direct C59 `PIDFlags`, extension/mirror array, Mode44, or nested-Map producer→consumer relation to the 164-row SSM2 descriptor applicability or A8 address-list filter is established in the inspected evidence. ROM/RomRaider coordinate correspondence for `bytenr`/`bitnr` is a separate observation and does not establish that ActiveOBD uses C59 arrays for this selection (`capability-metadata-vs-ssm2-audit.md:33-44`).

### Separate catalog availability list — related SSM2 metadata, no proven A8-list bridge

There is a distinct availability/resolution path that does consume keys from the SSM2 catalog Map and must be accounted for when discussing capability checks:

- The exact owner is ObdServiceIsolate CID `0xB70`, allocated by `0x3F168C`/`0x3F16C0` and stored at isolate `+0xF50`. Its `+0x4F` GrowableList is initialized at `0x3F1824`, cleared by `0x5C03B8`, and conditionally repopulated by callback `0x4021B8` (`sensor-list-owner-audit.md:5-28`).
- The resolver path is `0x5C0348 → 0x5C03B8 → 0x5C3190 → 0x5C5A0C → 0x5C68C4 → 0x5C69B8`. `0x5C69B8` reads B70 `+0x4F` as a GrowableList, obtains each numeric item, looks it up in the JA `._vJb` compact-hash Map, and receives the paired LA descriptor. The Map's recovered SSM2 payload has 164 records keyed `1..164`; these are internal record indices, not `ecuReg` address words (`sensor-list-owner-audit.md:7-11,44-55`; `obd-service-isolate-4f-gdt-map-key-resolution-2026-12-21.md:12-27,54-65`).
- The B70 `+0x4F` list is itself populated by a separate callback admission test. Callback `0x4021B8` follows C5A `+0x13` to the lC provider, resolves the SSM2 Map key to an LA descriptor, uses descriptor `+0x23` as an SSM4 mirror index, and selects nested provider state `+0x27` or `+0x37` according to descriptor `+0x1F` bit 3. An out-of-range lookup returns Thread null; the callback rejects a returned tagged element whose bit 3 is set and appends the original Map key otherwise (`obd-service-isolate-4f-gdt-map-key-resolution-2026-12-21.md:67-105`). This is a real connection-dependent catalog-key availability gate, but its indexed lists are provider state, not C59 `PIDFlags`.
- The sibling B70 `+0x4B` registration path does read C59 `+0x27` (`PIDFlags`), `+0x37` (`VDCExtPIDFlags`) and `+0x1B` (`VDCSYSID`). That is a separate list and callback; the reads do not occur in the B70 `+0x4F` callback (`sensor-list-owner-audit.md:48-55`; `obd-service-isolate-4f-gdt-map-key-resolution-2026-12-21.md:92-120`).
- `0x5C69B8` calls `0x5B5640` at two sites while resolving the catalog entries. `0x5B5640` performs range/cache checks and uses an `ObdConnection+0x33` child context; it is not itself proven to be an IA predicate or an A8 address-list filter (`catalog-resolver-disasm.txt:357-499`; `README.md:42-44`).

**Relationship to E8:** this path can filter which SSM2 catalog record keys appear in B70 `+0x4F`, and `0x5C69B8` resolves those keys to descriptors. The inspected evidence does not show B70 `+0x4F`, `0x5C69B8`'s result, or the `0x5B5640` helper populating the request-context Map consumed by `0x5A26E0`. It also does not show those internal record keys being converted to `ecuReg` words in this path. Therefore this is a CONFIRMED adjacent catalog-availability mechanism, while its causal role in the selected A8 address list remains UNKNOWN.

**Offset note:** offsets quoted in instruction-flow descriptions are the literal displacements used by ARM loads/stores from the tagged object pointer. When comparing them with declared Dart class fields, use the object-header/tagged-pointer adjustment for that specific class layout; equal numeric displacements across B70, C59, C5A, LA, Bz, or request-context objects do not imply shared storage or identity.

## 5. Evidence classification and remaining limits

| Claim | Status | Boundary |
|---|---|---|
| Selected descriptor `+0x1B` list reaches `Bz+0x27` | **CONFIRMED** | Direct load/pass/store path through `0x5A2B48-0x5A2B6C` and `0x316BAC`. |
| A8 serializer preserves selected-list iteration order | **CONFIRMED** | Sequential list traversal in `0x316E80`; see request-path report for serializer body and example. |
| E8 parser count equals `Bz+0x27.length` | **CONFIRMED** | Direct `length` load and loop bound in `0x4FCE40`. |
| `rsize` determines E8 response byte count | **REFUTED** | It is used in range/cache eligibility and is not passed to the Bz parser. |
| C59 capability arrays filter or reorder A8 addresses | **UNKNOWN / no supporting edge** | C59 preflight and sibling B70 `+0x4B` registration are separate from the A8 builder. |
| Provider-state gate filters SSM2 catalog record keys in B70 `+0x4F` | **CONFIRMED** | `0x4021B8` applies an SSM4-mirror-indexed provider-state predicate before appending the original JA Map key. |
| B70 `+0x4F` availability list feeds the `0x5A26E0` request-context Map | **UNKNOWN** | No pointer/dataflow edge connects the B70 list/resolver result to the request-context Map used by the A8 builder. |
| C5A guard can affect which `ATSH` selector is accepted | **CONFIRMED** | Guard predicates depend on C5A fields and cache miss state. |
| Header is carried inside the A8 command String | **REFUTED** | `ATSH` is a separate command String; A8 String contains service plus address words. |
| Each captured A8 request has a statically proven descriptor-instance→header edge | **UNKNOWN** | Capture retains last acknowledged header; per-request object edge is not recovered. |
| Bz A8 String is statically linked to Android `OutputStream` write closure | **UNKNOWN** | Existing research has not closed the Bz→MethodChannel/native writer object-flow edge. HCI independently confirms terminal commands were sent. |

The captured HCI evidence is SPP/RFCOMM ELM terminal text, not raw CAN/ISO-TP frames. The A8 builder/decoder dataflow is statically reconstructed for known Bz/CID `0xC70` paths. It does not close the final Bz-to-Android writer edge, prove that every capture transaction came from the ten known immediate-constant callers, or connect SSM2 `bytenr`/`bitnr`/formula metadata to postprocessing.

## Primary source artifacts

- `D:/Progects/REA/rea-work/ReverseAOBD/evidence/ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md`
- `D:/Progects/REA/rea-work/ReverseAOBD/evidence/ssm2-runtime-parser-fold-arm32-2026-12-21.txt`
- `D:/Progects/REA/rea-work/ReverseAOBD/evidence/ecu-index-helper-0x5a1e80-disasm.txt`
- `D:/Progects/REA/rea-work/ReverseAOBD/evidence/ecu-cvt-header-selection-5a1e80-5a2400.txt`
- `docs/activeobd-catalog-export-2026-12-26/capability-metadata-vs-ssm2-audit.md`
- `diagnostics/samsung/caps-capture-2026-12-26/supplemental-outer-model-identity-and-catalog-boundaries.md`
- `D:/Progects/REA/rea-work/ReverseAOBD/evidence/a8-capture-to-sensor-mapping-2026-12-21.md`

No source code, catalog exports, README, manifest, APK, device, emulator, or ECU state was modified. This report is the only file created by this worker.
