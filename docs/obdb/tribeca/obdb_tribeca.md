# OBDb: tribeca signal set

Source: OBDb (Open Basic Diagnostics database), https://github.com/OBDb, the OBDb/Subaru-Legacy repository. Data by OBDb volunteers, licensed CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). Derived here: converted to tables, nothing added. Share alike with attribution.

Repository: https://github.com/OBDb/Subaru-Tribeca, commit 2c61c57ee9ac50f23da7543213828a34af3a1dfc. Value = (raw * mul / div) + add; raw is `bits` bits at bit `bix` of the answer to `mode pid` sent to `tx`, answered from `rx`.

## 750 -> 758 (15 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 15 | TRIBECA_TP_2_FL | Front left tire pressure, variant 2 | Tires | bars | 0 | 8 |  | 58 | -0.5 |  |
| 21 15 | TRIBECA_TP_2_FR | Front right tire pressure, variant 2 | Tires | bars | 8 | 8 |  | 58 | -0.5 |  |
| 21 15 | TRIBECA_TP_2_RL | Rear left tire pressure, variant 2 | Tires | bars | 16 | 8 |  | 58 | -0.5 |  |
| 21 15 | TRIBECA_TP_2_RR | Rear right tire pressure, variant 2 | Tires | bars | 24 | 8 |  | 58 | -0.5 |  |
| 21 15 | TRIBECA_TP_2_SPARE | Spare tire pressure, variant 2 | Tires | bars | 32 | 8 |  | 58 | -0.5 |  |
| 21 30 | TRIBECA_TP_FL_750 | Front left tire pressure | Tires | bars | 0 | 8 |  | 58 | -0.5 |  |
| 21 30 | TRIBECA_TP_FR_750 | Front right tire pressure | Tires | bars | 8 | 8 |  | 58 | -0.5 |  |
| 21 30 | TRIBECA_TP_RL_750 | Rear left tire pressure | Tires | bars | 16 | 8 |  | 58 | -0.5 |  |
| 21 30 | TRIBECA_TP_RR_750 | Rear right tire pressure | Tires | bars | 24 | 8 |  | 58 | -0.5 |  |
| 21 30 | TRIBECA_TP_SPARE | Spare tire pressure | Tires | bars | 32 | 8 |  | 58 | -0.5 |  |
| 21 16 | TRIBECA_TT_RL | Rear left tire temperature | Tires | celsius | 0 | 8 |  |  | -40 |  |
| 21 16 | TRIBECA_TT_FR | Front right tire temperature | Tires | celsius | 8 | 8 |  |  | -40 |  |
| 21 16 | TRIBECA_TT_FL | Front left tire temperature | Tires | celsius | 16 | 8 |  |  | -40 |  |
| 21 16 | TRIBECA_TT_RR | Rear right tire temperature | Tires | celsius | 24 | 8 |  |  | -40 |  |
| 21 16 | TRIBECA_TT_SPARE | Spare tire temperature | Tires | celsius | 32 | 8 |  |  | -40 |  |
## 7C0 -> 7C8 (1 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 29 | TRIBECA_FLI_VOL | Fuel level, volume | Fuel | liters | 0 | 8 |  | 2 |  |  |
## 7E0 -> 7E8 (50 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 01 | TRIBECA_EOT | Engine oil temperature | Engine | celsius | 224 | 8 |  |  | -40 |  |
| 21 21 | TRIBECA_CC_SPD | Cruise control speed | Cruise control | kilometersPerHour | 8 | 8 |  |  |  |  |
| 21 51 | TRIBECA_PREV_TRIP_DST | Previous trip distance | Trips | kilometers | 40 | 16 |  | 100 |  |  |
| 21 51 | TRIBECA_VVTOT | Variable valve timing oil temperature | Engine | celsius | 56 | 8 |  |  | -40 |  |
| 21 51 | TRIBECA_EOT_7E0 | Engine oil temperature | Engine | celsius | 72 | 8 |  |  | -40 |  |
| 22 0005 | TRIBECA_ECT_7E0 | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 002F | TRIBECA_FLI | Fuel level | Fuel | percent | 0 | 8 | 100 | 255 |  |  |
| 22 101E | TRIBECA_TRIP_CNT | Trip counter | Engine | scalar | 0 | 16 |  |  |  |  |
| 22 10A3 | TRIBECA_FUEL_INJ_1_WIDTH | Fuel injection 1 pulse width | Fuel | milliseconds | 0 | 8 | 32 | 125 |  |  |
| 22 10AC | TRIBECA_PRIMARY_BOOST_CTRL_7E0 | Primary boost control | Engine | percent | 0 | 8 | 20 | 51 |  |  |
| 22 10AF | TRIBECA_TUMBLE_GEN_VLV_POS | Tumble generator valve position sensor right | Engine | volts | 0 | 8 |  | 50 |  |  |
| 22 10B0 | TRIBECA_TUMBLE_GEN_VLV_POS_SENS | Tumble generator valve position sensor left | Engine | volts | 0 | 8 |  | 50 |  |  |
| 22 10E5 | TRIBECA_ODO | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  |  |
| 22 10E7 | TRIBECA_EOT_V2 | Engine oil temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 10EC | TRIBECA_EXH_VVT_RETARD_ANG | Exhaust VVT retard angle right | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 10ED | TRIBECA_EXH_VVT_RETARD_ANG_LEFT | Exhaust VVT retard angle left | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1149 | TRIBECA_CUM_ASH_RAT_7E0 | Cumulative ash ratio | Engine | percent | 0 | 8 |  |  |  |  |
| 22 1155 | TRIBECA_ESTIMATED_DIST_OIL_CHANGE | Estimated distance to oil change | Trips | kilometers | 0 | 8 | 100 |  |  |  |
| 22 11BE | TRIBECA_INT_VVT_CLEANING | Intake VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  |  |
| 22 11BF | TRIBECA_EXH_VVT_CLEANING | Exhaust VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  |  |
| 22 122F | TRIBECA_CLUTCH_PRESSED | Clutch pedal position | Control | percent | 0 | 8 |  | 2.55 |  |  |
| 22 1233 | TRIBECA_BRAKE_PRESSED | Brake pedal position | Control | percent | 0 | 8 |  | 2.55 |  |  |
| 22 1275 | TRIBECA_THROTTLE_MOTOR_V | Throttle motor voltage | Battery | volts | 0 | 8 | 2 | 25 |  |  |
| 22 1276 | TRIBECA_SUB_THROTTLE_SENS | Sub throttle sensor | Engine | volts | 0 | 8 |  | 50 |  |  |
| 22 1277 | TRIBECA_MAIN_THROTTLE_SENS | Main throttle sensor | Engine | volts | 0 | 8 |  | 50 |  |  |
| 22 1278 | TRIBECA_SUB_ACCEL_SENS | Sub accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  |  |
| 22 1279 | TRIBECA_MAIN_ACCEL_SENS | Main accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  |  |
| 22 1289 | TRIBECA_IDLE_MAF | Idle mass air flow | Engine | gramsPerSecond | 0 | 16 |  | 100 |  |  |
| 22 128A | TRIBECA_IDLE_MAF_FEEDBACK | Idle mass air flow feedback correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 |  |
| 22 128B | TRIBECA_IDLE_SPD_CTRL | Idle speed control learning value | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 |  |
| 22 128C | TRIBECA_IDLE_AC_LOAD_CORR | Idle A/C load correction | Engine | gramsPerSecond | 0 | 8 |  | 100 |  |  |
| 22 128D | TRIBECA_ELEC_LOAD_FEEDBACK | Electric load feedback value | Engine | gramsPerSecond | 0 | 8 |  | 100 |  |  |
| 22 128E | TRIBECA_IDLE_DIRTY_THROTTLE | Idle dirty throttle correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 |  |
| 22 128F | TRIBECA_INT_VVT_ADVANCE_TGT | Intake VVT advance, target angle right | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1290 | TRIBECA_INT_VVT_ADVANCE_TGT_ANG | Intake VVT advance, target angle left | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1291 | TRIBECA_EXH_VVT_RETARD_TGT | Exhaust VVT retard, target angle right | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1292 | TRIBECA_EXH_VVT_RETARD_TGT_ANG | Exhaust VVT retard, target angle left | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1295 | TRIBECA_PURGE_DENSITY_LEARN | Purge density learn value | Engine | percent | 0 | 8 | 332 | 425 | -100 |  |
| 22 1298 | TRIBECA_TRANS_TURBINE_SPD | Transmission turbine speed | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 1299 | TRIBECA_TRANS_LOCK_UP | Transmission lock-up | Engine | percent | 0 | 8 |  |  |  |  |
| 22 12CE | TRIBECA_AMBIENT_T_SENS_SIG | Ambient temperature for sensor signal | Engine | celsius | 0 | 8 |  | 2 | -40 |  |
| 22 12D1 | TRIBECA_AMBIENT_T_CTRL | Ambient temperature for control | Engine | celsius | 0 | 8 |  | 2 | -40 |  |
| 22 1352 | TRIBECA_SPLIT_RAT_FUEL_INJ_1 | Split ratio of fuel injection 1 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1353 | TRIBECA_SPLIT_RAT_FUEL_INJ_2 | Split ratio of fuel injection 2 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1354 | TRIBECA_SPLIT_RAT_FUEL_INJ_3 | Split ratio of fuel injection 3 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1355 | TRIBECA_SPLIT_RAT_FUEL_INJ_4 | Split ratio of fuel injection 4 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1357 | TRIBECA_DIRECT_FUEL_INJ_TIME_1 | Direct fuel injection time 1 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 1358 | TRIBECA_DIRECT_FUEL_INJ_TIME_2 | Direct fuel injection time 2 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 1359 | TRIBECA_DIRECT_FUEL_INJ_TIME_3 | Direct fuel injection time 3 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 135A | TRIBECA_DIRECT_FUEL_INJ_TIME_4 | Direct fuel injection time 4 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
## 7E1 -> 7E9 (4 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1045 | TRIBECA_CVT_LOCKUP_DUTY | Torque converter lock-up duty | Transmission | percent | 0 | 8 |  | 2 |  |  |
| 22 1065 | TRIBECA_AWD_TRANSFER_DUTY | All-wheel-drive transfer clutch duty | Transmission | percent | 0 | 8 |  | 2 |  |  |
| 22 1067 | TRIBECA_CVT_TURBINE_RPM | Turbine speed | Transmission | rpm | 0 | 8 | 32 |  |  |  |
| 22 11CB | TRIBECA_TURBINE_REVOLUTION | Turbine revolution speed | Movement | rpm | 0 | 16 | 32 |  |  |  |

## ECUs of the source
