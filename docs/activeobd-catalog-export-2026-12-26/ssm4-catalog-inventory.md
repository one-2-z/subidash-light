# ActiveOBD 3.8.6 ARM32 — SSM4 catalog source inventory

**Date:** 2026-12-27  
**Scope:** read-only inventory of recovered Dart/AOT, Jadart exports, Ghidra exports, scripts, and diagnostics under this recovered ActiveOBD 3.8.6 tree.  
**Result:** no SSM4 telemetry/descriptor catalog records were recovered from the available artifacts. The evidence supports SSM4 mode/library markers, an SSM4 DTC parser type, an SSM4 authentication-provider builder, and two method-name strings. These are protocol/runtime plumbing evidence, not catalog rows.

## Findings

### Catalog records and schema

| Item | Recovered count | Status | Evidence |
|---|---:|---|---|
| SSM4 descriptor/telemetry records | **0** | **UNKNOWN / unavailable in this recovery** | No record table or initializer sequence is present in the searched recovered sources. |
| SSM4 record fields | **0** | **UNKNOWN / unavailable in this recovery** | No SSM4 record instances were found from which field names or values could be enumerated. |
| SSM4LIB enum instances in the full pool export | 3 | **CONFIRMED** | Pool offsets `0x365f`, `0x3a67`, `0x3a73`; all carry `_name="SSM4LIB"` and enum `index=1`. |
| SSM4 enhanced mode enum instances | 2 | **CONFIRMED** | `OBD_MODE_SSM_ENHANCED_VERSION4` index 3 and `OBD_MODE_SSM_ECU_ONLY_ENHANCED_VERSION4` index 5. |
| SSM4 method-name strings | 2 | **CONFIRMED** | `onSSM4ARequest` at pool offset `0x3667`; `respondSSM4A` at `0x366b`. |

The zero above is a count of recoverable catalog rows in this workspace, not a claim that ActiveOBD contains no SSM4 catalog internally. Dart source was not recovered and the AOT snapshot is only partially reconstructed. The available data cannot support an export of SSM4 JSON/CSV records or a field schema. No synthetic/placeholder records have been emitted.

### Recovered SSM4-related functions and callsites

| ELF VA | Evidence | What is established | What is not established |
|---:|---|---|---|
| `0x3f3678` | `AOT_3f3678.c`; pool xref for `ObdSSM4DTCParser` | Helper allocates an object and passes the `ObdSSM4DTCParser` name object to `AOT_31442c`; consistent with constructing/registering an invocation descriptor for that parser. | Parser's complete behavior, DTC schema, and any relationship to a telemetry catalog. |
| `0x401db0` | `AOT_401db0.c`; pool xref for `ObdServiceSSM4AuthProvider` | Builder allocates an object, attaches the `ObdServiceSSM4AuthProvider` name through `AOT_31442c`, and fills wrapper fields. | Exact Dart class/member semantics, authentication payload, and any catalog contents. |
| `0x5c049c` → `0x401db0` | `capability-filter-disasm.txt` | Direct callsite to the SSM4 auth-provider builder; result is stored at offset `+0x43` of the object in `r2`. | Semantic name of that destination field and exact downstream authentication exchange. |
| `0x18d1b0` / `0x196888` | String-object anchors for `onSSM4ARequest` / `respondSSM4A` | The method-name literals exist in the AOT string section and are referenced by ObjectPool string entries at offsets `0x3667` / `0x366b`. | Direct AOT instruction callsites were not resolved. |

The Ghidra manifest builder (`extracted/build_ghidra_aot_manifest.py`, `SYNTHETIC_RANGES`) explicitly marks these additional code ranges as entrypoints reached from the SSM4 authentication workflow:

| ELF VA | Size (bytes) | Export |
|---:|---:|---|
| `0x51e1bc` | 4,552 | `AOT_51e1bc.c` |
| `0x405484` | 544 | `AOT_405484.c` |
| `0x406bb8` | 476 | `AOT_406bb8.c` |
| `0x51ccac` | 528 | `AOT_51ccac.c` |
| `0x5d9ddc` | 164 | `AOT_5d9ddc.c` |
| `0x5d9e80` | 76 | `AOT_5d9e80.c` |
| `0x5d9ed8` | 248 | `AOT_5d9ed8.c` |
| `0x5a1630` | 236 | `AOT_5a1630.c` |

These are async continuation/code ranges selected for decompilation by the existing manifest script. Their pseudocode contains generic object construction, dynamic dispatch, type checks, and continuation handling. The manifest's workflow label is provenance for why they were exported; it does not identify them as catalog initializers or expose SSM4 descriptor rows.

`SSM4LIB` and `SSM2LIB` appear as sibling enum values in the same pool area: `SSM2LIB` has index 0 and `SSM4LIB` index 1. This is a library/mode discriminator. It is not a list of SSM4 parameter descriptors.

