# ActiveOBD 3.8.6 — full recoverable catalog export

This directory contains the catalog data recovered so far from the ActiveOBD 3.8.6 ARM32/AOT analysis. It keeps independent SSM2 data separate from the overlapping generic OBD/CVT views of one AOT initializer.

For the Russian navigation overview, see `docs/activeobd-catalogs-index-2026-12-27.md`; the complete row-by-row inventory is `CATALOGS_COMPLETE_2026-12-27.md`.

## 1. SSM2 descriptor catalog — 164 records

`activeobd_ssm2_catalog_3_8_6.json` is the source JSON used by the existing static crosswalk. It contains 164 contiguous records (`1..164`) and 164 unique `SSM2.ecuReg` values. Each record preserves the source fields, including title, alias, exportability, value type, unit label when present, decimal precision, `ecuReg`, `rsize`, `bytenr`, `bitnr`, and formula string.

`activeobd_ssm2_catalog_3_8_6.csv` is a flat spreadsheet-friendly view of the same records. Empty optional source fields are left empty; no values were inferred to fill them.

The ROM-scoped live-evidence matrix is `ssm2-live-evidence-row-matrix-2026-12-27.csv`; its row statuses distinguish verified positive E8, unverified-only, separate TCU-side candidates, and not observed. The follow-up `can-isotp-a8-00-reassembly-11-logs-2026-12-27.md` deduplicates 11 CAN-bearing logs and records 24 unique positive exchanges for `52421A4007` and 47 for `6202154007`. The matrix has a dedicated `ROM_620215_CAN_verified_raw_AA` column for the 25 exact rows observed in verified CAN captures whose raw AA response identifies ROM `6202154007`; the separate `ROM_620215_CAN_app_ROM_only` column retains qualified app-header-only archive evidence. The `7E1/7E9` endpoint remains module-role UNKNOWN, and its `00004A` address match is not a confirmed CAN TCU mapping.

## 2. Generic AA builder metadata — 52 records

`activeobd_aa_catalog_3_8_6.json` is the separately recovered set of 52 AA-object allocations from the Dart AOT builder at `0x0036E544`. It preserves allocation site, formula text, raw byte/bit indexes, names, and unit enum. `activeobd_aa_catalog_3_8_6.csv` is its flat view.

These are **not** 52 additional SSM2 descriptors. Their byte/bit fields are raw builder metadata; endpoint, applicability, address mapping, and polling eligibility are unresolved. Do not append them to the 164-row SSM2 polling catalogue.

## 3. Generic OBD descriptor initializer — 45 records

`activeobd_generic_obd_catalog_3_8_6.json` and `.csv` export the 45-row generic OBD/CVT descriptor view of the first 45 allocations at ELF `0x36E544` / AOT PC `0x173884`. Each row retains its ID, exact allocator `BL 0x3AD970` callsite, min/max, formula, label, description, unit enum and symbol where the initializer actually stores one. The source reconstruction is documented in `activeobd_3.8.6_recovered/recovery-notes/05_activeobd_subidash_audit_handoff_2026-12-20.md`, section 5.

The 45 rows match the first 45 of the 52 AA builder records one-to-one by exact allocation site. Thus the 45-row descriptor export and 52-row AA export are two overlapping views of the same initializer, not two additive populations. The remaining seven AA allocations are not rows in this 45-row descriptor table. This is a generic OBD/CVT catalog, not a UI catalog and not 45 Subaru SSM2 addresses. It has no established Subaru ROM applicability or endpoint mapping; keep it out of production polling until those links are independently proven.

## 4. Combined package and integrity

`activeobd_catalog_3_8_6_full_recoverable.json` packages the original SSM2 and AA-builder families. The 45-row generic OBD/CVT view is exported separately to avoid double-counting its shared allocation sites. `manifest.json` contains byte sizes and SHA-256 hashes for all exports.

The SSM2 JSON hash matches the previously audited source (`20981d6c8a0b9f847972ae186b2a2b7224d0ab5ba7e9cdb822050005820c2214`). The AA JSON hash matches the source asset already present in the project (`3b4f9b12b2f43113b75e0c67e2a39ce2dc53547ed5b240d44a026b71656d2ef9`).

