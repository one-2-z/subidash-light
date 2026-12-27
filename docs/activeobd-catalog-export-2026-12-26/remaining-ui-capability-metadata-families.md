# ActiveOBD 3.8.6 — remaining UI/capability metadata families

Date: 2026-12-27
Scope: read-only extraction of metadata families adjacent to the previously reported 45 initializer records. No APK, source binary, emulator, device, or vehicle state was changed.

## Classification of the “45 UI records”

The 45 records documented in `recovery-notes/05_activeobd_subidash_audit_handoff_2026-12-20.md` lines 87–196 are a generic OBD/CVT descriptor initializer. The initializer begins at ELF `0x36E544` / AOT PC `0x173884`; 52 allocator calls occur in its full range, and the first 45 are the catalog rows. Their fields include standard OBD labels and CVT/AWD/TPMS/VDC telemetry labels, numeric bounds, formula strings, display labels/descriptions and units. They are descriptors consumed by the generic catalog resolver (`0x5B5640`), not a separate UI-only metadata table. The prior handoff itself classifies them as generic OBD/CVT additions (line 230). Count: **45**.

## Family A — captured Mode44 capability records

`mode44-capability-records.json` and `.csv` normalize the 28 named `Mode44` key/value pairs from the captured app-private `obdConnectionCaps.json`. Each row retains the literal key, `Supported` string and integer `Hint`, with provenance to the source file SHA-256. Exact count: **28**; **14 supported**, **14 unsupported** in this one S21 capture. These are sample capability results and display-facing labels/fields, not universal static catalog definitions. The source capture provenance and SHA-256 are documented in `README.md`.

## Family B — C59 nested Map callback key inventory

`c59-nested-map-key-inventory.json` and `.csv` preserve all 28 static key objects inserted into the nested collection at C59 `+0x3F` (parser crosswalk: `CVTMirrorPIDFlags`). Count: **28**; **27 string keys** plus one non-string `_dzd` object key. The string keys are recovered from generated initializers and the AOT string decoder; the callback sites, lazy-static slots, field/pool refs, initializer VAs, selector and insertion path are retained per row. The four calls at indices 17–20 use metadata pool `0x420B`; the other 24 use `0x4207`.

The callback selector is `FetchSequenceMode44Command`. Each awaited callback result is forwarded unchanged into the Map. The result type and semantic meaning remain **UNKNOWN**. The 27 string key names overlap with 27 keys in the captured `Mode44` object, but the producers are separate: C59 `+0x3F` is populated by the callback chain, while `Mode44` at C59 `+0x63` is returned by a separate helper called with C5A. No direct Map→Mode44 dataflow is established. Do not merge the two record sets or treat the callback keys as decoded values.

## Exclusions and boundaries

- The 164-row SSM2 A8 descriptor family and 52-row AA capture are separate retained evidence and are not duplicated here.
- C59 `PIDFlags`, extension arrays and mirror fields are parsed capability wrappers; their producers remain partly unknown. Their offsets do not establish an edge to SSM2 A8 `ecuReg` applicability.
- The 28 callback Map records are not the 28 `Mode44` records merely because 27 names overlap.
- The source JSON is a recovered generated/runtime artifact from the test S21, not a recording of its creation event. The normalized `Mode44` rows are sample-specific.
- Active C59 serialization mapping remains partly unresolved; parser Field crosswalk is not by itself proof that every field is emitted under that key.

## Primary evidence

- `../recovery-notes/05_activeobd_subidash_audit_handoff_2026-12-20.md` lines 87–196 and 230 — 45-row initializer and generic OBD/CVT classification.
- `README.md` — source file provenance and SHA-256.
- `supplemental-5ca0e8-caller-object-dataflow.md` lines 120–169 — 28 exact keys, non-string `_dzd`, selector and unresolved callback result semantics.
- `supplemental-json-field-provenance-crosswalk.md` lines 40–73 — C59 parser fields, nested Map and separate Mode44 producer.
- `supplemental-mode44-vs-nested-map-producer-separation.md` — independent producer paths.
- `supplemental-outer-model-identity-and-catalog-boundaries.md` lines 92–102 — separation from SSM2 A8 and B70 structures.
