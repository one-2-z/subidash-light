# Embedded ObdInfoItem catalog reconstruction

Date: 2026-12-21  
Target: ActiveOBD 3.8.6, Android ARM32, Dart 3.9.2  
Method: static PP extraction + ARM32 Jadart disassembly; no APK/device/runtime changes.

## Embedded payload and decoder

- Blutter PP `+0x1A68` identifies `pA._TAd`, a static late `String` at isolate offset `+0xB58`.
- PP `+0x1A64` is `List<int>(45866)`, the encoded byte payload.
- PP `+0x1A1C` is `List<int>(48)`, the decode key.
- Jadart orphan wrapper `0x372EDC` loads the blob from PP `+0x1A64` and calls `0x313EA8`.
- `0x313EA8` loops over the 45,866-byte input, reads the 48-byte key at PP `+0x1A1C`, and computes:

  `decoded[i] = (~(blob[i] XOR key[i mod 48])) & 0xFF`

- The actual static field initializer is `init:_TAd` at `0x373C0C`. It calls PC-relative target `0x3B0708` (ELF `0x5AB3C8` thunk -> `0x4027CC`, which loads PP object `+0x4B57`) and then PC-relative target `0x178F80` (ELF `0x378C40`), a GDT-heavy adapter. That adapter has no direct BL to `0x372EDC`; the final indirect/dynamic edge from the initializer to the blob decoder is not closed.
- The orphan wrapper at `0x372EDC` has no retained Function owner/direct caller in the current Jadart Function map. It loads the PP list adjacent to the `+0x1A64` blob and calls `0x313EA8`. The PP field identity, the initializer's use of a nearby helper object, the exact blob/key references, decoder body and decoded JSON support a high-confidence but indirect association with `pA._TAd`; do not describe it as a direct call edge.
- JA initializer `0x373198` loads `pA._TAd` from isolate `+0xB58` through PP Field reference `+0x1A68` and the late-static initialization path. Typed adapter `0x372EA0` uses PP Type `Map<String,Object?>` at `+0x518` and enters `0x45FB6C` -> `0x304178` / JSON parser body `0x305650`.
- Factory `0x373244` builds `Map<int,LA>`; closure `0x3732E0` parses each JSON String key to int through `0x208F60`, creates the descriptor through `0x3733B0`, and inserts it through Map put `0x201694`.

## Separate SSM2 IA descriptor producer

The IA instance producer is distinct from the 164-record `Map<int,LA>` path above:

- `0x371F4C` is the sole direct BL caller of `0x37201C` in a whole-image census (1,065,222 decoded instructions / 17,968 code ranges).
- `0x371F4C` calls allocator stub `0x5A8684`; its immediate tag is `0x00BF771C`, identifying CID `0xBF7` / 3063, class IA. It passes the allocated IA as `r1` and a source Map as `r2` to `0x37201C`.
- `0x37201C` performs 13 PP-object-keyed GDT-dispatched source-Map lookups and stores to receiver byte offsets `+0x04/+0x08/+0x0C/+0x10/+0x14/+0x18/+0x1C/+0x20/+0x24/+0x28/+0x2C/+0x30/+0x34`; ten match the declared Jadart IA fields, while `+0x08/+0x18/+0x24` are extra stores not represented in the declared field list. Of the 13 PP objects, only five are String CID 94; eight are other CIDs/native functions. Thus not all lookups can be labeled JSON string-key lookups. Their semantic roles are unresolved. The initializer returns to `0x371F4C`, which inserts the IA into a Map via `0x201694`.
- `0x37201C` is owned by a retained HA/CID 3064 closure, but its `r1` receiver is IA/CID 3063 as proven by the caller's allocation tag. Do not infer the allocated receiver CID from the closure owner.
- Separate `pA.init:_UAd` at `0x372F04` calls allocator `0x5A8630` for CID 3069 / class AA (size `0x58`, field_count 0) and inserts those objects into a Map. This is not the IA allocator path; the relation of that AA Map to the IA factory's source Map is unproven. The similarly named lowercase `pA.init:_uAd` is a different static getter at `0x3FA8F8`.
- The exact semantic names of the individual IA lookup keys and the source Map's identity as the nested `SSM2` JSON object or another Map remain to be confirmed. This IA producer is not the `0x3733B0` LA constructor and is not proof that IA fields reach the A8 builder or the post-response formula evaluator.

