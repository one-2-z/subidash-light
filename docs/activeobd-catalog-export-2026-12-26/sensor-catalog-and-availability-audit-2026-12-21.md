# ActiveOBD 3.8.6 ARM32 — sensor catalog and availability audit

Date: 2026-12-21  
Primary semantic source: existing Blutter ARM32 output for Dart 3.9.2.  
Address validation: Jadart full code-range map and raw ARM32 disassembly.  
Scope: static/read-only; no APK, device, or ECU changes.

**Follow-up:** the exact B70 +0x4F iterator, candidate 164-record SSM2 payload, separate 86-record SSM4 payload, descriptor mirror field and indexed availability gate are documented in obd-service-isolate-4f-gdt-map-key-resolution-2026-12-21.md and obd-info-item-catalog-reconstruction-2026-12-21.md. The candidate SSM2 key domain is 1..164; descriptor +0x23 is an SSM4 mirror value used to index one of two nested provider collections. The SSM2-to-SSM4 join key, provider collection writer/element semantics and wire serializer remain unresolved.

## Executive result

The earlier extraction contains a **45-row sensor/parameter metadata catalog**, but it is not the complete embedded data set. Two separate encrypted PP payloads decode into a 164-record SSM2 table and an 86-record SSM4 table. The SSM2 records carry ECU register IDs and byte/bit/formula metadata; SSM4 records carry psize plus mirror or ext metadata. Exact normalized alias equality yields 43 candidate SSM2↔SSM4 row pairs across 41 unique aliases; this is a useful cross-reference, but the constructor's exact join operation and wire serialization are not yet proven.

The 45-row catalog gives internal IDs, labels, ranges, formulas and units. It is **not yet a proven wire-request table**. Twelve of its 21 standard-looking candidate IDs match values in SSM4.mirror; the other nine do not appear in the 86-record SSM4 mirror set. The 24 extended IDs do not match the decoded SSM4.ext or SSM2.ecuReg sets. None of these numeric overlaps alone proves wire PID/DID serialization.

The static evidence now establishes the core B70 +0x4F admission mechanism, but not the complete population/writer path for its provider collections or the final wire serializer. The separate layers must not be conflated:

1. a global metadata catalog (45 rows);
2. an `ObdInfoItemBloc` state/UI path with `Active` and `Disabled` state labels;
3. an ECU capability-command and private JSON model path;
4. a separate numeric list owned by `ObdServiceIsolate`, consumed by a resolver/filter;
5. an eight-way FETCH enum/dispatcher whose runtime receiver and wire-mode mapping remain unresolved.

## 1. The 45 catalog entries

The authoritative row metadata is in `docs/catalog-45.md`; a machine-readable export is `activeobd-sensor-catalog-2026-12-21.tsv`. The TSV deliberately separates `catalog_id` from `mode01_pid_candidate`, and leaves the actual wire mapping, decoder address and per-ECU availability as `UNKNOWN`.

