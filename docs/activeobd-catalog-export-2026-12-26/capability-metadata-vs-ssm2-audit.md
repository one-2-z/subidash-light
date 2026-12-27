# ActiveOBD 3.8.6 — capability metadata vs. SSM2 descriptor audit

Date: 2026-12-27

Scope: compare the exported C59 capability metadata families with the 164-row SSM2 `ecuReg` catalog, the recovered A8 request path, and the available ROM-specific evidence. Static analysis and retained capture cross-checks only.

## Result

**No direct producer→consumer relation from C59 `PIDFlags`, its extension/mirror arrays, `Mode44`, or the C59 `+0x3F` nested Map to the 164 SSM2 descriptors or the A8 `ecuReg` applicability path is proven in the inspected evidence.** The A8 catalog/request path and the C59 capability model are distinct object/data paths. The ROM capability comparisons provide a strong coordinate correspondence between SSM2 `bytenr`/`bitnr` metadata and RomRaider's AA-capability selector coordinates, but do not identify C59 `PIDFlags` as the source or show ActiveOBD consuming that field for SSM2 inclusion.

## Evidence by family

### C59 flag arrays

- **CONFIRMED — parser transform:** `PIDFlags` at C59 `+0x27` is parsed from a String through helper `0x3FCE34` into a fixed-size `Ky` Boolean list. Each input character produces one output element (`"1"` → `true`, every other character → `false`); capacity is the parser argument multiplied by 32. `PIDFlags` passes 44, yielding 1,408 slots. This is character-wise conversion, not hexadecimal byte decoding or bit expansion.
- **CONFIRMED — observed sample only:** the preserved S21 `PIDFlags` String has 128 characters; only character 0 is `"1"`. The resulting list therefore has index 0 true and all other 1,407 positions false, including 1,280 padded positions. This is one captured `ECUID=6202154007` snapshot, not a general ROM rule.
- **CONFIRMED — limited preflight read:** acquisition function `0x5CA0E8` reads C59 `+0x27` (`PIDFlags`) and `+0x37` (`VDCExtPIDFlags`) and compares each field with the null sentinel. It also checks `VDCSYSID` at `+0x1B`. These checks establish participation in an acquisition gate; the inspected instructions do not index the Boolean list or associate an element with an SSM2 descriptor.
- **UNKNOWN — producers and applicability:** direct C59 producers remain unresolved for `PIDFlags`, `CVTFlags`, `ECUExtPIDFlags`, `CVTExtPIDFlags`, `TPMSExtPIDFlags`, `VDCExtPIDFlags`, and `ECUMirrorPIDFlags`. The separate `Jy` conversion for `ECUFlags` is not the `Ky` transform. No inspected edge maps any of these arrays to `ecuReg`, `bytenr`, `bitnr`, or an A8 descriptor inclusion predicate.

### Mode44 and C59 `+0x3F` nested Map

- **CONFIRMED — separate producers:** C59 `+0x63` (`Mode44`) receives an awaited result from `0x5B6D3C(C5A)` at `0x5CA4A8`. The nested collection at C59 `+0x3F` is allocated/populated through `0x5CA75C → 0x5CB49C → 0x3F8C34/0x3F8C74` by 28 callback operations. The inspected `0x5B6D3C` body receives C5A and does not read C59 `+0x3F`.
- **CONFIRMED — key inventory:** the nested Map has 27 decoded String keys and one non-String `_dzd` key. Its callback selector is `FetchSequenceMode44Command`; callback results are forwarded unchanged. Their runtime type and meaning remain **UNKNOWN**. The 27 String keys overlap the 28-key captured Mode44 sample by name, but no Map→Mode44 dataflow is established.
- **CONFIRMED — limited label overlap:** six nested-Map String keys also exactly match SSM2 descriptor titles or aliases: `Accelerator`, `Alternator`, `EGR`, `MAF`, `IAM`, and `Cruise`. These are label matches only. The callback values are unknown, and no address or descriptor reference is carried by this name comparison.
- **UNKNOWN — descriptor relationship:** the Mode44 sample has 28 entries (14 supported / 14 unsupported in the one S21 capture). Neither its `Supported`/`Hint` values nor the nested callback values are shown to select, reject, or populate any of the 164 SSM2 descriptors. The related `Sz` enum and `Hint` mapping remain unresolved.

## SSM2 A8 path and object separation