Full raw evidence and whole-image direct-call census: `evidence/ssm2-ia-descriptor-producer-arm32-2026-12-21.txt`.

## Decoded catalog shape

The independently decoded payload is valid UTF-8 JSON with exactly 164 records and contiguous keys `"1"` through `"164"`. Every record contains an `SSM2` object.

| Field | Meaning from the decoded data |
|---|---|
| JSON key | Internal record index, 1..164 |
| `title`, `alias` | Parameter name and short label |
| `exportable` | Whether the record is marked exportable |
| `valueType`, `unitLabel`, `decimalPrec` | Presentation/value metadata |
| `diesel` | Optional diesel-specific marker |
| `SSM2.ecuReg` | SSM2 ECU register identifier |
| `SSM2.rsize` | Register data size |
| `SSM2.bytenr`, `SSM2.bitnr` | Byte/bit selector metadata |
| `SSM2.formula` | Conversion formula |

Counts: 164 records; 164 `SSM2` objects; 164 unique `ecuReg` values; 151 `exportable=true`, 13 `false`; 9 `diesel=true` and 155 records without a `diesel` field.

The numeric keys 1..164 are record indices, not ECU register identifiers and not standard Mode 01 PID numbers. The SSM2 `ecuReg` field is the register identifier carried inside each record. Its wire encoding still requires confirmation from the request serializer/transport path.

## Second embedded catalog: SSM4

A second independent PP payload is present:

- PP `+0x1AFC`: `List<int>(19166)`, the encoded SSM4 JSON.
- It uses the same 48-byte key at PP `+0x1A1C` and the same byte transform.
- Blutter identifies static field `pA._hAd` at isolate `+0xAC0`; its Jadart initializer `0x373BE4` loads PP `+0x1AFB` (tagged reference to the list at `+0x1AFC`) and calls `0x313EA8`.
- Decoding produces valid UTF-8 JSON with 86 records, sparse keys ranging from 0 through 300.
- Every record has an `SSM4` object. The nested schema is `psize` plus either `mirror` or `ext`, and a conversion `formula` where present.
- Counts: 21 records carry `SSM4.mirror`; 65 carry `SSM4.ext`.

The related static key strings are independently decoded:

| Field | Isolate offset | Initializer | Decoded string |
|---|---:|---:|---|
| `pA._iAd` | `+0xAC4` | `0x373BBC` | `SSM4` |
| `pA._jAd` | `+0xAC8` | `0x373B6C` | `mirror` |
| `pA._kAd` | `+0xACC` | `0x373B94` | `psize` |

The descriptor constructor `0x3733B0` uses these keys while loading the SSM4 metadata. Raw instruction flow stores the numeric value read through `pA._jAd` / `mirror` into descriptor `LA +0x23`, and the value read through `pA._kAd` / `psize` into `LA +0x27`. Therefore `LA +0x23` is an SSM4 mirror value, not the JSON record key. The B70 +0x4F filter consumes this field as the index into one of its selected provider collections.

The SSM4 record-key set has 76 numeric values in common with the SSM2 key set 1..164; 10 SSM4 keys are outside that SSM2 range. However, all 76 same-key record pairs differ in both top-level title and alias. SSM2 `ecuReg` has 14 numeric collisions with SSM4 `mirror` and 5 with SSM4 `ext`, but those colliding pairs also have different titles/aliases. Therefore neither record-key equality nor numeric register/address equality is a supported semantic join.

### Candidate SSM2↔SSM4 alias crosswalk