| Catalog ID | Parameter | Range | Formula | Unit |
|---:|---|---:|---|---|
| `004` | Engine Load | 0–100 | `/255*100` | % |
| `006` | Short-term fuel trim, Bank 1 | -100–99.2 | `/1.28-100` | % |
| `007` | Long-term fuel trim, Bank 1 | -100–99.2 | `/1.28-100` | % |
| `00A` | Fuel pressure | 0–765 | `*3` | Pressure |
| `00B` | Intake manifold pressure | 0–255 | `*1` | Pressure |
| `00C` | Engine RPM | 0–9000 | `/4` | rpm |
| `00D` | Vehicle speed | 0–200 | `*1` | Speed |
| `00E` | Timing advance | -64–63.5 | `/2-64` | ° |
| `011` | Throttle position | 0–100 | `/255*100` | % |
| `02D` | EGR error | -100–99.2 | `/1.28-100` | % |
| `02E` | Commanded EVAP purge | 0–100 | `/255*100` | % |
| `02F` | Fuel level | 0–100 | `/255*100` | % |
| `032` | EVAP pressure | -8.192–8.192 | `/4000` | Pressure |
| `033` | Barometric pressure | 0–255 | `*1` | Pressure |
| `03C` | Catalyst temperature B1S1 | -40–2000 | `/10-40` | Temperature |
| `03D` | Catalyst temperature B2S1 | -40–2000 | `/10-40` | Temperature |
| `03E` | Catalyst temperature B1S2 | -40–2000 | `/10-40` | Temperature |
| `03F` | Catalyst temperature B2S2 | -40–2000 | `/10-40` | Temperature |
| `044` | Commanded fuel/air equivalence ratio | 0–2.0 | `/32767` | λ |
| `046` | Ambient air temperature | -40–215 | `-40` | Temperature |
| `05B` | Hybrid battery remaining life | 0–100 | `/255*100` | % |
| `3E9` | Engine oil temperature | -40–215 | `-40` | Temperature |
| `3EA` | Coolant temperature | -40–215 | `-40` | Temperature |
| `3EB` | CVT oil temperature | -40–215 | `-50` | Temperature |
| `3EC` | CVT ratio | 0–8.0 | `/256` | Other |
| `3ED` | AWD clutch duty | 0–100 | `/2` | % |
| `3EE` | AWD actual current | 0–2000 | `*1` | mA |
| `3EF` | Battery voltage | 0–20.0 | `*2/25` | V |
| `408` | IAM | 0–1.0 | `/16` | Other |
| `409` | Lock-up duty | 0–100 | `/2` | % |
| `40A` | Alternator duty | 0–100 | `*1` | % |
| `40B` | Accelerator pedal | 0–100 | `/255*100` | % |
| `40C` | EGR duty | 0–100 | `*1` | % |
| `40D` | Mass air flow | 0–655.35 | `/100` | g/s |
| `40E` | Intake manifold air temperature | -40–215 | `-40` | Temperature |
| `40F` | Memorized cruise speed | 0–100 | `*1` | Speed |
| `410` | CVT fluid deterioration | 0–200 | `*40/13107` | Other |
| `418` | TPMS front-left | 0–350 | `*1.379` | Pressure |
| `419` | TPMS front-right | 0–350 | `*1.379` | Pressure |
| `41A` | TPMS rear-right | 0–350 | `*1.379` | Pressure |
| `41B` | TPMS rear-left | 0–350 | `*1.379` | Pressure |
| `41C` | VDC front-right wheel speed | 0–200 | `*0.05625` | Speed |
| `41D` | VDC front-left wheel speed | 0–200 | `*0.05625` | Speed |
| `41E` | VDC rear-right wheel speed | 0–200 | `*0.05625` | Speed |
| `41F` | VDC rear-left wheel speed | 0–200 | `*0.05625` | Speed |

The original catalog records also carry an optional symbol field. An absent symbol means the initializer did not store that field; it is not a zero/default value. The catalog's unit enum indices are Temperature=0, Speed=2, Pressure=3, Other=5.

## 2. What the Blutter output adds

The existing Blutter output gives semantic anchors that are not obvious from raw instruction listings:

- PP `+0x120C`: `ObdInfoItemBloc`; the raw tagged-PP load is in `0x373C40`, which the merged map labels `init:_vJb` on class `Ws` / CID 3236 / library `jng`. This proves a semantic string reference in that initializer, not that `Ws` itself is the Bloc class.
- PP `+0x39F8`: `RawPID update block`.
- PP `+0x3CCC`: `ObdGenericCommandWrapper`; PP `+0x3E54` / `+0x3E58`: `OBD Read Mode ` / ` PID `; PP `+0x3FA4`: `Mode 01: `.
- PP `+0x4324`: `ObdReadCapabilitiesCommand`.
- PP `+0x43A0`: `ObdConnectionCapabilitiesReader` (initializer `0x3FA3E8` in the existing type-name xref map).
- PP `+0x439C`: `obdConnectionCaps.json`.
- PP `+0x989C`: `PAPIDetails(`.
- PP `+0x98D8` / `+0x98DC`: `ObdInfoItemStateActive data:` / `ObdInfoItemStateDisabled data:`.
- PP `+0x1694`, `+0x16B0`, `+0x16C4`, etc. contain human-readable catalog labels such as `Engine Rev`, `Vehicle speed`, `Throttle`, `Engine Load`, `Fuel Pressure`, `Coolant` and `CVT Oil`.

