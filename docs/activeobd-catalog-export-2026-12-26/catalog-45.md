# ActiveOBD 45-record generic OBD/CVT catalog

**CONFIRMED-STATIC:** global catalog list constructor ELF `0x36E510`; row builder ELF `0x36E544`, AOT PC `0x173884`; 45 catalog records. Row ID at `+0x03`, min/max doubles at `+0x23/+0x2B`, formula value at `+0x33`, label `+0x3F`, description `+0x43`, unit enum `+0x47`, optional symbol `+0x53`. CVT row `0x3EB` is initialized at `0x36FF18` and appended at `0x370000`.

This global 45-row catalog is not proven to alias the resolver's isolate-static input list `[isolate+0xF50]+0x4F`, nor the range/cache child at `_Xx+0x33`. The same `+0x03/+0x23/+0x2B/+0x33` offsets on those objects are structural similarity only; no pointer identity or constructor bridge has been recovered.

This is recovered metadata, not a complete request map. It does not reveal which raw OBD service/PID bytes ActiveOBD sends for every ID. Preserve formula strings literally until source width and signedness are confirmed.

| ID | Label | Description | Min | Max | Formula | Unit | Symbol |
|---:|---|---|---:|---:|---|---|---|
| `00C` | Rev | Engine Rev | 0 | 9000 | `/4` | OTHER | rpm |
| `00D` | Speed | Vehicle speed | 0 | 200 | `*1` | SPEED | — |
| `011` | Throttle | Throttle Position | 0 | 100 | `/255*100` | OTHER | % |
| `004` | Engine Load | Engine Load (Calculated) | 0 | 100 | `/255*100` | OTHER | % |
| `006` | Trim short 1 | Short term fuel trim—Bank 1 | -100 | 99.2 | `/1.28-100` | OTHER | % |
| `007` | Trim long 1 | Long term fuel trim—Bank 1 | -100 | 99.2 | `/1.28-100` | OTHER | % |
| `00A` | Fuel Pressure | Fuel Pressure referenced to atmosphere | 0 | 765 | `*3` | PRESSURE | — |
| `00B` | Intake Pressure | Intake manifold absolute pressure | 0 | 255 | `*1` | PRESSURE | — |
| `00E` | Timing Adv | Timing advance | -64 | 63.5 | `/2-64` | OTHER | ° |
| `02D` | EGR Error | EGR system feedback | -100 | 99.2 | `/1.28-100` | OTHER | % |
| `02E` | EVAP | Commanded evaporative purge control percent | 0 | 100 | `/255*100` | OTHER | % |
| `02F` | Fuel Level | Fuel Tank Level Input | 0 | 100 | `/255*100` | OTHER | % |
| `032` | EVAP Pressure | Evaporative system vapor pressure | -8.192 | 8.192 | `/4000` | PRESSURE | — |
| `033` | Atmospheric | Absolute Barometric Pressure | 0 | 255 | `*1` | PRESSURE | — |
| `03C` | Catalyst | Catalyst Temperature: Bank 1, Sensor 1 | -40 | 2000 | `/10-40` | TEMPERATURE | — |
| `03D` | Catalyst 2-1 | Catalyst Temperature: Bank 2, Sensor 1 | -40 | 2000 | `/10-40` | TEMPERATURE | — |
| `03E` | Catalyst 1-2 | Catalyst Temperature: Bank 1, Sensor 2 | -40 | 2000 | `/10-40` | TEMPERATURE | — |
| `03F` | Catalyst 2-2 | Catalyst Temperature: Bank 2, Sensor 2 | -40 | 2000 | `/10-40` | TEMPERATURE | — |
| `044` | Fuel/Air | Fuel–Air commanded equivalence ratio | 0 | 2.0 | `/32767` | OTHER | λ |
| `046` | Inlet Air | Ambient air temperature | -40 | 215 | `-40` | TEMPERATURE | — |
| `05B` | Charge | Hybrid battery pack remaining life | 0 | 100 | `/255*100` | OTHER | % |
| `3E9` | Engine Oil | Engine Oil | -40 | 215 | `-40` | TEMPERATURE | — |
| `3EA` | Coolant | Coolant | -40 | 215 | `-40` | TEMPERATURE | — |
| `3EB` | CVT | CVT Oil | -40 | 215 | `-50` | TEMPERATURE | — |
| `3EC` | CVT Ratio | CVT Ratio | 0 | 8.0 | `/256` | OTHER | — |
| `3ED` | AWD | AWD Clutch Duty | 0 | 100 | `/2` | OTHER | % |
| `3EE` | AWD | AWD Actual Current | 0 | 2000 | `*1` | OTHER | mA |
| `3EF` | Battery | Battery Voltage | 0 | 20.0 | `*2/25` | OTHER | V |
| `408` | IAM | IAM | 0 | 1.0 | `/16` | OTHER | — |
| `409` | Lock Up | Lock Up Duty | 0 | 100 | `/2` | OTHER | % |
| `40A` | Alternator | Alternator Duty | 0 | 100 | `*1` | OTHER | % |
| `40B` | Accelerator | Accelerator Pedal | 0 | 100 | `/255*100` | OTHER | % |
| `40C` | EGR | EGR Duty | 0 | 100 | `*1` | OTHER | % |
| `40D` | MAF | Mass Air Flow | 0 | 655.35 | `/100` | OTHER | g/s |
| `40E` | Intake | Intake Manifold Air Temperature | -40 | 215 | `-40` | TEMPERATURE | — |
| `40F` | Cruise | Memorized Cruise Speed | 0 | 100 | `*1` | SPEED | — |
| `410` | CVTF Deterioration | CVT Fluid Deterioration Degree | 0 | 200 | `*40/13107` | OTHER | — |
| `418` | TPMS FrontL | TPMS FrontL | 0 | 350 | `*1.379` | PRESSURE | — |
| `419` | TPMS FrontR | TPMS FrontR | 0 | 350 | `*1.379` | PRESSURE | — |
| `41A` | TPMS RearR | TPMS RearR | 0 | 350 | `*1.379` | PRESSURE | — |
| `41B` | TPMS RearL | TPMS RearL | 0 | 350 | `*1.379` | PRESSURE | — |
| `41C` | VDC FrontR | VDC FrontR | 0 | 200 | `*0.05625` | SPEED | — |
| `41D` | VDC FrontL | VDC FrontL | 0 | 200 | `*0.05625` | SPEED | — |
| `41E` | VDC RearR | VDC RearR | 0 | 200 | `*0.05625` | SPEED | — |
| `41F` | VDC RearL | VDC RearL | 0 | 200 | `*0.05625` | SPEED | — |

