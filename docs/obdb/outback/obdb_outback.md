# OBDb: outback signal set

Source: OBDb (Open Basic Diagnostics database), https://github.com/OBDb, the OBDb/Subaru-Legacy repository. Data by OBDb volunteers, licensed CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). Derived here: converted to tables, nothing added. Share alike with attribution.

Repository: https://github.com/OBDb/Subaru-Outback, commit 01e28c13f169b1a7786b7ff1f90a88fde0bdfdab. Value = (raw * mul / div) + add; raw is `bits` bits at bit `bix` of the answer to `mode pid` sent to `tx`, answered from `rx`.

## 746 -> 748 (1 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1032 | OUTBACK_STEER_ANGLE_746 | Steering wheel angle, v2 | Control | degrees | 0 | 8 | 5 |  |  | to 2014 |
## 753 -> 75B (8 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1022 | OUTBACK_TP_FL | Front left tire pressure | Tires | psi | 0 | 8 |  | 5 |  | from 2026;to 2014 |
| 22 1022 | OUTBACK_TP_FR | Front right tire pressure | Tires | psi | 8 | 8 |  | 5 |  | from 2026;to 2014 |
| 22 1022 | OUTBACK_TP_RR | Rear right tire pressure | Tires | psi | 16 | 8 |  | 5 |  | from 2026;to 2014 |
| 22 1022 | OUTBACK_TP_RL | Rear left tire pressure | Tires | psi | 24 | 8 |  | 5 |  | from 2026;to 2014 |
| 22 1028 | OUTBACK_TID1 | Tire 1 id | Tires | scalar | 0 | 24 |  |  |  | from 2026;to 2014 |
| 22 1028 | OUTBACK_TID2 | Tire 2 id | Tires | scalar | 24 | 24 |  |  |  | from 2026;to 2014 |
| 22 1028 | OUTBACK_TID3 | Tire 3 id | Tires | scalar | 48 | 24 |  |  |  | from 2026;to 2014 |
| 22 1028 | OUTBACK_TID4 | Tire 4 id | Tires | scalar | 72 | 24 |  |  |  | from 2026;to 2014 |
## 7A2 -> 7A8 (3 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 10A6 | OUTBACK_ACC_POS | Accelerator pedal position | Control | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2013;only 2015,2016,2017,2019,2021 |
| 22 1135 | OUTBACK_12V_C | 12V battery current | Battery | milliamps | 0 | 8 |  |  | -128 | from 2027;to 2022 |
| 22 1136 | OUTBACK_12V_T | 12V battery temperature raw | Battery | scalar | 0 | 8 |  |  |  | from 2027;to 2019;only 2021,2022 |
## 7A2 -> 7AA (105 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 0005 | OUTBACK_ECT | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 | from 2014;to 2012 |
| 22 0023 | OUTBACK_FRP | Fuel rail pressure | Fuel | kilopascal | 0 | 16 |  |  |  |  |
| 22 003C | OUTBACK_EGT_AT_CATALYST_INLET | Exhaust gas temperature, catalyst inlet | Engine | celsius | 0 | 16 |  |  |  | from 2014;to 2012 |
| 22 003E | OUTBACK_EGT_DPF_INLET | Exhaust gas temperature at DPF inlet | Engine | celsius | 0 | 16 |  |  |  |  |
| 22 10A1 | OUTBACK_MAF_VOLTAGE | Mass airflow sensor voltage | Battery | volts | 0 | 8 |  | 50 |  | from 2027;to 2012;only 2014,2015,2016,2017,2019,2020,2021,2022 |
| 22 10A4 | OUTBACK_FUEL_INJECTOR_2_PULSE_WIDTH | Fuel injector #2 pulse width | Fuel | milliseconds | 0 | 8 |  | 3.90625 |  | from 2021;to 2019 |
| 22 10A5 | OUTBACK_ODO_7A2_10A5 | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2019;to 2012;only 2014,2015,2016,2017 |
| 22 10A7 | OUTBACK_FUEL_T | Fuel temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 10AB | OUTBACK_RADIATOR_FAN | Radiator fan control | ECU | percent | 0 | 8 |  |  |  | from 2027;to 2022 |
| 22 10AC | OUTBACK_PRIMARY_BOOST_CTRL | Primary boost control | Engine | percent | 0 | 8 | 20 | 51 |  | from 2027;to 2023 |
| 22 10AE | OUTBACK_CPC_VALVE_DUTY_CYCLE | Canister purge control valve duty cycle | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2012;only 2014,2016,2017,2018,2019,2021 |
| 22 10B1 | OUTBACK_EGR_STEPS | Exhaust gas recirculation steps | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2019,2021 |
| 22 10B2 | OUTBACK_ALTERNATOR_DUTY | Alternator duty | ECU | percent | 0 | 8 |  |  |  | from 2027;to 2017;only 2019,2020,2021 |
| 22 10B3 | OUTBACK_FUEL_PUMP_DUTY | Fuel pump duty | Fuel | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2022 |
| 22 10B4 | OUTBACK_INTAKE_VVT_ADVANCE_RIGHT | Intake VVT advance angle right | ECU | degrees | 0 | 8 |  |  | -50 | from 2027;to 2012;only 2014,2016,2017,2018,2019,2021 |
| 22 10B5 | OUTBACK_INTAKE_VVT_ADVANCE_LEFT | Intake VVT advance angle left | ECU | degrees | 0 | 8 |  |  | -50 | from 2027;to 2012;only 2014,2016,2017,2018,2019,2020,2021 |
| 22 10B6 | OUTBACK_OCV_DUTY_RIGHT | Oil control valve duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2012;only 2014,2015,2016,2017,2018,2019,2020,2021 |
| 22 10B7 | OUTBACK_OCV_DUTY_LEFT | Oil control valve duty left | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2012;only 2014,2015,2016,2017,2018,2019,2021 |
| 22 10BE | OUTBACK_A_F_SENSOR_1 | A/F sensor #1 | ECU | scalar | 0 | 8 | 1.99 | 255 |  | from 2027;to 2012;only 2014,2015,2016,2017,2018,2019,2021 |
| 22 10D2 | OUTBACK_EWG_VALVE_POSITION_SENSOR_LEARNING_CLOSED | Electric waste gate valve position sensor learning value at fully-closed position | Engine | millimeters | 0 | 8 | 39.8 | 255 | -10 | from 2027;to 2022 |
| 22 10D3 | OUTBACK_EWG_VALVE_REQUEST_POSITION | Electric waste gate valve request position value | ECU | millimeters | 0 | 16 | 40 | 65535 | -10 | from 2027;to 2022 |
| 22 10D4 | OUTBACK_EWG_VALVE_ACTUAL_POSITION | Electric waste gate valve actual position value | ECU | millimeters | 0 | 16 | 40 | 65535 | -10 | from 2027;to 2022 |
| 22 10DE | OUTBACK_THROTTLE_MOTOR_DUTY | Throttle motor duty | ECU | percent | 0 | 8 | 0.784 |  | -100 | from 2027;to 2012;only 2014,2015,2016,2017,2019,2020,2021 |
| 22 10E3 | OUTBACK_CRUISE_VSS_T | Cruise speed, set | Cruise control | kilometersPerHour | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2019,2020,2021 |
| 22 10E5 | OUTBACK_ODO_7A2_10E5 | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2018,2019,2020,2021 |
| 22 10E6 | OUTBACK_FUEL_TANK_AIR_PRESSURE | Fuel tank air pressure | Fuel | unknown | 0 | 16 |  | 100 |  | from 2027;to 2022 |
| 22 10E8 | OUTBACK_OSV_DUTY_RIGHT | Oil supply value, duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2022 |
| 22 10E9 | OUTBACK_OSV_DUTY_LEFT | Oil supply value, duty left | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2022 |
| 22 10EE | OUTBACK_EXHAUST_OCV_DUTY_RIGHT | Exhaust OCV duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2021 |
| 22 10EF | OUTBACK_EXHAUST_OCV_DUTY_LEFT | Exhaust OCV duty left | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2021 |
| 22 110B | OUTBACK_ROUGHNESS_MONITOR_1 | Roughness monitor #1 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2017;only 2019,2021 |
| 22 110C | OUTBACK_ROUGHNESS_MONITOR_2 | Roughness monitor #2 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2018,2019,2021 |
| 22 110D | OUTBACK_ROUGHNESS_MONITOR_3 | Roughness monitor #3 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2019,2021 |
| 22 110E | OUTBACK_ROUGHNESS_MONITOR_4 | Roughness monitor #4 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2019,2020,2021 |
| 22 1116 | OUTBACK_FINAL_INJECTION_AMOUNT_MM_ST | Final injection amount | ECU | scalar | 0 | 16 |  |  |  |  |
| 22 1118 | OUTBACK_TARGET_INTAKE_MANIFOLD_PRESSURE | Target intake manifold pressure | ECU | kilopascal | 0 | 8 |  |  |  | from 2014;to 2012 |
| 22 111B | OUTBACK_EGR_TARGET_VALVE_OPENING_ANGLE | Exhaust gas recirculation target valve opening angle | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 111C | OUTBACK_EGR_VALVE_OPENING_ANGLE | Exhaust gas recirculation valve opening angle | ECU | degrees | 0 | 8 |  |  | -50 |  |
| 22 111F | OUTBACK_INLET_AIR_T_AFTER_AIR_FILTER | Inlet air temperature, after air filter | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 1121 | OUTBACK_TARGET_ENGINE_SPEED | Target engine speed | Movement | rpm | 0 | 16 |  | 4 |  | from 2027;to 2012;only 2014,2015,2016,2017,2019,2020,2021 |
| 22 112A | OUTBACK_MILEAGE_AFTER_INJECTOR_LEARNING | Mileage after injector learning | ECU | kilometers | 0 | 16 | 5 |  |  |  |
| 22 112B | OUTBACK_MILEAGE_AFTER_INJECTOR_REPLACEMENT | Mileage after injector replacement | ECU | kilometers | 0 | 16 | 5 |  |  |  |
| 22 112C | OUTBACK_INTERIOR_HEATER | Interior heater | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 112D | OUTBACK_QUANTITY_CORRECTION_1 | Quantity correction cylinder #1 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 112E | OUTBACK_QUANTITY_CORRECTION_2 | Quantity correction cylinder #2 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 112F | OUTBACK_QUANTITY_CORRECTION_3 | Quantity correction cylinder #3 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1130 | OUTBACK_QUANTITY_CORRECTION_4 | Quantity correction cylinder #4 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1149 | OUTBACK_CUM_ASH_RAT | Cumulative ash ratio | Engine | percent | 0 | 8 |  |  |  |  |
| 22 114A | OUTBACK_PRESSURE_DIFFERENCE_BETWEEN_DPF_INLET_AND_OUTLET | Pressure difference between DPF inlet and outlet | ECU | kilopascal | 0 | 8 |  |  |  |  |
| 22 114B | OUTBACK_ESTIMATED_CATALYST_T | Estimated catalyst temperature | Engine | celsius | 0 | 8 | 5 |  | -40 |  |
| 22 114C | OUTBACK_ESTIMATED_DPF_T | Estimated DPF temperature | Engine | celsius | 0 | 8 | 5 |  | -40 |  |
| 22 114D | OUTBACK_SOOT_ACCUMULATION_RATIO | Soot accumulation ratio | ECU | percent | 0 | 8 |  |  |  |  |
| 22 114E | OUTBACK_OIL_DILUTION_RATIO | Oil dilution ratio | ECU | percent | 0 | 8 |  |  |  |  |
| 22 1155 | OUTBACK_ESTIMATED_DIST_OIL | Estimated distance to oil change | Trips | kilometers | 0 | 8 | 100 |  |  |  |
| 22 1156 | OUTBACK_RUNNING_DISTANCE_SINCE_LAST_DPF_REGENERATION | Running distance since last DPF regeneration | Trips | kilometers | 0 | 16 |  |  |  |  |
| 22 1157 | OUTBACK_DPF_REGENERATION_COUNT | Diesel particulate filter regeneration count | ECU | scalar | 0 | 16 |  |  |  |  |
| 22 1158 | OUTBACK_MQI_FLV_1_1 | Micro-quantity-injection final learning value #1 cylinder #1 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1158 | OUTBACK_MQI_FLV_2_1 | Micro-quantity-injection final learning value #2 cylinder #1 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 1158 | OUTBACK_MQI_FLV_3_1 | Micro-quantity-injection final learning value #3 cylinder #1 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 1158 | OUTBACK_MQI_FLV_4_1 | Micro-quantity-injection final learning value #4 cylinder #1 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 1158 | OUTBACK_MQI_FLV_5_1 | Micro-quantity-injection final learning value #5 cylinder #1 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 1159 | OUTBACK_MQI_FLV_1_2 | Micro-quantity-injection final learning value #1 cylinder #2 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1159 | OUTBACK_MQI_FLV_2_2 | Micro-quantity-injection final learning value #2 cylinder #2 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 1159 | OUTBACK_MQI_FLV_3_2 | Micro-quantity-injection final learning value #3 cylinder #2 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 1159 | OUTBACK_MQI_FLV_4_2 | Micro-quantity-injection final learning value #4 cylinder #2 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 1159 | OUTBACK_MQI_FLV_5_2 | Micro-quantity-injection final learning value #5 cylinder #2 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 115A | OUTBACK_MQI_FLV_1_3 | Micro-quantity-injection final learning value #1 cylinder #3 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 115A | OUTBACK_MQI_FLV_2_3 | Micro-quantity-injection final learning value #2 cylinder #3 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 115A | OUTBACK_MQI_FLV_3_3 | Micro-quantity-injection final learning value #3 cylinder #3 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 115A | OUTBACK_MQI_FLV_4_3 | Micro-quantity-injection final learning value #4 cylinder #3 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 115A | OUTBACK_MQI_FLV_5_3 | Micro-quantity-injection final learning value #5 cylinder #3 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 115B | OUTBACK_MQI_FLV_1_4 | Micro-quantity-injection final learning value #1 cylinder #4 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 115B | OUTBACK_MQI_FLV_2_4 | Micro-quantity-injection final learning value #2 cylinder #4 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 115B | OUTBACK_MQI_FLV_3_4 | Micro-quantity-injection final learning value #3 cylinder #4 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 115B | OUTBACK_MQI_FLV_4_4 | Micro-quantity-injection final learning value #4 cylinder #4 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 115B | OUTBACK_MQI_FLV_5_4 | Micro-quantity-injection final learning value #5 cylinder #4 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 1161 | OUTBACK_INDIVIDUAL_PUMP_DIFFERENCE_LEARNING_VALUE | Individual pump difference learning value | ECU | milliamps | 0 | 16 |  |  |  |  |
| 22 1162 | OUTBACK_FINAL_MAIN_INJECTION_PERIOD | Final main injection period | ECU | milliseconds | 0 | 16 |  | 1000 |  |  |
| 22 116A | OUTBACK_DIST_SINCE_PF_WARN | Distance since particulate filter warning | Trips | kilometers | 0 | 16 |  |  |  |  |
| 22 1189 | OUTBACK_OIL_DILUTION_AMOUNT | Oil dilution amount | ECU | scalar | 0 | 8 |  | 200 |  |  |
| 22 11A1 | OUTBACK_DPF_REGEN_CNT | Diesel particulate filter regeneration attempts | Engine | scalar | 0 | 16 |  |  |  |  |
| 22 11D0 | OUTBACK_KNOCKING_SIGNAL | Knocking signal | Control | degrees | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2016,2017,2018,2019,2020,2021 |
| 22 122F | OUTBACK_CLUTCH_SWITCH | Clutch switch | Control | scalar | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2018,2019,2020,2021,2022 |
| 22 1230 | OUTBACK_STOP_LIGHT_SWITCH | Stop light switch | Lights | scalar | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2018,2019,2020,2021,2022 |
| 22 1231 | OUTBACK_CC_SET_COAST_SWITCH | Cruise control set/coast switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2027;to 2014;only 2016,2017,2018,2019,2020,2021 |
| 22 1232 | OUTBACK_CC_RESUME_ACCELERATE_SWITCH | Cruise control resume/accelerate switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2019,2021 |
| 22 1233 | OUTBACK_BRAKE_SWITCH | Brake switch | Control | scalar | 0 | 8 |  |  |  | from 2027;to 2014;only 2016,2017,2019,2020,2021 |
| 22 1234 | OUTBACK_CC_MAIN_TOGGLE_SWITCH | Cruise control main toggle switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2016,2017,2018,2019,2020,2021 |
| 22 124A | OUTBACK_CC_CANCEL_SWITCH | Cruise control cancel switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2018,2019,2020,2021 |
| 22 124C | OUTBACK_OIL_LEVEL_SWITCH | Oil level switch | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2012;only 2014,2015,2016,2017,2019,2020,2021 |
| 22 124F | OUTBACK_GLOW_RELAY_SWITCH | Glow relay switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 1251 | OUTBACK_SUB_FUEL_PUMP_RELAY_SWITCH | Sub fuel pump relay switch | Fuel | scalar | 0 | 8 |  |  |  |  |
| 22 1254 | OUTBACK_INJECTOR_LEARNING_SWITCH | Injector learning switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 125B | OUTBACK_DPF_ACTIVE_REGENERATION_SWITCH | Diesel particulate filter active regeneration switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 129C | OUTBACK_ENGINE_STARTING_TIME | Engine starting time | ECU | milliseconds | 0 | 16 | 10 |  |  | from 2027;to 2022 |
| 22 12ED | OUTBACK_MAF_AVG | Mass air flow, average | Engine | gramsPerSecond | 0 | 16 |  | 100 |  | from 2027;to 2021 |
| 22 1314 | OUTBACK_MONITOR_1 | Cylinder monitor #1 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2019;only 2021 |
| 22 1315 | OUTBACK_MONITOR_2 | Cylinder monitor #2 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2017;only 2019,2020,2021 |
| 22 1316 | OUTBACK_MONITOR_3 | Cylinder monitor #3 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2014;only 2016,2017,2019,2020,2021 |
| 22 1317 | OUTBACK_MONITOR_4 | Cylinder monitor #4 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2017;only 2019,2020,2021 |
| 22 1321 | OUTBACK_BAT_TERMINAL_VOLTAGE | Battery terminal voltage | Battery | volts | 0 | 16 |  | 1000 |  | from 2027;to 2021 |
| 22 1322 | OUTBACK_BAT_CHARGE_DISCHARGE_CURRENT | Battery charge/discharge current | Battery | amps | 0 | 32 | 10 | 10000 | -2000 | from 2027;to 2014;only 2016,2017,2019,2020,2021 |
| 22 1323 | OUTBACK_ESTIMATED_BAT_T | Estimated battery temperature | Battery | celsius | 0 | 16 |  | 2 | -40 | from 2027;to 2019;only 2021 |
| 22 1324 | OUTBACK_REMAINING_BAT_CAPACITY | Remaining battery capacity | Battery | percent | 0 | 16 |  | 10 |  | from 2027;to 2021 |
| 22 307A | OUTBACK_INLET_AIR_T | Inlet air temperature | Engine | fahrenheit | 0 | 8 | 1.8 |  | -40 |  |
## 7A3 -> 7AB (17 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 10C8 | OUTBACK_LOCK_UP_DUTY_RATIO | Lock up duty ratio | ECU | percent | 0 | 8 |  | 2 |  | from 2027;to 2021 |
| 22 10C9 | OUTBACK_TRANSFER_DUTY_RATIO | Transfer duty ratio | ECU | percent | 0 | 8 |  | 2 |  |  |
| 22 10CB | OUTBACK_TURBINE_SPEED | Turbine speed | Movement | rpm | 0 | 8 | 32 |  |  | from 2027;to 2019;only 2021 |
| 22 10D2 | OUTBACK_CVT_T | Continuously variable transmission temperature | Engine | celsius | 0 | 8 |  |  | -50 | from 2027;to 2021 |
| 22 1138 | OUTBACK_SECONDARY_PULLEY_SPEED | Secondary pulley speed | Movement | rpm | 0 | 16 |  |  |  | from 2027;to 2021 |
| 22 113A | OUTBACK_ACTUAL_SECONDARY_PRESSURE | Actual secondary pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  | from 2027;to 2021 |
| 22 113B | OUTBACK_SECONDARY_SET_CURRENT | Secondary set current | ECU | milliamps | 0 | 16 |  |  |  | from 2027;to 2021 |
| 22 113C | OUTBACK_SECONDARY_ACTUAL_CURRENT | Secondary actual current | ECU | milliamps | 0 | 16 |  |  |  | from 2027;to 2021 |
| 22 113D | OUTBACK_TARGET_GEAR_RATIO | Target gear ratio | Transmission | scalar | 0 | 8 | 256 | 65535 |  | from 2027;to 2021 |
| 22 113E | OUTBACK_ACTUAL_GEAR_RATIO | Actual gear ratio | Transmission | scalar | 0 | 16 | 256 | 65535 |  | from 2027;to 2021 |
| 22 1141 | OUTBACK_ACTUAL_PRIMARY_PRESSURE | Actual primary pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  | from 2027;to 2022 |
| 22 1146 | OUTBACK_PRIMARY_PULLEY_SPEED | Primary pulley speed | Movement | rpm | 0 | 16 |  |  |  | from 2027;to 2021 |
| 22 1147 | OUTBACK_FRONT_WHEEL_SPEED | Front wheel speed | Movement | rpm | 0 | 16 |  |  |  | from 2027;to 2021 |
| 22 12B1 | OUTBACK_ACTUAL_LINE_PRESSURE | Actual line pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  | from 2027;to 2021 |
| 22 12B2 | OUTBACK_LIN_SOLENOID_ACTUAL_CURRENT | Lin. solenoid actual current | ECU | milliamps | 0 | 16 |  |  |  | from 2027;to 2021 |
| 22 12B4 | OUTBACK_AWD_SOLENOID_SET_CURRENT | All-wheel drive solenoid set current | ECU | milliamps | 0 | 16 |  |  |  | from 2027;to 2021 |
| 22 12B5 | OUTBACK_AWD_SOLENOID_ACTUAL_CURRENT | All-wheel drive solenoid actual current | ECU | milliamps | 0 | 16 |  |  |  | from 2027;to 2021 |
## 7B0 -> 7B8 (13 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 03 | OUTBACK_TIRE_RL_SPD | Rear left wheel speed | Movement | kilometersPerHour | 0 | 8 | 256 | 200 |  |  |
| 21 03 | OUTBACK_TIRE_FR_SPD | Front right wheel speed | Movement | kilometersPerHour | 8 | 8 | 256 | 200 |  |  |
| 21 03 | OUTBACK_TIRE_FL_SPD | Front left wheel speed | Movement | kilometersPerHour | 16 | 8 | 256 | 200 |  |  |
| 21 03 | OUTBACK_TIRE_RR_SPD | Rear right wheel speed | Movement | kilometersPerHour | 24 | 8 | 256 | 200 |  |  |
| 21 47 | OUTBACK_LAT_G | Lateral g | Orientation | gravity | 0 | 8 |  | 50 |  |  |
| 21 47 | OUTBACK_LNG_G | Longitudinal g | Orientation | gravity | 8 | 8 |  | 50 |  |  |
| 21 47 | OUTBACK_YAW_RATE | Yaw rate | Orientation | degrees | 16 | 8 |  |  | -128 |  |
| 21 47 | OUTBACK_STEER_ANGLE_7B0 | Steering wheel angle | Control | degrees | 24 | 16 |  | 10 | -3276.8 |  |
| 22 1024 | OUTBACK_FR_VSS | Front right wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2026;to 2014 |
| 22 1025 | OUTBACK_FL_VSS | Front left wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2026;to 2014 |
| 22 1026 | OUTBACK_RR_VSS | Rear right wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2026;to 2014 |
| 22 1027 | OUTBACK_RL_VSS | Rear left wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2026;to 2014 |
| 22 1029 | OUTBACK_STEER_ANGLE | Steering wheel angle | Control | degrees | 0 | 16 |  |  |  | from 2026;to 2014 |
## 7E0 -> 7E8 (51 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 01 | OUTBACK_EOT | Engine oil temperature | Engine | celsius | 224 | 8 |  |  | -40 |  |
| 21 21 | OUTBACK_CC_SPD | Cruise control speed | Cruise control | kilometersPerHour | 8 | 8 |  |  |  |  |
| 21 51 | OUTBACK_PREV_TRIP_DST | Previous trip distance | Trips | kilometers | 40 | 16 |  | 100 |  |  |
| 21 51 | OUTBACK_VVTOT | Variable valve timing oil temperature | Engine | celsius | 56 | 8 |  |  | -40 |  |
| 21 51 | OUTBACK_EOT_7E0 | Engine oil temperature | Engine | celsius | 72 | 8 |  |  | -40 |  |
| 22 0005 | OUTBACK_ECT_7E0 | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 | from 2014;to 2012 |
| 22 002F | OUTBACK_FLI | Fuel level | Fuel | percent | 0 | 8 | 100 | 255 |  | from 2015;to 2012 |
| 22 101E | OUTBACK_TRIP_CNT | Trip counter | Engine | scalar | 0 | 16 |  |  |  | from 2023;to 2012;only 2014,2016,2017,2020 |
| 22 10A3 | OUTBACK_FUEL_INJ_1_WIDTH | Fuel injection 1 pulse width | Fuel | milliseconds | 0 | 8 | 32 | 125 |  | from 2023;to 2012;only 2014,2016,2017,2020 |
| 22 10AC | OUTBACK_PRIMARY_BOOST_CTRL_7E0 | Primary boost control | Engine | percent | 0 | 8 | 20 | 51 |  | from 2023;to 2020 |
| 22 10AF | OUTBACK_TUMBLE_GEN_VLV_POS | Tumble generator valve position sensor right | Engine | volts | 0 | 8 |  | 50 |  | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 10B0 | OUTBACK_TUMBLE_GEN_VLV_POS_SENS | Tumble generator valve position sensor left | Engine | volts | 0 | 8 |  | 50 |  | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 10E5 | OUTBACK_ODO | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2027;to 2012;only 2023,2024 |
| 22 10E7 | OUTBACK_EOT_V2 | Engine oil temperature | Engine | celsius | 0 | 8 |  |  | -40 | from 2023;to 2012;only 2014,2015,2016,2017,2019,2020 |
| 22 10EC | OUTBACK_EXH_VVT_RETARD_ANG | Exhaust VVT retard angle right | Engine | degrees | 0 | 8 |  |  | -50 | from 2025;to 2020;only 2023 |
| 22 10ED | OUTBACK_EXH_VVT_RETARD_ANG_LEFT | Exhaust VVT retard angle left | Engine | degrees | 0 | 8 |  |  | -50 | from 2025;to 2020;only 2023 |
| 22 1149 | OUTBACK_CUM_ASH_RAT_7E0 | Cumulative ash ratio | Engine | percent | 0 | 8 |  |  |  |  |
| 22 1155 | OUTBACK_ESTIMATED_DIST_OIL_CHANGE | Estimated distance to oil change | Trips | kilometers | 0 | 8 | 100 |  |  |  |
| 22 116A | OUTBACK_DIST_SINCE_PF_WARN_7E0 | Distance since particulate filter warning | Trips | kilometers | 0 | 16 |  |  |  |  |
| 22 11BE | OUTBACK_INT_VVT_CLEANING | Intake VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  | from 2023;to 2017;only 2020 |
| 22 11BF | OUTBACK_EXH_VVT_CLEANING | Exhaust VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  | from 2023;to 2020 |
| 22 122F | OUTBACK_CLUTCH_PRESSED | Clutch pedal position | Control | percent | 0 | 8 |  | 2.55 |  | from 2022;to 2012;only 2014,2015,2016,2017,2018,2019,2020 |
| 22 1233 | OUTBACK_BRAKE_PRESSED | Brake pedal position | Control | percent | 0 | 8 |  | 2.55 |  | from 2022;to 2014;only 2016,2017,2019,2020 |
| 22 1275 | OUTBACK_THROTTLE_MOTOR_V | Throttle motor voltage | Battery | volts | 0 | 8 | 2 | 25 |  | from 2025;to 2012;only 2014,2016,2017,2020,2023 |
| 22 1276 | OUTBACK_SUB_THROTTLE_SENS | Sub throttle sensor | Engine | volts | 0 | 8 |  | 50 |  | from 2025;to 2012;only 2014,2016,2017,2020,2023 |
| 22 1277 | OUTBACK_MAIN_THROTTLE_SENS | Main throttle sensor | Engine | volts | 0 | 8 |  | 50 |  | from 2023;to 2012;only 2014,2016,2017,2020 |
| 22 1278 | OUTBACK_SUB_ACCEL_SENS | Sub accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  | from 2025;to 2012;only 2014,2016,2017,2020,2023 |
| 22 1279 | OUTBACK_MAIN_ACCEL_SENS | Main accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  | from 2023;to 2012;only 2014,2016,2017,2020 |
| 22 1289 | OUTBACK_IDLE_MAF | Idle mass air flow | Engine | gramsPerSecond | 0 | 16 |  | 100 |  | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 128A | OUTBACK_IDLE_MAF_FEEDBACK | Idle mass air flow feedback correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 128B | OUTBACK_IDLE_SPD_CTRL | Idle speed control learning value | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2023;to 2014;only 2016,2017,2020 |
| 22 128C | OUTBACK_IDLE_AC_LOAD_CORR | Idle A/C load correction | Engine | gramsPerSecond | 0 | 8 |  | 100 |  | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 128D | OUTBACK_ELEC_LOAD_FEEDBACK | Electric load feedback value | Engine | gramsPerSecond | 0 | 8 |  | 100 |  | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 128E | OUTBACK_IDLE_DIRTY_THROTTLE | Idle dirty throttle correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 128F | OUTBACK_INT_VVT_ADVANCE_TGT | Intake VVT advance, target angle right | Engine | degrees | 0 | 8 |  |  | -50 | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 1290 | OUTBACK_INT_VVT_ADVANCE_TGT_ANG | Intake VVT advance, target angle left | Engine | degrees | 0 | 8 |  |  | -50 | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 1291 | OUTBACK_EXH_VVT_RETARD_TGT | Exhaust VVT retard, target angle right | Engine | degrees | 0 | 8 |  |  | -50 | from 2025;to 2020;only 2023 |
| 22 1292 | OUTBACK_EXH_VVT_RETARD_TGT_ANG | Exhaust VVT retard, target angle left | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;to 2020 |
| 22 1295 | OUTBACK_PURGE_DENSITY_LEARN | Purge density learn value | Engine | percent | 0 | 8 | 332 | 425 | -100 | from 2023;to 2014;only 2016,2017,2020 |
| 22 1298 | OUTBACK_TRANS_TURBINE_SPD | Transmission turbine speed | Movement | rpm | 0 | 16 |  |  |  | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 1299 | OUTBACK_TRANS_LOCK_UP | Transmission lock-up | Engine | percent | 0 | 8 |  |  |  | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 12CE | OUTBACK_AMBIENT_T_SENS_SIG | Ambient temperature for sensor signal | Engine | celsius | 0 | 8 |  | 2 | -40 | from 2025;to 2014;only 2016,2017,2020,2023 |
| 22 12D1 | OUTBACK_AMBIENT_T_CTRL | Ambient temperature for control | Engine | celsius | 0 | 8 |  | 2 | -40 | from 2025;to 2014;only 2016,2017,2020,2022,2023 |
| 22 1352 | OUTBACK_SPLIT_RAT_FUEL_INJ_1 | Split ratio of fuel injection 1 | Fuel | percent | 0 | 8 | 20 | 51 |  | from 2025;to 2020;only 2022,2023 |
| 22 1353 | OUTBACK_SPLIT_RAT_FUEL_INJ_2 | Split ratio of fuel injection 2 | Fuel | percent | 0 | 8 | 20 | 51 |  | from 2025;to 2020;only 2023 |
| 22 1354 | OUTBACK_SPLIT_RAT_FUEL_INJ_3 | Split ratio of fuel injection 3 | Fuel | percent | 0 | 8 | 20 | 51 |  | from 2025;to 2020;only 2022,2023 |
| 22 1355 | OUTBACK_SPLIT_RAT_FUEL_INJ_4 | Split ratio of fuel injection 4 | Fuel | percent | 0 | 8 | 20 | 51 |  | from 2025;to 2020;only 2022,2023 |
| 22 1357 | OUTBACK_DIRECT_FUEL_INJ_TIME_1 | Direct fuel injection time 1 | Fuel | milliseconds | 0 | 16 |  | 250 |  | from 2025;to 2020;only 2023 |
| 22 1358 | OUTBACK_DIRECT_FUEL_INJ_TIME_2 | Direct fuel injection time 2 | Fuel | milliseconds | 0 | 16 |  | 250 |  | from 2025;to 2020;only 2023 |
| 22 1359 | OUTBACK_DIRECT_FUEL_INJ_TIME_3 | Direct fuel injection time 3 | Fuel | milliseconds | 0 | 16 |  | 250 |  | from 2025;to 2020;only 2022,2023 |
| 22 135A | OUTBACK_DIRECT_FUEL_INJ_TIME_4 | Direct fuel injection time 4 | Fuel | milliseconds | 0 | 16 |  | 250 |  | from 2025;to 2020;only 2022,2023 |
## 7E1 -> 7E9 (9 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1017 | OUTBACK_CVT_T | CVT fluid temperature | Transmission | celsius | 0 | 8 |  |  | -50 |  |
| 22 1045 | OUTBACK_CVT_LOCKUP_DUTY | Torque converter lock-up duty | Transmission | percent | 0 | 8 |  | 2 |  |  |
| 22 1065 | OUTBACK_AWD_TRANSFER_DUTY | AWD transfer clutch duty | Transmission | percent | 0 | 8 |  | 2 |  |  |
| 22 1067 | OUTBACK_CVT_TURBINE_RPM | Turbine speed | Transmission | rpm | 0 | 8 | 32 |  |  |  |
| 22 11CB | OUTBACK_TURBINE_REVOLUTION | Turbine revolution speed | Movement | rpm | 0 | 16 | 32 |  |  |  |
| 22 300E | OUTBACK_CVT_PRI_PULLEY_RPM | CVT primary pulley speed | Transmission | rpm | 0 | 16 |  |  |  |  |
| 22 30D0 | OUTBACK_CVT_SEC_PULLEY_RPM | CVT secondary pulley speed | Transmission | rpm | 0 | 16 |  |  |  |  |
| 22 30DA | OUTBACK_CVT_RATIO | CVT gear ratio, actual | Transmission | scalar | 0 | 16 |  | 255 |  |  |
| 22 30F8 | OUTBACK_CVT_RATIO_TGT | CVT gear ratio, target | Transmission | scalar | 0 | 16 |  | 255 |  |  |

## ECUs of the source

- 753: tpms
- 7A2: engine
- 7E0: engine
- 7E1: transmission
