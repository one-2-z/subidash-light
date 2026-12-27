# ActiveOBD 3.8.6 — static capability descriptor export

Date: 2026-12-27  
Target: ARM32 Dart AOT, `extracted/lib/armeabi-v7a/libapp.so`  
Export: `static-capability-descriptors-export.json`

This export consolidates the capability parser shapes, the proven flag-string conversion, the known Mode44 field shape, and the 28 nested-map callback keys recovered from the binary. It is a static evidence inventory. The preserved `obdConnectionCaps.json` is used only as a sample key inventory and a cross-check of field lengths; its values are not treated as universal applicability data.

## Proven flag parser

The shared helper at ELF VA `0x3FCE34` converts a String into a fixed-size `Ky` Boolean list. Each input character is tested independently: exactly `"1"` yields `true`; every other character yields `false`. The allocated list capacity is the call's integer argument multiplied by 32, and remaining positions stay false. This is not hex decoding and does not expand bytes into bits.

| Field | C59 offset | Capacity argument | Boolean slots | Producer status |
|---|---:|---:|---:|---|
| `CVTFlags` | `+0x23` | 4 | 128 | UNKNOWN |
| `PIDFlags` | `+0x27` | 44 | 1,408 | UNKNOWN; read by preflight |
| `ECUExtPIDFlags` | `+0x2B` | 44 | 1,408 | UNKNOWN |
| `CVTExtPIDFlags` | `+0x2F` | 44 | 1,408 | UNKNOWN |
| `TPMSExtPIDFlags` | `+0x33` | 4 | 128 | UNKNOWN; C5A read is not a C59 write |
| `VDCExtPIDFlags` | `+0x37` | 4 | 128 | UNKNOWN; read by preflight |
| `ECUMirrorPIDFlags` | `+0x3B` | 4 | 128 | UNKNOWN |
| `ECUFlags` | `+0x1F` | n/a | UNKNOWN | CVT-labelled response source confirmed; separate `Jy` List<int> conversion unresolved |

For the preserved S21 sample only, `PIDFlags` contains 128 characters and therefore produces 1,408 Boolean slots; `CVTFlags` contains 100 characters and produces 128 slots. `ECUExtPIDFlags`, `CVTExtPIDFlags`, `TPMSExtPIDFlags`, `VDCExtPIDFlags`, `ECUMirrorPIDFlags`, and `CVTMirrorPIDFlags` are empty strings in that sample. These sample facts do not establish a general ECU/ROM rule.

## Mode44 and nested map are distinct producers

The parser crosswalk maps C59 `+0x63` to `Mode44`, a Map converted through `Tz`. The live acquisition stores the awaited result of `0x5B6D3C(C5A)` at `0x5CA4A8`. The AOT pool contains a `Sz` enum with seven named failure states (`FAILURE_NONE` through `WARNING_ZERO_KEY`), but the direct mapping from those enum values to the nested JSON members `Supported` and `Hint` has not been recovered. The preserved sample contains 28 Mode44 keys, exported as a sample inventory in the JSON.

The pool also contains `Uz` with three exact values: `STREAM_NONE` (index 0), `STREAM_MULTI_PID` (index 1), and `STREAM_SINGLE_PID` (index 2). The parser crosswalk associates `Vz` descriptors at C59 `+0x67` (`TCUSSMAuth`) and `+0x6B` (`ECUStream`) with `Uz`; the nested member-to-enum mapping remains unresolved. `TCUStream` at `+0x07` is a nullable String copied from a request object's `+0x13`, initially the empty String.

Separately, C59 `+0x3F` is a nested collection populated by 28 callback operations: `0x5CA75C → 0x5CB49C → 0x3F8C34 → 0x3F8C74`. The callback wrapper carries selector `FetchSequenceMode44Command`. Static initializer decoding recovers 27 string keys (`OilTemp` through `CVTTurbRev`) and one non-string object key `_dzd`. Each callback result is inserted without a proven semantic interpretation. The final dynamically dispatched callback target remains unresolved.

The two producers share the incoming C5A connection object, but the inspected `0x5B6D3C` body receives C5A only and does not load C59 `+0x3F`. There is no direct Map-to-Mode44 dataflow in the inspected call graph. The 27 decoded names overlap with 27 sample Mode44 names; that name overlap does not prove common values or shared producer. `_dzd` must not be relabelled as `CVTFWSpeed` without further evidence.

## Applicability boundary

The recovered C59 `PIDFlags`, extension arrays and mirror arrays are parser wrappers. The SSM2 A8 descriptor list and the Bz request object's `+0x27` are separate structures. No direct producer/consumer edge from C59 `PIDFlags`, `ECUExtPIDFlags`, `CVTExtPIDFlags`, `Mode44`, or mirror arrays to the SSM2 `ecuReg` catalog or A8 applicability checks was found in the inspected paths. Therefore this export contains no PID-to-RomRaider applicability mapping and makes no claims about which PID is supported by a given ROM.

## Evidence and provenance

- `AOT_3fce34_flag-string-to-bool-list.asm.txt`: helper body and source ELF SHA-256 embedded in its header; helper VA `0x3FCE34`, size `0x25C`.
- `AOT_3fad18_candidate.asm.txt`: per-field capacity arguments and model field stores.
- `supplemental-json-field-provenance-crosswalk.md`: parser Field mappings, live source statuses, and separation of parser mapping from final JSON serialization.
- `AOT_5ca75c_raw.asm.txt`, `AOT_5cb49c_raw.asm.txt`, `AOT_3f78dc_raw.asm.txt`, `AOT_3f8c34_raw.asm.txt`, `AOT_3f8c74_raw.asm.txt`: callback callsites, closure construction, C59 nested collection dereference, and insertion path.
- `supplemental-mode44-vs-nested-map-producer-separation.md`: independent Mode44 and nested-map producer assessment.
- `README.md` and `obdConnectionCaps.json`: provenance and schema of the preserved S21 runtime sample. The JSON file SHA-256 is recorded in the export.

All input hashes are embedded in `static-capability-descriptors-export.json`. The export's `source_hashes` include the original `libapp.so`, runtime sample, and each retained assembly/report input. Hashes are SHA-256 over the files at the listed workspace paths.

## Known unresolved items

- Live producers for `CVTFlags`, `PIDFlags`, `ECUExtPIDFlags`, `CVTExtPIDFlags`, `TPMSExtPIDFlags`, `VDCExtPIDFlags`, and `ECUMirrorPIDFlags`.
- Exact `Jy` String-to-List<int> conversion for `ECUFlags`.
- `Sz` / `Uz` enum value names and meanings, plus Mode44 `Hint` semantics.
- Final C59 JSON conversion and whether the nested `+0x3F` Map becomes the serialized `CVTMirrorPIDFlags` value.
- Whether any of these arrays are consumed by the SSM2 A8 PID applicability/catalog path.

No source APK, ELF, runtime capture, or SubiDash production file was modified to create this export.