## 5. UI/capability metadata exports — separate evidence families

`mode44-capability-records.json` / `.csv` contain 28 normalized `Mode44` entries from the captured S21 runtime JSON: 14 supported and 14 unsupported. These are **one vehicle/session's observed values**, not a universal capability catalog. The original snapshot remains in the ActiveOBD research workspace and is not copied into production assets.

`c59-nested-map-key-inventory.json` / `.csv` contain 28 statically recovered keys inserted into the C59 `+0x3F` nested Map: 27 string keys and one non-string `_dzd` key. The callback results are forwarded unchanged, but their values and semantics remain UNKNOWN. Although 27 names overlap Mode44 keys, the two sets have separate producer paths and must not be merged.

`static-capability-descriptors-export.json` consolidates the proven capability parser schema: eight flag fields, `Ky` conversion semantics and capacities, Mode44 shape, 28 nested-map callback keys, and the `Sz` (7 values) / `Uz` (3 values) enum tables. It is a static evidence inventory, not a usable per-ROM PID support bitmap. Seven flag-array producers remain UNKNOWN; `ECUFlags` uses a separate unresolved `Jy` conversion. The relationship between these arrays and SSM2 A8 `ecuReg` applicability is not established. Its companion `static-capability-descriptors-evidence.md` records the boundaries and source evidence.

`remaining-ui-capability-metadata-families.md` records the family classification and evidence boundaries. The previously mentioned “45 UI records” are the generic OBD/CVT descriptor rows in section 3, not a separate UI-only catalog. `PIDFlags` and extension arrays remain unresolved and are not an A8 applicability map.

## 6. Runtime capability snapshot — recovered separately

