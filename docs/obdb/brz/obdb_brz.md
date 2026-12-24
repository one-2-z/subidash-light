# OBDb: brz signal set

Source: OBDb (Open Basic Diagnostics database), https://github.com/OBDb, the OBDb/Subaru-Legacy repository. Data by OBDb volunteers, licensed CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). Derived here: converted to tables, nothing added. Share alike with attribution.

Repository: https://github.com/OBDb/Subaru-BRZ, commit 50408a06b6a73ebabb3bceab403e4d5943a6640d. Value = (raw * mul / div) + add; raw is `bits` bits at bit `bix` of the answer to `mode pid` sent to `tx`, answered from `rx`.

## 746 -> 748 (1 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1032 | BRZ_STEER_ANGLE_746 | Steering wheel angle, v2 | Control | degrees | 0 | 8 | 5 |  |  |  |
## 750 -> 758 (15 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 15 | BRZ_TP_2_FL | Front left tire pressure, variant 2 | Tires | bars | 0 | 8 |  | 58 | -0.5 |  |
| 21 15 | BRZ_TP_2_FR | Front right tire pressure, variant 2 | Tires | bars | 8 | 8 |  | 58 | -0.5 |  |
| 21 15 | BRZ_TP_2_RL | Rear left tire pressure, variant 2 | Tires | bars | 16 | 8 |  | 58 | -0.5 |  |
| 21 15 | BRZ_TP_2_RR | Rear right tire pressure, variant 2 | Tires | bars | 24 | 8 |  | 58 | -0.5 |  |
| 21 15 | BRZ_TP_2_SPARE | Spare tire pressure, variant 2 | Tires | bars | 32 | 8 |  | 58 | -0.5 |  |
| 21 30 | BRZ_TP_FL_750 | Front left tire pressure | Tires | bars | 0 | 8 |  | 58 | -0.5 |  |
| 21 30 | BRZ_TP_FR_750 | Front right tire pressure | Tires | bars | 8 | 8 |  | 58 | -0.5 |  |
| 21 30 | BRZ_TP_RL_750 | Rear left tire pressure | Tires | bars | 16 | 8 |  | 58 | -0.5 |  |
| 21 30 | BRZ_TP_RR_750 | Rear right tire pressure | Tires | bars | 24 | 8 |  | 58 | -0.5 |  |
| 21 30 | BRZ_TP_SPARE | Spare tire pressure | Tires | bars | 32 | 8 |  | 58 | -0.5 |  |
| 21 16 | BRZ_TT_RL | Rear left tire temperature | Tires | celsius | 0 | 8 |  |  | -40 | from 2025;to 2014;only 2016,2017,2018,2020,2021,2022,2023 |
| 21 16 | BRZ_TT_FR | Front right tire temperature | Tires | celsius | 8 | 8 |  |  | -40 | from 2025;to 2014;only 2016,2017,2018,2020,2021,2022,2023 |
| 21 16 | BRZ_TT_FL | Front left tire temperature | Tires | celsius | 16 | 8 |  |  | -40 | from 2025;to 2014;only 2016,2017,2018,2020,2021,2022,2023 |
| 21 16 | BRZ_TT_RR | Rear right tire temperature | Tires | celsius | 24 | 8 |  |  | -40 | from 2025;to 2014;only 2016,2017,2018,2020,2021,2022,2023 |
| 21 16 | BRZ_TT_SPARE | Spare tire temperature | Tires | celsius | 32 | 8 |  |  | -40 | from 2025;to 2014;only 2016,2017,2018,2020,2021,2022,2023 |
## 753 -> 75B (8 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1022 | BRZ_TP_RL | Rear left tire pressure | Tires | psi | 0 | 8 |  | 5 |  | from 2024;to 2021 |
| 22 1022 | BRZ_TP_RR | Rear right tire pressure | Tires | psi | 8 | 8 |  | 5 |  | from 2024;to 2021 |
| 22 1022 | BRZ_TP_FR | Front right tire pressure | Tires | psi | 16 | 8 |  | 5 |  | from 2024;to 2021 |
| 22 1022 | BRZ_TP_FL | Front left tire pressure | Tires | psi | 24 | 8 |  | 5 |  | from 2024;to 2021 |
| 22 1028 | BRZ_TID1 | Tire 1 id | Tires | scalar | 0 | 24 |  |  |  |  |
| 22 1028 | BRZ_TID2 | Tire 2 id | Tires | scalar | 24 | 24 |  |  |  |  |
| 22 1028 | BRZ_TID3 | Tire 3 id | Tires | scalar | 48 | 24 |  |  |  |  |
| 22 1028 | BRZ_TID4 | Tire 4 id | Tires | scalar | 72 | 24 |  |  |  |  |
## 7A2 -> 7A8 (2 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1135 | BRZ_12V_C | 12V battery current | Battery | milliamps | 0 | 8 |  |  | -128 |  |
| 22 1136 | BRZ_12V_T | 12V battery temperature | Battery | celsius | 0 | 8 |  |  | -40 |  |
## 7A2 -> 7AA (57 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 0005 | BRZ_ECT | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 0023 | BRZ_FRP | Fuel rail pressure | Fuel | kilopascal | 0 | 16 | 10 |  |  |  |
| 22 10A1 | BRZ_MAF_VOLTAGE | Mass airflow sensor voltage | Battery | volts | 0 | 8 |  | 50 |  |  |
| 22 10A4 | BRZ_FUEL_INJECTOR_2_PULSE_WIDTH | Fuel injector #2 pulse width | Fuel | milliseconds | 0 | 8 |  | 3.90625 |  |  |
| 22 10A5 | BRZ_ODO_7A2_10A5 | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2023;to 2021 |
| 22 10A6 | BRZ_ACC_POS | Accelerator pedal position | Control | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2021;only 2025 |
| 22 10AB | BRZ_RADIATOR_FAN | Radiator fan control | ECU | percent | 0 | 8 |  |  |  | from 2027;to 2022;only 2025 |
| 22 10AE | BRZ_CPC_VALVE_DUTY_CYCLE | Canister purge control valve duty cycle | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2021;only 2025 |
| 22 10B1 | BRZ_EGR_STEPS | Exhaust gas recirculation steps | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 10B2 | BRZ_ALTERNATOR_DUTY | Alternator duty | ECU | percent | 0 | 8 |  |  |  | from 2027;to 2021;only 2025 |
| 22 10B3 | BRZ_FUEL_PUMP_DUTY | Fuel pump duty | Fuel | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10B4 | BRZ_INTAKE_VVT_ADVANCE_RIGHT | Intake VVT advance angle right | ECU | degrees | 0 | 8 |  |  | -50 | from 2027;to 2021;only 2025 |
| 22 10B5 | BRZ_INTAKE_VVT_ADVANCE_LEFT | Intake VVT advance angle left | ECU | degrees | 0 | 8 |  |  | -50 | from 2027;to 2021;only 2025 |
| 22 10B6 | BRZ_OCV_DUTY_RIGHT | Oil control valve duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2021;only 2025 |
| 22 10B7 | BRZ_OCV_DUTY_LEFT | Oil control valve duty left | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2021;only 2025 |
| 22 10BE | BRZ_A_F_SENSOR_1 | A/F sensor #1 | ECU | scalar | 0 | 8 | 1.99 | 255 |  | from 2027;to 2022;only 2025 |
| 22 10DE | BRZ_THROTTLE_MOTOR_DUTY | Throttle motor duty | ECU | percent | 0 | 8 | 0.784 |  | -100 | from 2027;to 2021;only 2025 |
| 22 10E3 | BRZ_CRUISE_VSS_T | Cruise speed, set | Cruise control | kilometersPerHour | 0 | 8 |  |  |  | from 2027;to 2021;only 2025 |
| 22 10E5 | BRZ_ODO_7A2_10E5 | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2027;to 2021;only 2025 |
| 22 10E6 | BRZ_FUEL_TANK_AIR_PRESSURE | Fuel tank air pressure | Fuel | unknown | 0 | 16 |  | 100 |  |  |
| 22 10E8 | BRZ_OSV_DUTY_RIGHT | Oil supply value, duty right | ECU | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10E9 | BRZ_OSV_DUTY_LEFT | Oil supply value, duty left | ECU | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10EE | BRZ_EXHAUST_OCV_DUTY_RIGHT | Exhaust OCV duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2021;only 2025 |
| 22 10EF | BRZ_EXHAUST_OCV_DUTY_LEFT | Exhaust OCV duty left | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2021;only 2025 |
| 22 110B | BRZ_ROUGHNESS_MONITOR_1 | Roughness monitor #1 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2022;only 2025 |
| 22 110C | BRZ_ROUGHNESS_MONITOR_2 | Roughness monitor #2 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2022;only 2025 |
| 22 110D | BRZ_ROUGHNESS_MONITOR_3 | Roughness monitor #3 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2021;only 2025 |
| 22 110E | BRZ_ROUGHNESS_MONITOR_4 | Roughness monitor #4 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2021;only 2025 |
| 22 1118 | BRZ_TARGET_INTAKE_MANIFOLD_PRESSURE | Target intake manifold pressure | ECU | kilopascal | 0 | 8 |  |  |  |  |
| 22 111B | BRZ_EGR_TARGET_VALVE_OPENING_ANGLE | Exhaust gas recirculation target valve opening angle | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 111C | BRZ_EGR_VALVE_OPENING_ANGLE | Exhaust gas recirculation valve opening angle | ECU | degrees | 0 | 8 |  |  | -50 |  |
| 22 111F | BRZ_INLET_AIR_T_AFTER_AIR_FILTER | Inlet air temperature, after air filter | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 1121 | BRZ_TARGET_ENGINE_SPEED | Target engine speed | Movement | rpm | 0 | 16 |  | 4 |  | from 2027;to 2021;only 2025 |
| 22 112C | BRZ_INTERIOR_HEATER | Interior heater | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 114B | BRZ_ESTIMATED_CATALYST_T | Estimated catalyst temperature | Engine | celsius | 0 | 8 | 5 |  | -40 |  |
| 22 1155 | BRZ_ESTIMATED_DIST_OIL | Estimated distance to oil change | Trips | kilometers | 0 | 8 | 100 |  |  |  |
| 22 11D0 | BRZ_KNOCKING_SIGNAL | Knocking signal | Control | degrees | 0 | 8 |  |  |  | from 2027;to 2022;only 2025 |
| 22 122F | BRZ_CLUTCH_SWITCH | Clutch switch | Control | scalar | 0 | 8 |  |  |  | from 2027;to 2022;only 2025 |
| 22 1230 | BRZ_STOP_LIGHT_SWITCH | Stop light switch | Lights | scalar | 0 | 8 |  |  |  |  |
| 22 1231 | BRZ_CC_SET_COAST_SWITCH | Cruise control set/coast switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2027;to 2021;only 2025 |
| 22 1232 | BRZ_CC_RESUME_ACCELERATE_SWITCH | Cruise control resume/accelerate switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2027;to 2022;only 2025 |
| 22 1233 | BRZ_BRAKE_SWITCH | Brake switch | Control | scalar | 0 | 8 |  |  |  | from 2027;to 2022;only 2025 |
| 22 1234 | BRZ_CC_MAIN_TOGGLE_SWITCH | Cruise control main toggle switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2027;to 2021;only 2025 |
| 22 124A | BRZ_CC_CANCEL_SWITCH | Cruise control cancel switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2027;to 2021;only 2025 |
| 22 124C | BRZ_OIL_LEVEL_SWITCH | Oil level switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 1251 | BRZ_SUB_FUEL_PUMP_RELAY_SWITCH | Sub fuel pump relay switch | Fuel | scalar | 0 | 8 |  |  |  |  |
| 22 129C | BRZ_ENGINE_STARTING_TIME | Engine starting time | ECU | milliseconds | 0 | 16 | 10 |  |  |  |
| 22 12ED | BRZ_MAF_AVG | Mass air flow, average | Engine | gramsPerSecond | 0 | 16 |  | 100 |  | from 2027;to 2021;only 2025 |
| 22 1314 | BRZ_MONITOR_1 | Cylinder monitor #1 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2022;only 2025 |
| 22 1315 | BRZ_MONITOR_2 | Cylinder monitor #2 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2021;only 2025 |
| 22 1316 | BRZ_MONITOR_3 | Cylinder monitor #3 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2022;only 2025 |
| 22 1317 | BRZ_MONITOR_4 | Cylinder monitor #4 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2021;only 2025 |
| 22 1321 | BRZ_BAT_TERMINAL_VOLTAGE | Battery terminal voltage | Battery | volts | 0 | 16 |  | 1000 |  | from 2027;to 2021;only 2025 |
| 22 1322 | BRZ_BAT_CHARGE_DISCHARGE_CURRENT | Battery charge/discharge current | Battery | amps | 0 | 32 | 10 | 10000 | -2000 | from 2027;to 2022;only 2025 |
| 22 1323 | BRZ_ESTIMATED_BAT_T | Estimated battery temperature | Battery | celsius | 0 | 16 |  | 2 | -40 | from 2027;to 2021;only 2025 |
| 22 1324 | BRZ_REMAINING_BAT_CAPACITY | Remaining battery capacity | Battery | percent | 0 | 16 |  | 10 |  | from 2027;to 2022;only 2025 |
| 22 307A | BRZ_INLET_AIR_T | Inlet air temperature | Engine | fahrenheit | 0 | 8 | 1.8 |  | -40 |  |
## 7A3 -> 7AB (3 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 10C8 | BRZ_LOCK_UP_DUTY_RATIO | Lock up duty ratio | ECU | percent | 0 | 8 |  | 2 |  |  |
| 22 10CB | BRZ_TURBINE_SPEED | Turbine speed | Movement | rpm | 0 | 8 | 32 |  |  | from 2024;to 2022 |
| 22 10D2 | BRZ_TCM_ATF_T | Transmission fluid temperature | Engine | celsius | 0 | 8 |  |  | -50 | from 2024;to 2022 |
## 7B0 -> 7B8 (13 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 03 | BRZ_TIRE_RL_SPD | Rear left wheel speed | Movement | kilometersPerHour | 0 | 8 | 256 | 200 |  | from 2020;to 2014;only 2016,2017,2018 |
| 21 03 | BRZ_TIRE_FR_SPD | Front right wheel speed | Movement | kilometersPerHour | 8 | 8 | 256 | 200 |  | from 2020;to 2014;only 2016,2017,2018 |
| 21 03 | BRZ_TIRE_FL_SPD | Front left wheel speed | Movement | kilometersPerHour | 16 | 8 | 256 | 200 |  | from 2020;to 2014;only 2016,2017,2018 |
| 21 03 | BRZ_TIRE_RR_SPD | Rear right wheel speed | Movement | kilometersPerHour | 24 | 8 | 256 | 200 |  | from 2020;to 2014;only 2016,2017,2018 |
| 21 47 | BRZ_LAT_G | Lateral g | Orientation | gravity | 0 | 8 |  | 50 |  | to 2014;only 2016,2017,2018 |
| 21 47 | BRZ_LNG_G | Longitudinal g | Orientation | gravity | 8 | 8 |  | 50 |  | to 2014;only 2016,2017,2018 |
| 21 47 | BRZ_YAW_RATE | Yaw rate | Orientation | degrees | 16 | 8 |  |  | -128 | to 2014;only 2016,2017,2018 |
| 21 47 | BRZ_STEER_ANGLE | Steering wheel angle | Control | degrees | 24 | 16 |  | 10 | -3276.8 | to 2014;only 2016,2017,2018 |
| 22 1024 | BRZ_FR_VSS | Front right wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2027;to 2021;only 2025 |
| 22 1025 | BRZ_FL_VSS | Front left wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2027;to 2022;only 2025 |
| 22 1026 | BRZ_RR_VSS | Rear right wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2027;to 2022;only 2025 |
| 22 1027 | BRZ_RL_VSS | Rear left wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2027;to 2022;only 2025 |
| 22 1029 | BRZ_STEER_ANGLE_7B0 | Steering wheel angle | Control | degrees | 0 | 16 |  |  |  | from 2027;to 2022;only 2025 |
## 7C0 -> 7C8 (1 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 29 | BRZ_FLI_VOL | Fuel level, volume | Fuel | liters | 0 | 8 |  | 2 |  | to 2014;only 2016,2017,2018 |
## 7E0 -> 7E8 (46 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 01 | BRZ_EOT | Engine oil temperature | Engine | celsius | 224 | 8 |  |  | -40 | from 2020;to 2014;only 2016,2017,2018 |
| 21 21 | BRZ_CC_SPD | Cruise control speed | Cruise control | kilometersPerHour | 8 | 8 |  |  |  | to 2014;only 2016,2017,2018 |
| 21 51 | BRZ_PREV_TRIP_DST | Previous trip distance | Trips | kilometers | 40 | 16 |  | 100 |  | from 2020;to 2014;only 2016,2017,2018 |
| 21 51 | BRZ_VVTOT | Variable valve timing oil temperature | Engine | celsius | 56 | 8 |  |  | -40 | from 2020;to 2014;only 2016,2017,2018 |
| 21 51 | BRZ_EOT_7E0 | Engine oil temperature | Engine | celsius | 72 | 8 |  |  | -40 | from 2020;to 2014;only 2016,2017,2018 |
| 22 0005 | BRZ_ECT_7E0 | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 002F | BRZ_FLI | Fuel level | Fuel | percent | 0 | 8 | 100 | 255 |  |  |
| 22 101E | BRZ_TRIP_CNT | Trip counter | Engine | scalar | 0 | 16 |  |  |  |  |
| 22 10A3 | BRZ_FUEL_INJ_1_WIDTH | Fuel injection 1 pulse width | Fuel | milliseconds | 0 | 8 | 32 | 125 |  | from 2020;to 2014;only 2016,2017,2018 |
| 22 10E5 | BRZ_ODO | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2023;to 2013;only 2016,2017,2018,2021 |
| 22 10E7 | BRZ_EOT_V2 | Engine oil temperature | Engine | celsius | 0 | 8 |  |  | -40 | from 2020;to 2014;only 2016,2017,2018 |
| 22 10EC | BRZ_EXH_VVT_RETARD_ANG | Exhaust VVT retard angle right | Engine | degrees | 0 | 8 |  |  | -50 | from 2020;to 2014;only 2016,2017,2018 |
| 22 10ED | BRZ_EXH_VVT_RETARD_ANG_LEFT | Exhaust VVT retard angle left | Engine | degrees | 0 | 8 |  |  | -50 | from 2020;to 2014;only 2016,2017,2018 |
| 22 1155 | BRZ_ESTIMATED_DIST_OIL_CHANGE | Estimated distance to oil change | Trips | kilometers | 0 | 8 | 100 |  |  |  |
| 22 11BE | BRZ_INT_VVT_CLEANING | Intake VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  | from 2023;to 2021 |
| 22 11BF | BRZ_EXH_VVT_CLEANING | Exhaust VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  | from 2024;to 2022 |
| 22 122F | BRZ_CLUTCH_PRESSED | Clutch pedal position | Control | percent | 0 | 8 |  | 2.55 |  | to 2014;only 2016,2017,2018 |
| 22 1233 | BRZ_BRAKE_PRESSED | Brake pedal position | Control | percent | 0 | 8 |  | 2.55 |  | to 2014;only 2016,2017,2018 |
| 22 1275 | BRZ_THROTTLE_MOTOR_V | Throttle motor voltage | Battery | volts | 0 | 8 | 2 | 25 |  |  |
| 22 1276 | BRZ_SUB_THROTTLE_SENS | Sub throttle sensor | Engine | volts | 0 | 8 |  | 50 |  |  |
| 22 1277 | BRZ_MAIN_THROTTLE_SENS | Main throttle sensor | Engine | volts | 0 | 8 |  | 50 |  |  |
| 22 1278 | BRZ_SUB_ACCEL_SENS | Sub accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  |  |
| 22 1279 | BRZ_MAIN_ACCEL_SENS | Main accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  |  |
| 22 1289 | BRZ_IDLE_MAF | Idle mass air flow | Engine | gramsPerSecond | 0 | 16 |  | 100 |  |  |
| 22 128A | BRZ_IDLE_MAF_FEEDBACK | Idle mass air flow feedback correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 |  |
| 22 128B | BRZ_IDLE_SPD_CTRL | Idle speed control learning value | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2023;to 2021 |
| 22 128C | BRZ_IDLE_AC_LOAD_CORR | Idle A/C load correction | Engine | gramsPerSecond | 0 | 8 |  | 100 |  | from 2023;to 2021 |
| 22 128D | BRZ_ELEC_LOAD_FEEDBACK | Electric load feedback value | Engine | gramsPerSecond | 0 | 8 |  | 100 |  |  |
| 22 128E | BRZ_IDLE_DIRTY_THROTTLE | Idle dirty throttle correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2023;to 2021 |
| 22 128F | BRZ_INT_VVT_ADVANCE_TGT | Intake VVT advance, target angle right | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1290 | BRZ_INT_VVT_ADVANCE_TGT_ANG | Intake VVT advance, target angle left | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1291 | BRZ_EXH_VVT_RETARD_TGT | Exhaust VVT retard, target angle right | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1292 | BRZ_EXH_VVT_RETARD_TGT_ANG | Exhaust VVT retard, target angle left | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1295 | BRZ_PURGE_DENSITY_LEARN | Purge density learn value | Engine | percent | 0 | 8 | 332 | 425 | -100 |  |
| 22 1298 | BRZ_TRANS_TURBINE_SPD | Transmission turbine speed | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 1299 | BRZ_TRANS_LOCK_UP | Transmission lock-up | Engine | percent | 0 | 8 |  |  |  |  |
| 22 12CE | BRZ_AMBIENT_T_SENS_SIG | Ambient temperature for sensor signal | Engine | celsius | 0 | 8 |  | 2 | -40 | from 2023;to 2021 |
| 22 12D1 | BRZ_AMBIENT_T_CTRL | Ambient temperature for control | Engine | celsius | 0 | 8 |  | 2 | -40 |  |
| 22 1352 | BRZ_SPLIT_RAT_FUEL_INJ_1 | Split ratio of fuel injection 1 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1353 | BRZ_SPLIT_RAT_FUEL_INJ_2 | Split ratio of fuel injection 2 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1354 | BRZ_SPLIT_RAT_FUEL_INJ_3 | Split ratio of fuel injection 3 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1355 | BRZ_SPLIT_RAT_FUEL_INJ_4 | Split ratio of fuel injection 4 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1357 | BRZ_DIRECT_FUEL_INJ_TIME_1 | Direct fuel injection time 1 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 1358 | BRZ_DIRECT_FUEL_INJ_TIME_2 | Direct fuel injection time 2 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 1359 | BRZ_DIRECT_FUEL_INJ_TIME_3 | Direct fuel injection time 3 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 135A | BRZ_DIRECT_FUEL_INJ_TIME_4 | Direct fuel injection time 4 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
## 7E1 -> 7E9 (2 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1067 | BRZ_CVT_TURBINE_RPM | Turbine speed | Transmission | rpm | 0 | 8 | 32 |  |  |  |
| 22 11CB | BRZ_TURBINE_REVOLUTION | Turbine revolution speed | Movement | rpm | 0 | 16 | 32 |  |  |  |

## ECUs of the source

- 7A2: engine
- 7E0: engine
- 7E1: transmission
