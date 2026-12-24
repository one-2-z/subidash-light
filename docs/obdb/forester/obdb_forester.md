# OBDb: forester signal set

Source: OBDb (Open Basic Diagnostics database), https://github.com/OBDb, the OBDb/Subaru-Legacy repository. Data by OBDb volunteers, licensed CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). Derived here: converted to tables, nothing added. Share alike with attribution.

Repository: https://github.com/OBDb/Subaru-Forester, commit b3832a899f60bc90f2017dbe6d3b31e73ad9a2fe. Value = (raw * mul / div) + add; raw is `bits` bits at bit `bix` of the answer to `mode pid` sent to `tx`, answered from `rx`.

## 746 -> 748 (1 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1032 | FORESTER_STEER_ANGLE_746 | Steering wheel angle, v2 | Control | degrees | 0 | 8 | 5 |  |  | to 2014;only 2017 |
## 753 -> 75B (8 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1022 | FORESTER_TP_FL | Front left tire pressure | Tires | psi | 0 | 8 |  | 5 |  | from 2027;to 2014;only 2017,2018 |
| 22 1022 | FORESTER_TP_FR | Front right tire pressure | Tires | psi | 8 | 8 |  | 5 |  | from 2027;to 2014;only 2017,2018 |
| 22 1022 | FORESTER_TP_RR | Rear right tire pressure | Tires | psi | 16 | 8 |  | 5 |  | from 2027;to 2014;only 2017,2018 |
| 22 1022 | FORESTER_TP_RL | Rear left tire pressure | Tires | psi | 24 | 8 |  | 5 |  | from 2027;to 2014;only 2017,2018 |
| 22 1028 | FORESTER_TID1 | Tire 1 id | Tires | scalar | 0 | 24 |  |  |  | from 2027;to 2014;only 2017,2018 |
| 22 1028 | FORESTER_TID2 | Tire 2 id | Tires | scalar | 24 | 24 |  |  |  | from 2027;to 2014;only 2017,2018 |
| 22 1028 | FORESTER_TID3 | Tire 3 id | Tires | scalar | 48 | 24 |  |  |  | from 2027;to 2014;only 2017,2018 |
| 22 1028 | FORESTER_TID4 | Tire 4 id | Tires | scalar | 72 | 24 |  |  |  | from 2027;to 2014;only 2017,2018 |
## 7A2 -> 7A8 (4 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 10A6 | FORESTER_ACC_POS | Accelerator pedal position | Control | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2015;only 2017,2018,2019,2020,2021,2022,2023,2024 |
| 22 1135 | FORESTER_12V_C | 12V battery current | Battery | milliamps | 0 | 8 |  |  | -128 | from 2017;to 2015 |
| 22 1136 | FORESTER_12V_T | 12V battery temperature | Battery | celsius | 0 | 8 |  |  | -40 | from 2017;to 2015 |
| 22 12ED | FORESTER_MAF_AVG | Mass air flow, average | Engine | gramsPerSecond | 0 | 16 |  | 100 |  | from 2027;to 2022;only 2024 |
## 7A2 -> 7AA (100 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 0023 | FORESTER_FRP | Fuel rail pressure | Fuel | kilopascal | 0 | 16 |  |  |  |  |
| 22 003C | FORESTER_EGT_AT_CATALYST_INLET | Exhaust gas temperature, catalyst inlet | Engine | celsius | 0 | 16 |  |  |  |  |
| 22 003E | FORESTER_EGT_DPF_INLET | Exhaust gas temperature at DPF inlet | Engine | celsius | 0 | 16 |  |  |  |  |
| 22 10A1 | FORESTER_MAF_VOLTAGE | Mass airflow sensor voltage | Battery | volts | 0 | 8 |  | 50 |  | from 2019;to 2015;only 2017 |
| 22 10A4 | FORESTER_FUEL_INJECTOR_2_PULSE_WIDTH | Fuel injector #2 pulse width | Fuel | milliseconds | 0 | 8 |  | 3.90625 |  |  |
| 22 10A5 | FORESTER_ODO_7A2_10A5 | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2026;to 2015;only 2017,2018,2019,2020,2021,2022,2023,2024 |
| 22 10A7 | FORESTER_FUEL_T | Fuel temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 10AB | FORESTER_RADIATOR_FAN | Radiator fan control | ECU | percent | 0 | 8 |  |  |  |  |
| 22 10AC | FORESTER_PRIMARY_BOOST_CTRL | Primary boost control | Engine | percent | 0 | 8 | 20 | 51 |  |  |
| 22 10AE | FORESTER_CPC_VALVE_DUTY_CYCLE | Canister purge control valve duty cycle | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2015;only 2017,2019,2020,2021,2022,2023,2024 |
| 22 10B1 | FORESTER_EGR_STEPS | Exhaust gas recirculation steps | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2015;only 2017,2018,2019,2020,2021,2022,2023,2024 |
| 22 10B2 | FORESTER_ALTERNATOR_DUTY | Alternator duty | ECU | percent | 0 | 8 |  |  |  | from 2027;to 2015;only 2017,2019,2020,2021,2022,2023,2024 |
| 22 10B3 | FORESTER_FUEL_PUMP_DUTY | Fuel pump duty | Fuel | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10B4 | FORESTER_INTAKE_VVT_ADVANCE_RIGHT | Intake VVT advance angle right | ECU | degrees | 0 | 8 |  |  | -50 | from 2027;to 2015;only 2017,2019,2020,2021,2022,2023,2024 |
| 22 10B5 | FORESTER_INTAKE_VVT_ADVANCE_LEFT | Intake VVT advance angle left | ECU | degrees | 0 | 8 |  |  | -50 | from 2027;to 2015;only 2017,2019,2020,2021,2022,2024 |
| 22 10B6 | FORESTER_OCV_DUTY_RIGHT | Oil control valve duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2015;only 2017,2019,2020,2021,2022,2024 |
| 22 10B7 | FORESTER_OCV_DUTY_LEFT | Oil control valve duty left | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2015;only 2017,2019,2020,2021,2022,2023,2024 |
| 22 10BE | FORESTER_A_F_SENSOR_1 | A/F sensor #1 | ECU | scalar | 0 | 8 | 1.99 | 255 |  | from 2027;to 2015;only 2017,2019,2020,2021,2022,2023,2024 |
| 22 10D2 | FORESTER_EWG_VALVE_POSITION_SENSOR_LEARNING_CLOSED | Electric waste gate valve position sensor learning value at fully-closed position | Engine | millimeters | 0 | 8 | 39.8 | 255 | -10 |  |
| 22 10D3 | FORESTER_EWG_VALVE_REQUEST_POSITION | Electric waste gate valve request position value | ECU | millimeters | 0 | 16 | 40 | 65535 | -10 |  |
| 22 10D4 | FORESTER_EWG_VALVE_ACTUAL_POSITION | Electric waste gate valve actual position value | ECU | millimeters | 0 | 16 | 40 | 65535 | -10 |  |
| 22 10DE | FORESTER_THROTTLE_MOTOR_DUTY | Throttle motor duty | ECU | percent | 0 | 8 | 0.784 |  | -100 | from 2027;to 2015;only 2017,2019,2020,2021,2022,2023,2024 |
| 22 10E3 | FORESTER_CRUISE_VSS_T | Cruise speed, set | Cruise control | kilometersPerHour | 0 | 8 |  |  |  | from 2027;to 2015;only 2017,2020,2021,2022,2023,2024 |
| 22 10E5 | FORESTER_ODO_7A2_10E5 | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2027;to 2015;only 2017,2018,2019,2020,2021,2022,2023,2024 |
| 22 10E6 | FORESTER_FUEL_TANK_AIR_PRESSURE | Fuel tank air pressure | Fuel | unknown | 0 | 16 |  | 100 |  |  |
| 22 10E8 | FORESTER_OSV_DUTY_RIGHT | Oil supply value, duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2026;to 2024 |
| 22 10E9 | FORESTER_OSV_DUTY_LEFT | Oil supply value, duty left | ECU | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10EE | FORESTER_EXHAUST_OCV_DUTY_RIGHT | Exhaust OCV duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2024 |
| 22 10EF | FORESTER_EXHAUST_OCV_DUTY_LEFT | Exhaust OCV duty left | ECU | percent | 0 | 8 | 100 | 255 |  | from 2027;to 2024 |
| 22 110B | FORESTER_ROUGHNESS_MONITOR_1 | Roughness monitor #1 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2022;only 2024 |
| 22 110C | FORESTER_ROUGHNESS_MONITOR_2 | Roughness monitor #2 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2024 |
| 22 110D | FORESTER_ROUGHNESS_MONITOR_3 | Roughness monitor #3 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2015;only 2017,2018,2019,2020,2021,2022,2023,2024 |
| 22 110E | FORESTER_ROUGHNESS_MONITOR_4 | Roughness monitor #4 | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2015;only 2017,2019,2020,2021,2022,2023,2024 |
| 22 1116 | FORESTER_FINAL_INJECTION_AMOUNT_MM_ST | Final injection amount | ECU | scalar | 0 | 16 |  |  |  | from 2026;to 2024 |
| 22 1118 | FORESTER_TARGET_INTAKE_MANIFOLD_PRESSURE | Target intake manifold pressure | ECU | kilopascal | 0 | 8 |  |  |  | from 2026;to 2024 |
| 22 111B | FORESTER_EGR_TARGET_VALVE_OPENING_ANGLE | Exhaust gas recirculation target valve opening angle | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 111C | FORESTER_EGR_VALVE_OPENING_ANGLE | Exhaust gas recirculation valve opening angle | ECU | degrees | 0 | 8 |  |  | -50 |  |
| 22 111F | FORESTER_INLET_AIR_T_AFTER_AIR_FILTER | Inlet air temperature, after air filter | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 1121 | FORESTER_TARGET_ENGINE_SPEED | Target engine speed | Movement | rpm | 0 | 16 |  | 4 |  | from 2027;to 2015;only 2017,2018,2019,2020,2021,2022,2024 |
| 22 112A | FORESTER_MILEAGE_AFTER_INJECTOR_LEARNING | Mileage after injector learning | ECU | kilometers | 0 | 16 | 5 |  |  |  |
| 22 112B | FORESTER_MILEAGE_AFTER_INJECTOR_REPLACEMENT | Mileage after injector replacement | ECU | kilometers | 0 | 16 | 5 |  |  |  |
| 22 112C | FORESTER_INTERIOR_HEATER | Interior heater | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 112D | FORESTER_QUANTITY_CORRECTION_1 | Quantity correction cylinder #1 | ECU | milliseconds | 0 | 8 |  |  |  | from 2026;to 2024 |
| 22 112E | FORESTER_QUANTITY_CORRECTION_2 | Quantity correction cylinder #2 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 112F | FORESTER_QUANTITY_CORRECTION_3 | Quantity correction cylinder #3 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1130 | FORESTER_QUANTITY_CORRECTION_4 | Quantity correction cylinder #4 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 114A | FORESTER_PRESSURE_DIFFERENCE_BETWEEN_DPF_INLET_AND_OUTLET | Pressure difference between DPF inlet and outlet | ECU | kilopascal | 0 | 8 |  |  |  |  |
| 22 114B | FORESTER_ESTIMATED_CATALYST_T | Estimated catalyst temperature | Engine | celsius | 0 | 8 | 5 |  | -40 |  |
| 22 114C | FORESTER_ESTIMATED_DPF_T | Estimated DPF temperature | Engine | celsius | 0 | 8 | 5 |  | -40 |  |
| 22 114D | FORESTER_SOOT_ACCUMULATION_RATIO | Soot accumulation ratio | ECU | percent | 0 | 8 |  |  |  |  |
| 22 114E | FORESTER_OIL_DILUTION_RATIO | Oil dilution ratio | ECU | percent | 0 | 8 |  |  |  |  |
| 22 1156 | FORESTER_RUNNING_DISTANCE_SINCE_LAST_DPF_REGENERATION | Running distance since last DPF regeneration | Trips | kilometers | 0 | 16 |  |  |  |  |
| 22 1157 | FORESTER_DPF_REGENERATION_COUNT | Diesel particulate filter regeneration count | ECU | scalar | 0 | 16 |  |  |  |  |
| 22 1158 | FORESTER_MQI_FLV_1_1 | Micro-quantity-injection final learning value #1 cylinder #1 | ECU | milliseconds | 0 | 8 |  |  |  | from 2026;to 2024 |
| 22 1158 | FORESTER_MQI_FLV_2_1 | Micro-quantity-injection final learning value #2 cylinder #1 | ECU | milliseconds | 8 | 8 |  |  |  | from 2026;to 2024 |
| 22 1158 | FORESTER_MQI_FLV_3_1 | Micro-quantity-injection final learning value #3 cylinder #1 | ECU | milliseconds | 16 | 8 |  |  |  | from 2026;to 2024 |
| 22 1158 | FORESTER_MQI_FLV_4_1 | Micro-quantity-injection final learning value #4 cylinder #1 | ECU | milliseconds | 24 | 8 |  |  |  | from 2026;to 2024 |
| 22 1158 | FORESTER_MQI_FLV_5_1 | Micro-quantity-injection final learning value #5 cylinder #1 | ECU | milliseconds | 32 | 8 |  |  |  | from 2026;to 2024 |
| 22 1159 | FORESTER_MQI_FLV_1_2 | Micro-quantity-injection final learning value #1 cylinder #2 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1159 | FORESTER_MQI_FLV_2_2 | Micro-quantity-injection final learning value #2 cylinder #2 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 1159 | FORESTER_MQI_FLV_3_2 | Micro-quantity-injection final learning value #3 cylinder #2 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 1159 | FORESTER_MQI_FLV_4_2 | Micro-quantity-injection final learning value #4 cylinder #2 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 1159 | FORESTER_MQI_FLV_5_2 | Micro-quantity-injection final learning value #5 cylinder #2 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 115A | FORESTER_MQI_FLV_1_3 | Micro-quantity-injection final learning value #1 cylinder #3 | ECU | milliseconds | 0 | 8 |  |  |  | from 2026;to 2024 |
| 22 115A | FORESTER_MQI_FLV_2_3 | Micro-quantity-injection final learning value #2 cylinder #3 | ECU | milliseconds | 8 | 8 |  |  |  | from 2026;to 2024 |
| 22 115A | FORESTER_MQI_FLV_3_3 | Micro-quantity-injection final learning value #3 cylinder #3 | ECU | milliseconds | 16 | 8 |  |  |  | from 2026;to 2024 |
| 22 115A | FORESTER_MQI_FLV_4_3 | Micro-quantity-injection final learning value #4 cylinder #3 | ECU | milliseconds | 24 | 8 |  |  |  | from 2026;to 2024 |
| 22 115A | FORESTER_MQI_FLV_5_3 | Micro-quantity-injection final learning value #5 cylinder #3 | ECU | milliseconds | 32 | 8 |  |  |  | from 2026;to 2024 |
| 22 115B | FORESTER_MQI_FLV_1_4 | Micro-quantity-injection final learning value #1 cylinder #4 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 115B | FORESTER_MQI_FLV_2_4 | Micro-quantity-injection final learning value #2 cylinder #4 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 115B | FORESTER_MQI_FLV_3_4 | Micro-quantity-injection final learning value #3 cylinder #4 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 115B | FORESTER_MQI_FLV_4_4 | Micro-quantity-injection final learning value #4 cylinder #4 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 115B | FORESTER_MQI_FLV_5_4 | Micro-quantity-injection final learning value #5 cylinder #4 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 1161 | FORESTER_INDIVIDUAL_PUMP_DIFFERENCE_LEARNING_VALUE | Individual pump difference learning value | ECU | milliamps | 0 | 16 |  |  |  |  |
| 22 1162 | FORESTER_FINAL_MAIN_INJECTION_PERIOD | Final main injection period | ECU | milliseconds | 0 | 16 |  | 1000 |  |  |
| 22 1189 | FORESTER_OIL_DILUTION_AMOUNT | Oil dilution amount | ECU | scalar | 0 | 8 |  | 200 |  |  |
| 22 11A1 | FORESTER_DPF_REGEN_CNT | Diesel particulate filter regeneration attempts | Engine | scalar | 0 | 16 |  |  |  |  |
| 22 11D0 | FORESTER_KNOCKING_SIGNAL | Knocking signal | Control | degrees | 0 | 8 |  |  |  | from 2027;to 2024 |
| 22 122F | FORESTER_CLUTCH_SWITCH | Clutch switch | Control | scalar | 0 | 8 |  |  |  |  |
| 22 1230 | FORESTER_STOP_LIGHT_SWITCH | Stop light switch | Lights | scalar | 0 | 8 |  |  |  | from 2017;to 2015 |
| 22 1231 | FORESTER_CC_SET_COAST_SWITCH | Cruise control set/coast switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2026;to 2015;only 2017,2018,2019,2020,2021,2022,2023,2024 |
| 22 1232 | FORESTER_CC_RESUME_ACCELERATE_SWITCH | Cruise control resume/accelerate switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2019;to 2015;only 2017 |
| 22 1233 | FORESTER_BRAKE_SWITCH | Brake switch | Control | scalar | 0 | 8 |  |  |  | from 2027;to 2015;only 2017,2019,2020,2021,2022,2024 |
| 22 1234 | FORESTER_CC_MAIN_TOGGLE_SWITCH | Cruise control main toggle switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2024;to 2015;only 2017,2019,2020,2021,2022 |
| 22 124A | FORESTER_CC_CANCEL_SWITCH | Cruise control cancel switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2027;to 2015;only 2017,2019,2020,2021,2022,2023,2024 |
| 22 124C | FORESTER_OIL_LEVEL_SWITCH | Oil level switch | ECU | scalar | 0 | 8 |  |  |  | from 2027;to 2015;only 2017,2019,2020,2021,2022,2023,2024 |
| 22 124F | FORESTER_GLOW_RELAY_SWITCH | Glow relay switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 1251 | FORESTER_SUB_FUEL_PUMP_RELAY_SWITCH | Sub fuel pump relay switch | Fuel | scalar | 0 | 8 |  |  |  |  |
| 22 1254 | FORESTER_INJECTOR_LEARNING_SWITCH | Injector learning switch | ECU | scalar | 0 | 8 |  |  |  | from 2026;to 2024 |
| 22 125B | FORESTER_DPF_ACTIVE_REGENERATION_SWITCH | Diesel particulate filter active regeneration switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 129C | FORESTER_ENGINE_STARTING_TIME | Engine starting time | ECU | milliseconds | 0 | 16 | 10 |  |  |  |
| 22 1314 | FORESTER_MONITOR_1 | Cylinder monitor #1 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2017;only 2020,2021,2022,2024 |
| 22 1315 | FORESTER_MONITOR_2 | Cylinder monitor #2 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2017;only 2019,2020,2021,2022,2024 |
| 22 1316 | FORESTER_MONITOR_3 | Cylinder monitor #3 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2024 |
| 22 1317 | FORESTER_MONITOR_4 | Cylinder monitor #4 | ECU | rpm | 0 | 16 |  | 4 |  | from 2027;to 2017;only 2019,2020,2021,2022,2023,2024 |
| 22 1321 | FORESTER_BAT_TERMINAL_VOLTAGE | Battery terminal voltage | Battery | volts | 0 | 16 |  | 1000 |  | from 2027;to 2024 |
| 22 1322 | FORESTER_BAT_CHARGE_DISCHARGE_CURRENT | Battery charge/discharge current | Battery | amps | 0 | 32 | 10 | 10000 | -2000 | from 2027;to 2017;only 2019,2020,2021,2022,2023 |
| 22 1323 | FORESTER_ESTIMATED_BAT_T | Estimated battery temperature | Battery | celsius | 0 | 16 |  | 2 | -40 | from 2027;to 2017;only 2019,2020,2021,2022,2023,2024 |
| 22 1324 | FORESTER_REMAINING_BAT_CAPACITY | Remaining battery capacity | Battery | percent | 0 | 16 |  | 10 |  | from 2027;to 2024 |
| 22 307A | FORESTER_INLET_AIR_T | Inlet air temperature | Engine | fahrenheit | 0 | 8 | 1.8 |  | -40 |  |
## 7A3 -> 7AB (17 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 10C8 | FORESTER_LOCK_UP_DUTY_RATIO | Lock up duty ratio | ECU | percent | 0 | 8 |  | 2 |  | from 2027;to 2024 |
| 22 10C9 | FORESTER_TRANSFER_DUTY_RATIO | Transfer duty ratio | ECU | percent | 0 | 8 |  | 2 |  |  |
| 22 10CB | FORESTER_TURBINE_SPEED | Turbine speed | Movement | rpm | 0 | 8 | 32 |  |  | from 2027;to 2024 |
| 22 10D2 | FORESTER_CVT_T | Continuously variable transmission temperature | Engine | celsius | 0 | 8 |  |  | -50 | from 2027;to 2024 |
| 22 1138 | FORESTER_SECONDARY_PULLEY_SPEED | Secondary pulley speed | Movement | rpm | 0 | 16 |  |  |  | from 2027;to 2024 |
| 22 113A | FORESTER_ACTUAL_SECONDARY_PRESSURE | Actual secondary pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  | from 2027;to 2024 |
| 22 113B | FORESTER_SECONDARY_SET_CURRENT | Secondary set current | ECU | milliamps | 0 | 16 |  |  |  | from 2027;to 2024 |
| 22 113C | FORESTER_SECONDARY_ACTUAL_CURRENT | Secondary actual current | ECU | milliamps | 0 | 16 |  |  |  | from 2027;to 2024 |
| 22 113D | FORESTER_TARGET_GEAR_RATIO | Target gear ratio | Transmission | scalar | 0 | 8 | 256 | 65535 |  | from 2027;to 2024 |
| 22 113E | FORESTER_ACTUAL_GEAR_RATIO | Actual gear ratio | Transmission | scalar | 0 | 16 | 256 | 65535 |  | from 2027;to 2024 |
| 22 1141 | FORESTER_ACTUAL_PRIMARY_PRESSURE | Actual primary pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  | from 2027;to 2024 |
| 22 1146 | FORESTER_PRIMARY_PULLEY_SPEED | Primary pulley speed | Movement | rpm | 0 | 16 |  |  |  | from 2027;to 2024 |
| 22 1147 | FORESTER_FRONT_WHEEL_SPEED | Front wheel speed | Movement | rpm | 0 | 16 |  |  |  | from 2027;to 2024 |
| 22 12B1 | FORESTER_ACTUAL_LINE_PRESSURE | Actual line pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  | from 2027;to 2024 |
| 22 12B2 | FORESTER_LIN_SOLENOID_ACTUAL_CURRENT | Lin. solenoid actual current | ECU | milliamps | 0 | 16 |  |  |  | from 2027;to 2024 |
| 22 12B4 | FORESTER_AWD_SOLENOID_SET_CURRENT | All-wheel drive solenoid set current | ECU | milliamps | 0 | 16 |  |  |  | from 2027;to 2024 |
| 22 12B5 | FORESTER_AWD_SOLENOID_ACTUAL_CURRENT | All-wheel drive solenoid actual current | ECU | milliamps | 0 | 16 |  |  |  | from 2027;to 2024 |
## 7B0 -> 7B8 (5 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1024 | FORESTER_FR_VSS | Front right wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2027;to 2014;only 2017 |
| 22 1025 | FORESTER_FL_VSS | Front left wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2027;to 2014;only 2017 |
| 22 1026 | FORESTER_RR_VSS | Rear right wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2027;to 2014;only 2017 |
| 22 1027 | FORESTER_RL_VSS | Rear left wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2027;to 2014;only 2017 |
| 22 1029 | FORESTER_STEER_ANGLE | Steering wheel angle | Control | degrees | 0 | 16 |  |  |  | from 2027;to 2014;only 2017 |
## 7E0 -> 7E8 (42 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 01 | FORESTER_EOT | Engine oil temperature | Engine | celsius | 224 | 8 |  |  | -40 |  |
| 22 101E | FORESTER_TRIP_CNT | Trip counter | Engine | scalar | 0 | 16 |  |  |  | from 2023;to 2021 |
| 22 10A3 | FORESTER_FUEL_INJ_1_WIDTH | Fuel injection 1 pulse width | Fuel | milliseconds | 0 | 8 | 32 | 125 |  |  |
| 22 10AC | FORESTER_PRIMARY_BOOST_CTRL_7E0 | Primary boost control | Engine | percent | 0 | 8 | 20 | 51 |  |  |
| 22 10AF | FORESTER_TUMBLE_GEN_VLV_POS | Tumble generator valve position sensor right | Engine | volts | 0 | 8 |  | 50 |  | from 2023;to 2021 |
| 22 10B0 | FORESTER_TUMBLE_GEN_VLV_POS_SENS | Tumble generator valve position sensor left | Engine | volts | 0 | 8 |  | 50 |  | from 2023;to 2021 |
| 22 10E5 | FORESTER_ODO | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2026;to 2014;only 2017 |
| 22 10E7 | FORESTER_EOT_V2 | Engine oil temperature | Engine | celsius | 0 | 8 |  |  | -40 | from 2017;to 2015 |
| 22 10EC | FORESTER_EXH_VVT_RETARD_ANG | Exhaust VVT retard angle right | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;to 2021 |
| 22 10ED | FORESTER_EXH_VVT_RETARD_ANG_LEFT | Exhaust VVT retard angle left | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;to 2021 |
| 22 11BE | FORESTER_INT_VVT_CLEANING | Intake VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  | from 2023;to 2021 |
| 22 11BF | FORESTER_EXH_VVT_CLEANING | Exhaust VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  | from 2023;to 2021 |
| 22 122F | FORESTER_CLUTCH_PRESSED | Clutch pedal position | Control | percent | 0 | 8 |  | 2.55 |  |  |
| 22 1233 | FORESTER_BRAKE_PRESSED | Brake pedal position | Control | percent | 0 | 8 |  | 2.55 |  | from 2024;to 2015;only 2017,2019,2020,2021 |
| 22 1275 | FORESTER_THROTTLE_MOTOR_V | Throttle motor voltage | Battery | volts | 0 | 8 | 2 | 25 |  | from 2023;to 2021 |
| 22 1276 | FORESTER_SUB_THROTTLE_SENS | Sub throttle sensor | Engine | volts | 0 | 8 |  | 50 |  | from 2023;to 2021 |
| 22 1277 | FORESTER_MAIN_THROTTLE_SENS | Main throttle sensor | Engine | volts | 0 | 8 |  | 50 |  | from 2023;to 2021 |
| 22 1278 | FORESTER_SUB_ACCEL_SENS | Sub accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  | from 2023;to 2021 |
| 22 1279 | FORESTER_MAIN_ACCEL_SENS | Main accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  | from 2023;to 2021 |
| 22 1289 | FORESTER_IDLE_MAF | Idle mass air flow | Engine | gramsPerSecond | 0 | 16 |  | 100 |  | from 2023;to 2021 |
| 22 128A | FORESTER_IDLE_MAF_FEEDBACK | Idle mass air flow feedback correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2023;to 2021 |
| 22 128B | FORESTER_IDLE_SPD_CTRL | Idle speed control learning value | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2023;to 2021 |
| 22 128C | FORESTER_IDLE_AC_LOAD_CORR | Idle A/C load correction | Engine | gramsPerSecond | 0 | 8 |  | 100 |  | from 2023;to 2021 |
| 22 128D | FORESTER_ELEC_LOAD_FEEDBACK | Electric load feedback value | Engine | gramsPerSecond | 0 | 8 |  | 100 |  | from 2023;to 2021 |
| 22 128E | FORESTER_IDLE_DIRTY_THROTTLE | Idle dirty throttle correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2023;to 2021 |
| 22 128F | FORESTER_INT_VVT_ADVANCE_TGT | Intake VVT advance, target angle right | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;to 2021 |
| 22 1290 | FORESTER_INT_VVT_ADVANCE_TGT_ANG | Intake VVT advance, target angle left | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;to 2021 |
| 22 1291 | FORESTER_EXH_VVT_RETARD_TGT | Exhaust VVT retard, target angle right | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;to 2021 |
| 22 1292 | FORESTER_EXH_VVT_RETARD_TGT_ANG | Exhaust VVT retard, target angle left | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;to 2021 |
| 22 1295 | FORESTER_PURGE_DENSITY_LEARN | Purge density learn value | Engine | percent | 0 | 8 | 332 | 425 | -100 | from 2023;to 2021 |
| 22 1298 | FORESTER_TRANS_TURBINE_SPD | Transmission turbine speed | Movement | rpm | 0 | 16 |  |  |  | from 2023;to 2021 |
| 22 1299 | FORESTER_TRANS_LOCK_UP | Transmission lock-up | Engine | percent | 0 | 8 |  |  |  | from 2023;to 2021 |
| 22 12CE | FORESTER_AMBIENT_T_SENS_SIG | Ambient temperature for sensor signal | Engine | celsius | 0 | 8 |  | 2 | -40 | from 2023;to 2021 |
| 22 12D1 | FORESTER_AMBIENT_T_CTRL | Ambient temperature for control | Engine | celsius | 0 | 8 |  | 2 | -40 | from 2023;to 2021 |
| 22 1352 | FORESTER_SPLIT_RAT_FUEL_INJ_1 | Split ratio of fuel injection 1 | Fuel | percent | 0 | 8 | 20 | 51 |  | from 2023;to 2021 |
| 22 1353 | FORESTER_SPLIT_RAT_FUEL_INJ_2 | Split ratio of fuel injection 2 | Fuel | percent | 0 | 8 | 20 | 51 |  | from 2023;to 2021 |
| 22 1354 | FORESTER_SPLIT_RAT_FUEL_INJ_3 | Split ratio of fuel injection 3 | Fuel | percent | 0 | 8 | 20 | 51 |  | from 2023;to 2021 |
| 22 1355 | FORESTER_SPLIT_RAT_FUEL_INJ_4 | Split ratio of fuel injection 4 | Fuel | percent | 0 | 8 | 20 | 51 |  | from 2023;to 2021 |
| 22 1357 | FORESTER_DIRECT_FUEL_INJ_TIME_1 | Direct fuel injection time 1 | Fuel | milliseconds | 0 | 16 |  | 250 |  | from 2023;to 2021 |
| 22 1358 | FORESTER_DIRECT_FUEL_INJ_TIME_2 | Direct fuel injection time 2 | Fuel | milliseconds | 0 | 16 |  | 250 |  | from 2023;to 2021 |
| 22 1359 | FORESTER_DIRECT_FUEL_INJ_TIME_3 | Direct fuel injection time 3 | Fuel | milliseconds | 0 | 16 |  | 250 |  | from 2023;to 2021 |
| 22 135A | FORESTER_DIRECT_FUEL_INJ_TIME_4 | Direct fuel injection time 4 | Fuel | milliseconds | 0 | 16 |  | 250 |  | from 2023;to 2021 |
## 7E6 -> 7EE (14 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1052 | FORESTER_DRIVEMOTOR_TORQUE_OUTPUT_ACTUAL | Drive motor torque output actual | ECU | newtonMeters | 0 | 16 | 10 | 100 |  | from 2025;to 2023 |
| 22 1055 | FORESTER_DRIVEMOTOR_OUTPUT_POWER | Drive motor output power | ECU | watts | 0 | 16 |  |  |  | from 2025;to 2023 |
| 22 1057 | FORESTER_DRIVEMOTOR_TORQUE_TARGET | Drive motor torque target | ECU | newtonMeters | 0 | 16 | 10 | 100 |  | from 2025;to 2023 |
| 22 1058 | FORESTER_DRIVEMOTOR_SPEED | Drive motor speed | Movement | rpm | 0 | 16 |  |  |  | from 2025;to 2023 |
| 22 1059 | FORESTER_DRIVEMOTOR_SPEED_TARGET | Drive motor speed target | Movement | rpm | 0 | 16 |  |  |  | from 2025;to 2023 |
| 22 105D | FORESTER_DRIVEMOTOR_TORQUE_UPPER_LIMIT | Drive motor torque upper limit | ECU | newtonMeters | 0 | 8 |  |  |  | from 2025;to 2023 |
| 22 105E | FORESTER_DRIVEMOTOR_TORQUE_LOWER_LIMIT | Drive motor torque lower limit | ECU | newtonMeters | 0 | 8 |  |  |  | from 2025;to 2023 |
| 22 1063 | FORESTER_DRIVEMOTOR_INVERTER_INPUT_HV_SENSOR | Drive motor inverter input HV sensor | ECU | volts | 0 | 16 | 2500 | 10000 |  | from 2025;to 2023 |
| 22 1065 | FORESTER_INVERTER_T_ESTIMATED | Inverter temperature estimated | Engine | celsius | 0 | 8 |  |  | -50 | from 2025;to 2023 |
| 22 1066 | FORESTER_DRIVEMOTOR_INVERTER_T_A | Drive motor inverter temperature a | Engine | celsius | 0 | 8 |  |  | -50 | from 2025;to 2023 |
| 22 1067 | FORESTER_DRIVEMOTOR_INVERTER_T_B | Drive motor inverter temperature b | Engine | celsius | 0 | 8 |  |  | -50 | from 2025;to 2023 |
| 22 1068 | FORESTER_DRIVEMOTOR_INVERTER_T_C | Drive motor inverter temperature c | Engine | celsius | 0 | 8 |  |  | -50 | from 2025;to 2023 |
| 22 106D | FORESTER_DRIVEMOTOR_T_A | Drive motor temperature a | Engine | celsius | 0 | 8 |  |  | -55 | from 2025;to 2023 |
| 22 106E | FORESTER_DRIVEMOTOR_T_B | Drive motor temperature b | Engine | celsius | 0 | 8 |  |  | -55 | from 2025;to 2023 |
## 7E7 -> 7EF (12 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1037 | FORESTER_12V_AUX_BAT_VOLTAGE | 12V aux battery voltage | Battery | volts | 0 | 8 | 25.5 | 255 |  | from 2025;to 2023 |
| 22 1039 | FORESTER_12V_ENGINE_RESTART_BAT_VOLTAGE | 12V engine restart battery voltage | Battery | volts | 0 | 8 | 25.5 | 255 |  | from 2025;to 2023 |
| 22 1077 | FORESTER_12V_ENGINE_RESTART_BAT_SOC | 12V engine restart battery soc | Battery | percent | 0 | 8 | 127.5 | 255 |  | from 2025;to 2023 |
| 22 1079 | FORESTER_12V_ENGINE_RESTART_BAT_T | 12V engine restart battery temperature | Battery | celsius | 0 | 8 |  |  | -40 | from 2025;to 2023 |
| 22 2006 | FORESTER_ENGINE_TORQUE_TARGET | Engine torque target | ECU | newtonMeters | 0 | 16 |  | 10 | -1000 | from 2026;to 2023 |
| 22 2012 | FORESTER_12V_CURRENT | 12V engine restart battery current | Battery | amps | 0 | 16 |  | 10 | -2000 | from 2025;to 2023 |
| 22 2014 | FORESTER_12V_SOC_CONTROL | 12V engine restart battery soc control | Battery | percent | 0 | 8 | 127.5 | 255 |  | from 2025;to 2023 |
| 22 2034 | FORESTER_ELECTRIC_OIL_PUMP_SPEED | Electric oil pump speed | Movement | rpm | 0 | 16 |  |  |  | from 2025;to 2023 |
| 22 2035 | FORESTER_ELECTRIC_OIL_PUMP_CURRENT | Electric oil pump current | ECU | amps | 0 | 8 |  | 16 |  | from 2025;to 2023 |
| 22 2061 | FORESTER_ENGINE_TORQUE_UPPER_ECM | Engine torque upper | ECU | newtonMeters | 0 | 8 | 408 | 255 |  | from 2025;to 2023 |
| 22 2062 | FORESTER_ENGINE_TORQUE_ACTUAL | Engine torque actual | ECU | newtonMeters | 0 | 16 |  | 10 | -1000 | from 2025;to 2023 |
| 22 20E2 | FORESTER_12V_AUX_BAT_T | 12V aux battery temperature | Battery | celsius | 0 | 8 |  | 2 | -40 | from 2025;to 2023 |

## ECUs of the source

- 753: tpms
- 7A2: engine
- 7E0: engine
- 7E6: motor
- 7E7: hybridControl