Correction to the earlier status: the private `obdConnectionCaps.json` is not embedded in the recovered APK, but a pre-existing runtime copy was extracted from the test Samsung Galaxy S21 on 2026-12-26 using `run-as` (the file's device timestamp predates extraction). The source and provenance are documented in the separate ActiveOBD research workspace at `diagnostics/samsung/caps-capture-2026-12-26/README.md`; SHA-256: `783CC4E0916E76E4F35F2C4FF17E7EC3BAFCE31705BD3F59600439906797D089`.

This is one vehicle/session snapshot (`ECUID=6202154007`), not a universal capability template and not a recording of the file-creation event. The parser transforms several flag strings into Boolean lists, but the relationship between `PIDFlags`/extension arrays and the 164-row SSM2 descriptor applicability map remains **unproven**. `ECUFlags` has a separate unresolved conversion. Do not fabricate missing values, synthesize these fields from AA bytes, or package this vehicle-specific snapshot as a production asset. The isolated AVD runtime creation event also remains unobserved.

## 7. SSM4 catalog — recovered from the earlier ReverseAOBD extraction

The bounded `ssm4-catalog-inventory.md` search covered only the `activeobd_3.8.6_recovered` tree and did not find SSM4 descriptor rows there. A separate, earlier extraction in `ReverseAOBD/evidence/obd-info-item-catalog-reconstruction-2026-12-21.md` had already decoded the second embedded PP payload from the same ActiveOBD 3.8.6 ARM32 build: **86 SSM4 records** (21 `mirror`, 65 `ext`). The original JSON and full TSV are now included as `activeobd_ssm4_catalog_3_8_6.json` and `activeobd_ssm4_info_item_catalog_86.tsv`. Thus “no SSM4 rows in the bounded recovered tree” must not be read as “ActiveOBD has no recovered SSM4 catalog”. See `CATALOGS_COMPLETE_2026-12-27.md` for the complete inventory and provenance.

## 8. Interpretation boundary

These are the catalog families currently recovered from the available 3.8.6 artifacts, not proof that every entry is applicable to every ECU/TCU/ROM. The static SSM2 catalogue has no explicit ROM or endpoint field. Keep the evidence crosswalks, live captures, ROM-specific definitions, and applicability decisions separate from these source records. The complete list of separate families, duplicates, and supporting capability metadata is in `CATALOGS_COMPLETE_2026-12-27.md`.

## 9. Capability metadata versus SSM2 applicability

`capability-metadata-vs-ssm2-audit.md` compares the C59 capability parser and acquisition paths with the 164-row SSM2 catalog and the captured ROM evidence. No direct producer-to-consumer link from C59 `PIDFlags`, extension/mirror arrays, `Mode44`, or the C59 `+0x3F` nested Map to SSM2 `ecuReg` applicability is established. The report distinguishes the three unrelated `+0x27` fields and records the separate RomRaider AA-selector coordinate correspondence; it does not equate those raw AA vectors with C59 `PIDFlags`.

## 10. Raw E8 and formula audit

`raw-e8-formula-validation-2026-12-27.md` maps real E8 payload bytes from the `6202154007` ActiveOBD HCI capture, the `5242164007` SubiDash K-Line ECU batches, and the separate `52421A4007` IAM read. It distinguishes directly observed raw bytes from arithmetic applied to static formula strings. Multi-byte Engine Speed and MAF groupings in the `5242164007` batch are explicitly inferred from independent RomRaider ranges plus ActiveOBD `rsize`/anchor metadata; the ActiveOBD descriptor-to-selected-list grouping and formula execution remain unproven. No decoded telemetry output is claimed for the `5242164007` batch.
## 11. A8 address-list selection and E8 response width

`a8-address-list-builder-dataflow-2026-12-27.md` and `e8-request-consumer-dataflow-2026-12-27.md` reconstruct the confirmed chain: numeric register key → request-context Map/range/cache lookup → selected request-context `+0x1B` GrowableList → Bz `+0x27` → A8 address-word serialization and E8 response parsing. The serializer walks the exact list in index order. The E8 parser obtains `count` from `Bz+0x27.length`, requires at least `2*count` normalized hex characters, and emits exactly `count` bytes. Caller `rsize` is used in upstream range/cache eligibility; it does not determine E8 response width.

The request-context runtime class and the constructor/source Map that populate its `+0x1B` list remain UNKNOWN. The A8 builder receives that list already populated and copies the reference directly into Bz; no list producer has yet been tied to the SSM2 IA catalog or the B70 resolver lists. Do not infer the list from `ecuReg`, `rsize`, C59 flag positions, or equal numeric field offsets.

## 12. Capability gates, connection header and catalog availability

`capability-gate-to-ssm2-dataflow-2026-12-27.md` separates three mechanisms: (1) `0x5CECFC` preflight gates whether capability acquisition runs; (2) C59 fields such as `PIDFlags` / `VDCExtPIDFlags` gate sub-branches within acquisition; (3) C5A connection fields gate ECU/CVT `ATSH00` header selection. No direct C59 flag/Mode44/nested-Map → A8 address-list edge was found in the inspected paths.

One confirmed metadata-to-connection edge is `incoming context+0x23 → C59+0x73` (parser label `FuelType`) → C5A+0x23 → ECU/CVT header selector bit 3. Its value semantics remain UNKNOWN. In the A8 path, `0x5A3070` invokes the same selector helper on request-context child `+0x03`, but the child's runtime class/identity relative to C5A is not established; do not assume the FuelType edge necessarily selects the header for every A8 request.

The separate B70 `+0x4F` availability list contains numeric keys from the JA SSM2 catalog Map (record indices 1..164), filtered by C5A/lC provider state using SSM4 mirror metadata, then resolved to LA descriptors. These are catalog record keys, not `ecuReg` wire addresses. The sibling B70 `+0x4B` path reads C59 fields. No pointer/dataflow edge from either B70 list/resolver result to the A8 request-context Map or its `+0x1B` address list is established. `0x5B5640` is a separate C5A `+0x33` range/cache/predicate path with internal service selector `0x3E`, not the A8 `0xA8` address-list selector.

## 13. Interpretation boundary

The current evidence confirms how an already-populated request-context address list becomes A8 words and how its length controls E8 parsing. It does not yet identify the request-context class/list producer or prove a per-ROM applicability relation from the C59 capability model, B70 availability list, or static SSM2 metadata to that list. Keep these unknowns explicit; no production polling expansion or new PID support claims are justified by this extraction.

## 14. Communication protocol catalog

`vehicle-communication-protocol-catalog.json` and `docs/activeobd-communication-protocol-catalog-2026-12-27.md` separate diagnostic protocols (SSM2, SSM4, generic OBD), physical transports (K-Line, CAN/ISO-TP), adapter interfaces (OpenPort, USB KKL, ELM327), and host links (USB, Bluetooth SPP/RFCOMM). They also separate ActiveOBD static evidence from SubiDash implementation and real capture evidence. SSM4 catalog existence is confirmed, but no live SSM4 negotiation/session is present in the reviewed captures. SubiDash A8 01/A0/B8 implementation details are not attributed to ActiveOBD without direct evidence.

## 15. Internal enum and mode catalog

`activeobd-enum-catalog-3_8_6.json` exports 15 enum families and 62 values, including generic OBD protocols, OBD connection modes, FETCH/STREAM modes, OBD profiles, three separate SSM library enums, library/client users, cache selectors, diagnostic operations, connectivity types and SSM auth-failure values. It separately records incomplete/string-only DTC_TYPE and unit-system anchors. `docs/activeobd-enum-catalog-2026-12-27.md` explains the families in plain language. Ordinals are internal enum indexes, not wire values; enum presence alone does not prove an operational protocol or user-facing feature. Source: `ReverseAOBD/evidence/enum-metadata-revalidation-2026-12-21.md`, `docs/capabilities-emulation.md`, and `diagnostics/samsung/caps-capture-2026-12-26/static-capability-descriptors-export.json`.

## 16. DTC workflow inventory

`activeobd-dtc-workflow-catalog-3_8_6.json` and `docs/activeobd-dtc-workflow-catalog-2026-12-27.md` record the recovered DTC read/clear operation labels, UI strings, static service-0x19 request-object arguments, and two related service-0x22 builder inputs. The final transmitted bytes and adapter-writer edge are not proven; this is a workflow evidence catalog, not a decoded DTC protocol specification or Learning catalog.

## 17. Runtime profile / feature-map sample

`activeobd-runtime-profile-sample-6202154007.json` preserves the non-MAC `profile.json` and `iismc.json` values captured alongside the S21 capability snapshot: 216 numeric string keys, with string values `"true"`/`"false"` (70/146). Keys are not decoded and this is one vehicle/session sample, not a universal capability table. See `docs/activeobd-runtime-profile-catalog-2026-12-27.md`.

## 18. BLE/GATT transport schema

`activeobd-ble-transport-schema.proto` is the packaged source schema and `activeobd-ble-transport-schema.json` is its structured export: 31 messages and 72 fields. It describes generic BLE/GATT operations only, not OBD/SSM framing. See `docs/activeobd-ble-transport-schema-2026-12-27.md`.

## 19. Session initialization catalog

`activeobd-session-initialization-catalog-3_8_6.json` and `docs/activeobd-session-initialization-catalog-2026-12-27.md` collect internal init operation IDs/timeouts, startup request callsite inventory, capability validation builder inputs, service-0x22 tuples, and the separate runtime ELM bootstrap/header observations. Internal IDs are not wire values; request bytes and some semantic joins remain UNKNOWN.

## 20. Dynamic availability-list schema

`activeobd-dynamic-availability-list-schema-3_8_6.json` describes the two distinct `ObdServiceIsolate` runtime GrowableLists at `+0x4B` and `+0x4F`, their initializers, callbacks and filtering inputs. The actual list contents and numeric-key meanings are not recovered; this is a runtime collection schema, not a static PID catalog. See `docs/activeobd-dynamic-availability-list-catalog-2026-12-27.md`.

## 21. Learning-related scalar index

`activeobd-learning-related-scalar-index-3_8_6.json` is a derived title-based index of 31 SSM2 and 9 SSM4 individual descriptors whose titles mention Learning, Ignition or Knock. It preserves the source record keys and metadata. It does not establish a Learning Tables implementation, shared RAM region, axes or matrix decoder. See `docs/activeobd-learning-related-scalar-index-2026-12-27.md`.