These strings confirm that the binary has a named info-item state/UI layer, a raw-PID update concept, and a generic OBD command/mode/PID vocabulary. A string in the pool alone does not prove its caller, branch predicate or wire semantics. The Blutter run recovered 210 unique bodies; it did not recover the relevant bodies for catalog construction, resolver, FETCH selection or dispatcher. Those addresses therefore remain supported by Jadart raw disassembly, with Blutter supplying the semantic labels and enum/type context.

## 3. How availability appears to be represented

### 3.1 Sensor UI state

The AOT pool contains distinct `ObdInfoItemStateInitial`, `ObdInfoItemStateActive` and `ObdInfoItemStateDisabled` data labels. `ObdInfoItemStateInitial` has a concrete ObjectPool load in function `0x4ADD70`; `ObdInfoItemSeriesStateInitial` has a separate load in `0x4ADF3C`. Immediately around the latter, PP contains anonymous-closure references to Blutter classes `Qng.cv` and `Nng.Yu`; both classes expose `Map<String,dynamic> Eub(...)` serializer-shaped methods, as do their callback parameter classes `Png.bv` and `Ong.av`. Their closure bodies are zero-sized `UnknownDartCode` stubs, and there is no direct name-ref edge proving that `cv` and `Yu` are the Active/Disabled classes. The selected whole-image xref table has no entries for the Active, Disabled or RawPID strings; treat that as scanner coverage limitation, not proof that the strings are unused. Overall this is a strong state/serialization cluster, not a recovered state transition.

The CVT-temperature UI function `0x43FAC4` performs a lookup using catalog ID `0x3EB`; the function's string reference is the explicit message that the current OBD connection does not support CVT oil-temperature reading. This confirms at least one feature-specific UI gate tied to a catalog ID. It does not yet establish the generic rule used to activate/disable every row, nor the source collection that supplies the lookup result.

### 3.2 ECU capability command and JSON

Blutter's `ObdReadCapabilitiesCommand` type-name anchor is loaded by AOT initializer/constructor path `0x3F9A08`. That command object has a 10,000 ms timeout and an internal request token `AA` in field `+0x0F`. Its response parser `0x4FDF5C` normalizes the result, checks a leading U+00EA marker and a minimum length of 18 characters, then stores the first 18 characters in command field `+0x1B`. This is a separate Subaru capability exchange, not a standard Mode 01 supported-PID bitmap. `AA` is an internal command token in this object; the static trace does not prove the final bytes on the wire or the ECU's semantic interpretation of the 18-character payload.

The surrounding setup path `0x5CE064` receives `r1=C5A` and `r2=C59`, and creates two C67 command objects with the C5A context at `+0x0B`. Follow-up direct disassembly separates the stores: `0x3F9970`/`0x3F9858` create Jy/C51 wrappers (String + `List<int>`) from C67 `+0x1B` and store them at C59 `+0x1B`/`+0x1F` (`VDCSYSID`/`ECUFlags`); `0x3F9930` and `0x3F98F0` instead return Strings from `C67+0x13.substring(8,36)` and `substring(2,16)`, stored at C59 `+0x43`, `+0x47`, `+0x4B`, and `+0x4F` (`CapsVer`, `ECUID`, `ECUSYSID`, `TCUID`). Thus the AA exchange populates/replaces identity/version slots, not the PID-availability bit arrays. Those flag arrays are distinct C59 fields: `PIDFlags +0x27`, `ECUExtPIDFlags +0x2B`, `CVTExtPIDFlags +0x2F`, `TPMSExtPIDFlags +0x33`, `VDCExtPIDFlags +0x37`, and `ECUMirrorPIDFlags +0x3B` (`experiments/capabilities-emulation/static-trace-notes.md`).