- **CONFIRMED — SSM2 request key:** `0x5A26E0` looks up a numeric register key in its request context and selects an address-list descriptor. `0x316BAC` copies that selected address list into the A8 request object `Bz+0x27`; the E8 decoder uses the list length to determine the number of response bytes. The 164 exported SSM2 records contain 164 unique `SSM2.ecuReg` values.
- **CONFIRMED — three different `+0x27` fields:** C59 `+0x27` is the parsed `PIDFlags` Boolean list; A8 request object Bz `+0x27` is a GrowableList of address words; the request-context object read by `0x5A26E0` at `+0x27` is a third field in another object. Their equal numeric offsets do not establish shared storage or meaning.
- **CONFIRMED — no direct bridge in inspected paths:** the C59 capability acquisition/preflight trace and the SSM2 A8 builder/decoder trace do not share a demonstrated C59 pointer, flag-list element, or producer/consumer call edge. The C59 `+0x3F` Map and `+0x63` Mode44 result also do not appear in the inspected A8 selection path.

## ROM evidence and what it establishes

- **CONFIRMED — real-car A8 address correlation:** the `6202154007` / SSM `A21002` HCI/RFCOMM capture contains 20 positive `(ATSH header, A8 address)` keys; 14 equal an exported SSM2 `ecuReg` after zero-extension (13 under header `7E0`, one under `7E1`). This confirms address-level correspondence for those captured transactions. The `7E1` role remains unknown. The capture does not include a proven PIDFlags index or ActiveOBD descriptor-inclusion decision.
- **CONFIRMED — independent ROM cross-check:** the separate `52421A4007` OpenPort K-Line capture independently corroborates an A8 read at `0xF9` with raw byte `0x10` and reported IAM `1.00`; SSM2 record 68 has `ecuReg=0000F9`. This is a second ROM/session and must remain separate from the `6202154007` capture.
- **INFERRED — selector-coordinate correspondence:** the existing ROM/RomRaider evaluation finds `ActiveOBD bytenr + 7 == RomRaider b` and `ActiveOBD bitnr - 1 == RomRaider cb`. 162 of 164 SSM2 descriptors have a matching selector pair; the two exceptions are Fuel Tank Pressure (`ecuReg=0x26`) and Throttle Sensor Voltage (`ecuReg=0x1E`). For both captured ROMs, the 162 mapped selector states are identical: 44 true and 118 false. The two 96-byte AA capability vectors differ at seven byte positions (eight bits), without changing those 162 mapped states.
- **IMPORTANT LIMIT — different capability source:** those ROM selector states were calculated from captured 96-byte AA capability vectors using the RomRaider `supports(b, cb)` coordinate rule. The analysis explicitly does not prove that ActiveOBD's private C59 `PIDFlags` array contains those raw AA bytes, uses the same coordinate mapping, or is consumed by the SSM2 descriptor path. The AA acquisition evidence that supplies identity/version fields does not show writes to the C59 PID flag arrays.

## Conclusion and next proof needed

The strongest current model is that three facts coexist: (1) SSM2 `bytenr`/`bitnr` coordinates align structurally with RomRaider AA-capability selector coordinates; (2) real captures show A8 address words matching some of the 164 SSM2 `ecuReg` values on two separately identified ROM sessions; and (3) C59 exposes parsed flag arrays and separate Mode44/Map capability structures whose producer/consumer links to the SSM2 catalog remain unresolved.

To prove a direct relation, the remaining evidence must show the actual C59 flag-array producer, the code that indexes or otherwise consumes that array, and the dataflow from the consumed index/selector to the selected SSM2 descriptor or `ecuReg` request key. A sample's bit pattern, matching array capacity, shared labels, equal offsets, or ROM-level RomRaider coordinate match cannot substitute for that edge.

## Primary evidence

- `static-capability-descriptors-evidence.md` and `static-capability-descriptors-export.json` — C59 parser transforms, field capacities, Mode44 and nested-Map boundaries.
- `remaining-ui-capability-metadata-families.md`, `mode44-capability-records.json`, and `c59-nested-map-key-inventory.json` — normalized sample and static key inventories.
- `../..` research workspace: `D:/Progects/REA/rea-work/activeobd_3.8.6_recovered/diagnostics/samsung/caps-capture-2026-12-26/supplemental-outer-model-identity-and-catalog-boundaries.md` — C59 field sources, preflight reads, and object separation.
- `D:/Progects/REA/rea-work/ReverseAOBD/evidence/ssm2-ecuReg-a8-e8-wire-path-2026-12-21.md` — SSM2 A8 request/list construction and E8 decode path.
- `D:/Progects/REA/rea-work/ReverseAOBD/evidence/a8-capture-to-sensor-mapping-2026-12-21.md` — real `6202154007` capture address joins and limits.
- `docs/activeobd-ssm2-crosswalk.md` — separate `52421A4007` K-Line corroboration and ROM provenance.
- `docs/reports/activeobd-romraider/README.md` — bytenr/bitnr coordinate comparison, ROM AA-vector evaluation, exceptions, and explicit PIDFlags limitation.

No production code, catalog export, README, or manifest was changed for this report.