Exact normalized alias equality yields **43 SSM4 rows matched to SSM2 rows across 41 unique aliases**: 8 SSM4 mirror rows and 35 SSM4 ext rows. SSM2 aliases are unique; two aliases occur on multiple SSM4 rows (A/F Sensor#1 and Engine Oil), so this is not universally one-to-one. Examples:

| SSM2 parameter | SSM2 ecuReg | SSM4 parameter | SSM4 field |
|---|---:|---|---|
| Engine Speed (Rev) | `00000F` | Engine Speed | mirror `0c` |
| Mass Air Flow (MAF) | `000014` | Mass Air Flow | mirror `10` |
| Vehicle Speed (Speed) | `000010` | Vehicle Speed | mirror `0d` |
| Intake Air Temperature (Intake) | `000012` | Intake Air Temperature | mirror `0f` |
| Alternator Duty | `00003A` | Alternator Duty | ext `0b2` |
| Memorized Cruise Speed | `00010A` | Memorized Cruise Speed | ext `0e3` |

The full 86-row candidate table is `activeobd-ssm2-ssm4-alias-crosswalk-2026-12-21.tsv`, generated by `export-ssm2-ssm4-alias-crosswalk.py`. This alias relation is the leading candidate for the association used by LA, because the constructor reads the global SSM4 payload and extracts its SSM4/mirror/psize fields. However, the exact constructor lookup operation has not yet been recovered at instruction level; treat every alias pair as a candidate cross-reference, not a proven runtime join or wire mapping.

## Relationship to the earlier 45-row catalog

The earlier 45-row catalog is a separate metadata extraction and must not be silently merged with either embedded table. Sixteen numeric values overlap between earlier catalog IDs and `SSM2.ecuReg`, but numeric equality alone does not establish a mapping. More significantly, 12 of the earlier 21 Mode 01 PID candidates match values in `SSM4.mirror`; the remaining 9 have no matching mirror value in the 86-record SSM4 table. These matches explain why some candidate values look like standard PIDs, but they are SSM4 mirror metadata, not proof of standard Mode 01 wire requests.

Examples of the SSM2 numeric collisions:

- Earlier `0x00C` / “Rev” numerically collides with SSM2 `00000C` / “Air/Fuel Learning #2”.
- Earlier `0x00D` / “Speed” collides with SSM2 `00000D` / “Manifold Absolute Pressure”.
- Earlier `0x02F` / “Fuel Level” collides with SSM2 `00002F` / “Radiator Fan Control”.
- Earlier `0x044` / “Fuel/Air” collides with SSM2 `000044` / “Air/Fuel Sensor #1 Resistance”.

The earlier 24 Subaru-specific catalog IDs do not match the decoded SSM4 `ext` values or SSM2 `ecuReg` values. Their mapping remains unresolved. The earlier Mode 01 PID-candidate labels should be treated as SSM4-mirror candidates only where an exact mirror match exists; they are not proven wire Mode 01 PIDs.

## Reproducible export

Run from repository root:

```powershell
python evidence\export-obd-info-item-catalog.py
```

The script regenerates both embedded tables:

- `evidence/activeobd-obd-info-item-catalog-2026-12-21.json`
- `evidence/activeobd-obd-info-item-catalog-2026-12-21.tsv`
- `evidence/activeobd-ssm4-item-catalog-2026-12-21.json`
- `evidence/activeobd-ssm4-item-catalog-2026-12-21.tsv`

The TSV preserves both the useful flattened SSM2 fields and the complete compact JSON record in `record_json`.

## Remaining availability questions

- Confirm the exact SSM4-map lookup key used by the `LA` constructor to enrich SSM2 records.
- Resolve the nested provider-wrapper list writers and element semantics used by the B70 +0x4F availability gate.
- Trace `SSM2.ecuReg` through the generic command/request serializer to exact transmitted bytes and response decoder.
- Reconcile the separate 45-row catalog and the 164-row SSM2 config only through proven object-flow, not numeric equality.