The app separately constructs the private path `Documents/obdConnectionCaps.json` and reads/parses it through `0x5CF7D4` → `0x5CF904` → JSON/model handling → model CID `0xC59` allocation/population. The sole direct caller of that loader is `0x5C03B8`. The `ObdConnectionCapabilitiesReader` type-name anchor is also present in Blutter PP, but no complete mapping from its returned values to individual catalog IDs has been recovered.

The filename's writer/provisioner has not been identified. Therefore the JSON is a confirmed input to the app's capability/model layer, but its contents and the exact mapping from its fields to individual catalog IDs are not recovered. Do not assume the file is bundled or downloaded.

There is also a separate ECU/CVT header-selection path: for an ObdConnection C5A receiver, helper `0x5A1E80` selects header operands `0x7A2` or `0x7E0` from C5A field `+0x23` bit 3; helper `0x5A2400` selects `0x7A3` or `0x7E1`. These become internal `ATSH00...` command strings through `0x314818` and are cached at isolate `+0xC60`. The separate cache-miss guard `0x5A196C` tests C5A `+0x27` bit 3 and fields `+0x2B/+0x2F`. These are ECU/CVT setup/header-selection signals, not proven sensor PID values or per-row availability flags; keep `+0x23` and `+0x27` as distinct fields.

### 3.3 No standard supported-PID bitmap rule recovered

The static search did not find a parser for the usual Mode 01 supported-PID bitmap pages (PID `00`, `20`, `40`, etc.), bit ordering, or a loop that converts those bits into the readable sensor set. A synthetic/mock `0100` response path exists in test evidence, but the inspected C78 response path has no bitmap-bit test or zero-bitmap rejection. Therefore we cannot currently say that ActiveOBD discovers the 45 rows by sending `01 00` and reading a standard bitmap.

### 3.4 Resolver's numeric list

The B70 +0x4F list is populated from an iterator over keys of the JA._vJb compact-hash Map. Its high-confidence but indirect SSM2 payload source has 164 records with keys 1..164; those are internal record indices, not ECU register IDs. Each key resolves to an LA descriptor. Blutter metadata identifies LA +0x1F as bool, +0x23 as int mirror and +0x27 as String psize. The bool at +0x1F selects one of two indexed collections on a nested provider state object; note LA+0x27 is not the nested object's +0x27 List<int>. The callback obtains that state through C5A +0x13 / lC._yPd, checks (C5A +0x0F)+0x33 non-null (C5A +0x0F is a separate StreamController-family CID FA2), indexes the selected collection by the mirror value, then tests bit 3 of the returned tagged element: set rejects, clear appends the original record index. It also calls 0x3F54E0 with lC._KKe and the incoming number +0x7D0, but discards that call's return. Although 76 SSM4 keys numerically overlap 1..164, all same-key titles and aliases differ; do not join by key. Exact normalized alias equality gives 43 candidate SSM2↔SSM4 pairs across 41 unique aliases; see activeobd-ssm2-ssm4-alias-crosswalk-2026-12-21.tsv. Alias is the leading association hypothesis, but the constructor lookup is not yet instruction-proven. See obd-service-isolate-4f-gdt-map-key-resolution-2026-12-21.md for the exact object flow. The provider collection writer remains unresolved.


### 3.5 Range/formula filter

Helper `0x5B5640` compares descriptor range values at `+0x23/+0x27`, reads a formula/object-pool value at `+0x33`, and uses a receiver-dependent GDT dispatch at byte displacement `0x1B000+0xA68`. This is consistent with a range/formula predicate pipeline, but the dynamic target identity and the semantic meaning of its input values are not established. No proof currently ties this helper's descriptor to the global 45-row catalog or maps its predicate to ECU PID support.

### 3.6 FETCH modes are not PID numbers