`—` means the initializer did not store field `+0x53`; it is not zero/default/inherited.

## Unit enum mapping

- Snapshot ref `48405`, enum index 0: `UNIT_SYSTEM_VALUE_TYPE_TEMPERATURE`.
- Ref `48406`, index 3: `...PRESSURE`.
- Ref `48407`, index 2: `...SPEED`.
- Ref `48408`, index 5: `...OTHER`.

## Corrected allocator callsites (rows 31–45)

Addresses are ELF VA / AOT PC. These are actual `BL 0x3AD970` callsites; earlier mixed pre-call/post-call addresses are superseded.

| ID | Allocator BL VA | AOT PC |
|---:|---:|---:|
| `40A` | `0x37059C` | `0x1758DC` |
| `40B` | `0x370690` | `0x1759D0` |
| `40C` | `0x370784` | `0x175AC4` |
| `40D` | `0x370878` | `0x175BB8` |
| `40E` | `0x370970` | `0x175CB0` |
| `40F` | `0x370A64` | `0x175DA4` |
| `410` | `0x370B58` | `0x175E98` |
| `418` | `0x370C44` | `0x175F84` |
| `419` | `0x370D30` | `0x176070` |
| `41A` | `0x370E1C` | `0x17615C` |
| `41B` | `0x370F08` | `0x176248` |
| `41C` | `0x370FF4` | `0x176334` |
| `41D` | `0x3710E0` | `0x176420` |
| `41E` | `0x3711CC` | `0x17650C` |
| `41F` | `0x3712B8` | `0x1765F8` |

Range-check helper reads 64-bit bounds: min load ELF `0x5B5B08` / PC `0x3BA448`; max load `0x5B5884` / PC `0x3BA1C4`; compare block `0x5B5834..0x5B584C` / PC `0x3BA174..0x3BA18C`. Corrected maxima: ID `044` = 2.0; `3EC` = 8.0; `3EE` = 2000; `3EF` = 20.0; `408` = 1.0; `409` = 100. Do not carry D2 state across allocations. Full PP offset/slot/value details are preserved in `archive/05_activeobd_subidash_audit_handoff_2026-12-20.md`.