### Source inventory and negative search

The case-insensitive search covered the recovered source and evidence trees, including:

- `jadart_export_t2/` and `jadart_export_t3/` Dart/pool/string exports;
- `extracted/` AOT string-object scans, pool xrefs, Jadart function inventory, Ghidra manifest, and decompiled AOT C files;
- `diagnostics/` pool exports, capability and protocol disassemblies, and prior research notes;
- `recovery-notes/` protocol inventory and audit handoff.

The exact SSM4 strings found are limited to the markers listed above and their duplicated indexes in derived exports. The full pool export includes three `SSM4LIB` enum instances, the two method-name strings, `ObdSSM4DTCParser`, and `ObdServiceSSM4AuthProvider`. The only additional mode records found are the two `OBD_MODE_*VERSION4` enum instances. No SSM4 PID/parameter names, addresses, byte/bit coordinates, formulas, units, labels, bounds, dependency lists, or per-record initializer callsites were found.

The retained SSM2 A8 catalog work describes a separate pipeline (`ecuReg`, `bytenr`, `bitnr`, formula data) and must not be re-labelled SSM4. The earlier recovery handoff's 45 initializer records are generic OBD/CVT additions; it explicitly distinguishes them from Subaru SSM addresses. Neither source can be used to populate an SSM4 export.

## Evidence provenance

All addresses below are ARM32 ELF virtual addresses. The AOT is the app's ARMv7 Flutter/Dart `libapp.so`; decompiler output is machine-derived pseudocode, so function semantics are limited to directly visible instructions and object-pool references.

| Artifact | Role |
|---|---|
| `extracted/lib/armeabi-v7a/libapp.so` | Original recovered AOT binary; primary source for strings and code. |
| `extracted/aot_armv7_string_objects.tsv` | Validated heuristic scan of Dart string objects; contains SSM4 mode and class/method string anchors. |
| `diagnostics/samsung/caps-capture-2026-12-26/aot-arm32-full-pool-export.tsv` | Parsed full ObjectPool export; contains the three SSM4LIB enum instances, the two callback-name strings, and class-name strings. |
| `extracted/ghidra_decompiled_aot/AOT_3f3678.c` | Decompiler output for the DTC parser descriptor builder. |
| `extracted/ghidra_decompiled_aot/AOT_401db0.c` | Decompiler output for the SSM4 auth-provider descriptor builder. |
| `extracted/build_ghidra_aot_manifest.py` | Source of the `SYNTHETIC_RANGES` provenance labels for the eight SSM4 authentication continuation exports. |
| `extracted/ghidra_decompiled_aot/AOT_51e1bc.c`, `AOT_405484.c`, `AOT_406bb8.c`, `AOT_51ccac.c`, `AOT_5d9ddc.c`, `AOT_5d9e80.c`, `AOT_5d9ed8.c`, `AOT_5a1630.c` | Ghidra/Jadart pseudocode exports for the eight SSM4-auth workflow continuation ranges listed above. |
| `extracted/capability-filter-disasm.txt` | Raw A32 disassembly around direct caller `0x5c049c`. |
| `extracted/aot_ssm4_arm32_xrefs.tsv` | Selected PP xrefs including the two SSM4 class-name anchors; no callback method callsites are listed. |
| `extracted/ghidra_aot_manifest.tsv` | Ghidra/Jadart manifest entries for the SSM4 parser and provider helper functions. |
| `extracted/jadart_anchor_xrefs.txt` | Older anchor-search output. Its “no ObjectPool entry” statements for SSM4 method names and `SSM4LIB` are contradicted by the later full pool export; treat those negative statements as superseded. |
| `recovery-notes/03_dart_aot_obd_protocol_inventory.md` | Protocol/mode string anchors and AOT recovery limits. |
| `recovery-notes/05_activeobd_subidash_audit_handoff_2026-12-20.md` | Distinguishes generic 45-record additions from Subaru SSM data; documents SSM2 request/catalog path. |
| `diagnostics/samsung/caps-capture-2026-12-26/supplemental-outer-model-identity-and-catalog-boundaries.md` | Explicitly separates SSM2 A8 descriptors and capability-model flags. |

## Limits and next evidence needed

1. Full Dart source or a complete compatible ARM32 snapshot/class/method reconstruction may expose SSM4 catalog initializers that are not currently recovered.
2. Runtime traces from an adapter/vehicle that actually negotiates SSM4 could reveal dynamically supplied catalog contents or request descriptors; no such SSM4 trace is included in this workspace.
3. The two callback method names need class/member/dispatch reconstruction before their call graph or request/response semantics can be stated.
4. The DTC parser and auth provider are separate SSM4 runtime components. Their existence does not establish a telemetry descriptor table.

## SHA-256 manifest

Hashes are generated from the exact source artifacts in this recovered workspace. The manifest below is completed in `README.md` alongside this report.