FETCH enum `pz` contains `FETCH_MODE_INVALID`=0 and `FETCH_MODE1..8`=1..8. `0x5C99AC` selects one of these enum instances and stores it at input `+0x0F`. `0x5CB53C` consumes all eight enum values and dispatches through receiver-dependent GDT slots. The GDT byte displacements are internal dispatch offsets, not OBD request bytes. The concrete runtime receiver CID is unresolved; a proposed C5A mapping is conditional only. The observed `0x5A1630` path creates a 500 ms receive/wait request wrapper and reaches shared response plumbing, not a proven Mode 01 request serializer.

No inspected path maps FETCH_MODE1..8 to Mode 01 PIDs, service bytes or the 45 catalog IDs.

## 4. What is and is not established

| Question | Current answer | Confidence |
|---|---|---|
| How many metadata rows? | 45 | Confirmed |
| Do rows include labels/ranges/formulas/units? | Yes | Confirmed |
| Do the 21 standard-looking IDs match SSM4 mirror metadata? | 12 exact numeric matches; 9 absent | Confirmed numeric cross-reference, not wire mapping |
| Are those wire PID bytes proven? | No | Unresolved |
| Are extended IDs `0x3E9`–`0x41F` proven service/DID values? | No | Unresolved |
| Does the app have Active/Disabled info-item states? | Strings/types are present | Confirmed anchor; state transition unresolved |
| Does ECU capability data influence setup? | `AA` writes C59 `+0x43/+0x47/+0x4B/+0x4F` (`CapsVer`/`ECUID`/`ECUSYSID`/`TCUID`); JSON supplies PID flag arrays at other offsets | Confirmed object/field path; per-row field mapping unresolved |
| Is resolver `B70+0x4F` a list of supported PIDs? | It enumerates integer keys from JSON-derived `JA._vJb` Map; append gate indexes CID 2903/lC provider lists by descriptor ordinal | PID/catalog identity not proven |
| Is FETCH_MODE1..8 the PID map? | No such mapping recovered | Unresolved |
| Are decoder functions known per catalog row? | No | Unresolved |

## 5. Availability evidence index

| Mechanism / anchor | Address or PP slot | What is proven | What is not proven |
|---|---|---|---|
| `ObdInfoItemBloc` | PP `+0x120C`; LDR in `0x373C40` (`Ws` / CID 3236 / `init:_vJb`) | Info-item Bloc name is referenced by that initializer | Whether `Ws` is the Bloc class, event/state transition logic and source data |
| Initial / Active / Disabled info-item states | Initial PP string xrefs `0x4ADD70` and `0x4ADF3C`; Active/Disabled PP `+0x98D8` / `+0x98DC` | Two Initial labels have concrete loads; Active/Disabled labels exist | No selected xref entry or branch predicate mapping Active/Disabled state to an ECU capability |
| Info-item state serializer cluster | PP `+0x98CC`..`+0x98DC`; closures `0x378910` / `0x378748` | Adjacent `cv`/`Yu` and `bv`/`av` classes expose Map serializers | Direct mapping of either class to Active vs Disabled; closure bodies are UnknownDartCode |
| Raw PID update | PP `+0x39F8` | A named RawPID update block exists | Which IDs it updates and where its input list comes from |
| Generic OBD command / Mode 01 | PP `+0x3CCC`, `+0x3E54`, `+0x3E58`, `+0x3FA4` | `ObdGenericCommandWrapper`, `OBD Read Mode`, `PID`, and `Mode 01` strings exist | Caller/request serializer and mapping to catalog rows |
| ECU capability command | PP `+0x4324`; constructor `0x3F9A08`; parser `0x4FDF5C` | Internal token `AA`, 10 s timeout, U+00EA/length checks, 18-character normalized response | Wire encoding, 18-character bit semantics and row mapping |
| Capability reader | PP `+0x43A0`; type-name initializer `0x3FA3E8` | Reader type-name anchor exists | Returned field semantics and per-sensor mapping |
| Capability JSON | PP `+0x439C`; loader `0x5CF7D4`; model CID `0xC59` | Local file read/parse and model population | File writer/provisioner and field-to-catalog mapping |
| ECU/CVT header selectors | `0x5A1E80`, `0x5A2400`, guard `0x5A196C` | C5A `+0x23` bit 3 selects `0x7A2/0x7E0` or `0x7A3/0x7E1`; separate `+0x27` guard gates cache-miss path | Physical ECU identity and per-sensor support mapping |
| Resolver list | owner init `0x3F1824`; iterator `0x3358EC`/`0x50827C`/`0x505D18`; append closure `0x4021B8` | B70 `+0x4F` receives integer keys from `JA._vJb` Map; keys originate as decimal-parsed JSON String keys; CID 2903/lC provider lists are indexed by descriptor ordinal | Actual key set, key-to-catalog/wire mapping, provider list writers/element encoding |
| CVT oil-temperature UI gate | `0x43FAC4`; catalog key `0x3EB` | Feature-specific lookup and explicit unsupported-connection message | Generic rule for every catalog row |
| FETCH dispatcher | `0x5C99AC`, `0x5CB53C`, `0x5C9A98` | Eight internal FETCH modes and receiver-dependent handler dispatch | FETCH-to-Service/PID mapping |

## 6. Next exact targets

1. Recover the `ObdInfoItemBloc` state transition/handler around `0x373C40` and PP strings `0x98D8/0x98DC`; determine what data is supplied to the Active/Disabled state objects.
2. Resolve the JSON model CID `0xC59` fields populated by `0x3FAD18` and find whether any field/list is keyed by the 45 catalog IDs.
3. Recover pA._TAd static late-field initializer/provisioner and concrete JSON payload/key set; compare the parsed keys against catalog IDs without assuming equivalence.
4. Resolve CID 2903/lC +0x27/+0x37 list writers and the unresolved GDT +0xF14 callback receiver; establish element encoding and truth-test semantics.
5. Resolve receiver CIDs and all eight GDT targets in `0x5CB53C`; inspect the concrete FETCH handler and its request object fields.
6. Find a single proven object-flow edge from a catalog row / PID descriptor through a request builder and response decoder to the Bluetooth or Wi-Fi `{id, bytes}` transport writer.

## Sources and reproducibility

- `docs/catalog-45.md` — all 45 metadata rows and catalog field layout.
- `evidence/cvt-catalog-construction-disasm.txt` — global catalog constructor `0x36E510`, row builder `0x36E544`, row field offsets and exact CVT row `0x3EB` initialization.
- `evidence/arm32-objectpool-string-xrefs.tsv` — selected PP string xrefs, including `ObdInfoItemBloc`, CVT Oil and `ObdReadCapabilitiesCommand`.
- Existing Blutter output: `experiments/blutter-arm32/out/activeobd-3.8.6-blutter-arm32-2026-12-21.tar.gz`; WSL `/home/o2z/blutter-output-activeobd-3.8.6/pp.txt`, `objs.txt`, `asm/*.dart`.
- `evidence/mode01-pid-cvt-audit-2026-12-21.md` — FETCH and wire-mapping limits.
- `evidence/sensor-list-owner-audit.md`, `evidence/sensor-list-population-disasm.txt`, `evidence/catalog-resolver-disasm.txt` — resolver list ownership, population and predicate path.
- `evidence/capability-json-provisioning-audit.md` — private JSON read/parse path and unknown provisioning source.
- `evidence/c67-capability-command-response-trace.txt` — C67 `ObdReadCapabilitiesCommand`, internal `AA` token, 18-character response normalization, C5A context provenance and response GDT path.
- `evidence/aot_obd_type_arm32_xrefs.tsv` — type-name xrefs for capability command/reader anchors.
- `evidence/capability-ui-decomp.txt`, `evidence/cvt-temp-ui-decomp.txt` — capability UI and CVT row availability message.

No APK, device, or ECU was modified or queried during this static audit.

