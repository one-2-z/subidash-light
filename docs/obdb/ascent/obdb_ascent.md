# OBDb: ascent signal set

Source: OBDb (Open Basic Diagnostics database), https://github.com/OBDb, the OBDb/Subaru-Legacy repository. Data by OBDb volunteers, licensed CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). Derived here: converted to tables, nothing added. Share alike with attribution.

Repository: https://github.com/OBDb/Subaru-Ascent, commit 63ed3f8c98d863a976fb078d07809bc9a878dfb0. Value = (raw * mul / div) + add; raw is `bits` bits at bit `bix` of the answer to `mode pid` sent to `tx`, answered from `rx`.

## 753 -> 75B (8 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1022 | ASCENT_TP_FL | Front left tire pressure | Tires | psi | 0 | 8 |  | 5 |  | from 2026;only 2022 |
| 22 1022 | ASCENT_TP_FR | Front right tire pressure | Tires | psi | 8 | 8 |  | 5 |  | from 2026;only 2022 |
| 22 1022 | ASCENT_TP_RR | Rear right tire pressure | Tires | psi | 16 | 8 |  | 5 |  | from 2026;only 2022 |
| 22 1022 | ASCENT_TP_RL | Rear left tire pressure | Tires | psi | 24 | 8 |  | 5 |  | from 2026;only 2022 |
| 22 1028 | ASCENT_TID1 | Tire 1 id | Tires | scalar | 0 | 24 |  |  |  | from 2026;only 2022 |
| 22 1028 | ASCENT_TID2 | Tire 2 id | Tires | scalar | 24 | 24 |  |  |  | from 2026;only 2022 |
| 22 1028 | ASCENT_TID3 | Tire 3 id | Tires | scalar | 48 | 24 |  |  |  | from 2026;only 2022 |
| 22 1028 | ASCENT_TID4 | Tire 4 id | Tires | scalar | 72 | 24 |  |  |  | from 2026;only 2022 |
## 7A2 -> 7A8 (3 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 10A6 | ASCENT_ACC_POS | Accelerator pedal position | Control | percent | 0 | 8 | 100 | 255 |  | from 2026;only 2021,2022 |
| 22 1135 | ASCENT_12V_C | 12V battery current | Battery | milliamps | 0 | 8 |  |  | -128 | from 2026;to 2019;only 2021,2022 |
| 22 1136 | ASCENT_12V_T | 12V battery temperature | Battery | celsius | 0 | 8 |  |  | -40 | from 2026;only 2021,2022 |
## 7A2 -> 7AA (96 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 0005 | ASCENT_ECT | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 0023 | ASCENT_FRP | Fuel rail pressure | Fuel | kilopascal | 0 | 16 |  |  |  |  |
| 22 003C | ASCENT_EGT_AT_CATALYST_INLET | Exhaust gas temperature, catalyst inlet | Engine | celsius | 0 | 16 |  |  |  |  |
| 22 10A1 | ASCENT_MAF_VOLTAGE | Mass airflow sensor voltage | Battery | volts | 0 | 8 |  | 50 |  | from 2026;to 2019;only 2021,2022 |
| 22 10A4 | ASCENT_FUEL_INJECTOR_2_PULSE_WIDTH | Fuel injector #2 pulse width | Fuel | milliseconds | 0 | 8 |  | 3.90625 |  |  |
| 22 10A5 | ASCENT_ODO_7A2_10A5 | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2021;to 2019 |
| 22 10A7 | ASCENT_FUEL_T | Fuel temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 10AB | ASCENT_RADIATOR_FAN | Radiator fan control | ECU | percent | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 10AC | ASCENT_PRIMARY_BOOST_CTRL | Primary boost control | Engine | percent | 0 | 8 | 20 | 51 |  |  |
| 22 10AE | ASCENT_CPC_VALVE_DUTY_CYCLE | Canister purge control valve duty cycle | ECU | percent | 0 | 8 | 100 | 255 |  | from 2026;to 2019;only 2021,2022 |
| 22 10B1 | ASCENT_EGR_STEPS | Exhaust gas recirculation steps | ECU | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 10B2 | ASCENT_ALTERNATOR_DUTY | Alternator duty | ECU | percent | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 10B3 | ASCENT_FUEL_PUMP_DUTY | Fuel pump duty | Fuel | percent | 0 | 8 | 100 | 255 |  | from 2026;to 2019;only 2021,2022 |
| 22 10B4 | ASCENT_INTAKE_VVT_ADVANCE_RIGHT | Intake VVT advance angle right | ECU | degrees | 0 | 8 |  |  | -50 | from 2026;to 2019;only 2021,2022 |
| 22 10B5 | ASCENT_INTAKE_VVT_ADVANCE_LEFT | Intake VVT advance angle left | ECU | degrees | 0 | 8 |  |  | -50 | from 2026;to 2019;only 2021,2022 |
| 22 10B6 | ASCENT_OCV_DUTY_RIGHT | Oil control valve duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2026;to 2019;only 2021,2022 |
| 22 10B7 | ASCENT_OCV_DUTY_LEFT | Oil control valve duty left | ECU | percent | 0 | 8 | 100 | 255 |  | from 2026;to 2019;only 2021,2022 |
| 22 10BE | ASCENT_A_F_SENSOR_1 | A/F sensor #1 | ECU | scalar | 0 | 8 | 1.99 | 255 |  | from 2026;to 2019;only 2021,2022 |
| 22 10D2 | ASCENT_EWG_VALVE_POSITION_SENSOR_LEARNING_CLOSED | Electric waste gate valve position sensor learning value at fully-closed position | Engine | millimeters | 0 | 8 | 39.8 | 255 | -10 | from 2026;to 2019;only 2021,2022 |
| 22 10D3 | ASCENT_EWG_VALVE_REQUEST_POSITION | Electric waste gate valve request position value | ECU | millimeters | 0 | 16 | 40 | 65535 | -10 | from 2026;to 2019;only 2021,2022 |
| 22 10D4 | ASCENT_EWG_VALVE_ACTUAL_POSITION | Electric waste gate valve actual position value | ECU | millimeters | 0 | 16 | 40 | 65535 | -10 | from 2026;to 2019;only 2021,2022 |
| 22 10DE | ASCENT_THROTTLE_MOTOR_DUTY | Throttle motor duty | ECU | percent | 0 | 8 | 0.784 |  | -100 | from 2026;to 2019;only 2021,2022 |
| 22 10E3 | ASCENT_CRUISE_VSS_T | Cruise speed, set | Cruise control | kilometersPerHour | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 10E5 | ASCENT_ODO_7A2_10E5 | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2026;to 2019;only 2021,2022 |
| 22 10E6 | ASCENT_FUEL_TANK_AIR_PRESSURE | Fuel tank air pressure | Fuel | unknown | 0 | 16 |  | 100 |  | from 2026;to 2019;only 2021,2022 |
| 22 10E8 | ASCENT_OSV_DUTY_RIGHT | Oil supply value, duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2026;to 2019;only 2021,2022 |
| 22 10E9 | ASCENT_OSV_DUTY_LEFT | Oil supply value, duty left | ECU | percent | 0 | 8 | 100 | 255 |  | from 2026;to 2019;only 2021,2022 |
| 22 10EE | ASCENT_EXHAUST_OCV_DUTY_RIGHT | Exhaust OCV duty right | ECU | percent | 0 | 8 | 100 | 255 |  | from 2026;to 2019;only 2021,2022 |
| 22 10EF | ASCENT_EXHAUST_OCV_DUTY_LEFT | Exhaust OCV duty left | ECU | percent | 0 | 8 | 100 | 255 |  | from 2026;to 2019;only 2021,2022 |
| 22 110B | ASCENT_ROUGHNESS_MONITOR_1 | Roughness monitor #1 | ECU | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 110C | ASCENT_ROUGHNESS_MONITOR_2 | Roughness monitor #2 | ECU | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 110D | ASCENT_ROUGHNESS_MONITOR_3 | Roughness monitor #3 | ECU | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 110E | ASCENT_ROUGHNESS_MONITOR_4 | Roughness monitor #4 | ECU | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 1116 | ASCENT_FINAL_INJECTION_AMOUNT_MM_ST | Final injection amount | ECU | scalar | 0 | 16 |  |  |  |  |
| 22 1118 | ASCENT_TARGET_INTAKE_MANIFOLD_PRESSURE | Target intake manifold pressure | ECU | kilopascal | 0 | 8 |  |  |  | from 2021;to 2019 |
| 22 111B | ASCENT_EGR_TARGET_VALVE_OPENING_ANGLE | Exhaust gas recirculation target valve opening angle | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 111C | ASCENT_EGR_VALVE_OPENING_ANGLE | Exhaust gas recirculation valve opening angle | ECU | degrees | 0 | 8 |  |  | -50 |  |
| 22 111F | ASCENT_INLET_AIR_T_AFTER_AIR_FILTER | Inlet air temperature, after air filter | Engine | celsius | 0 | 8 |  |  | -40 | from 2021;to 2019 |
| 22 1121 | ASCENT_TARGET_ENGINE_SPEED | Target engine speed | Movement | rpm | 0 | 16 |  | 4 |  | from 2026;to 2019;only 2021,2022 |
| 22 112A | ASCENT_MILEAGE_AFTER_INJECTOR_LEARNING | Mileage after injector learning | ECU | kilometers | 0 | 16 | 5 |  |  |  |
| 22 112B | ASCENT_MILEAGE_AFTER_INJECTOR_REPLACEMENT | Mileage after injector replacement | ECU | kilometers | 0 | 16 | 5 |  |  |  |
| 22 112C | ASCENT_INTERIOR_HEATER | Interior heater | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 112D | ASCENT_QUANTITY_CORRECTION_1 | Quantity correction cylinder #1 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 112E | ASCENT_QUANTITY_CORRECTION_2 | Quantity correction cylinder #2 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 112F | ASCENT_QUANTITY_CORRECTION_3 | Quantity correction cylinder #3 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1130 | ASCENT_QUANTITY_CORRECTION_4 | Quantity correction cylinder #4 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1149 | ASCENT_CUM_ASH_RAT | Cumulative ash ratio | Engine | percent | 0 | 8 |  |  |  |  |
| 22 114B | ASCENT_ESTIMATED_CATALYST_T | Estimated catalyst temperature | Engine | celsius | 0 | 8 | 5 |  | -40 |  |
| 22 114E | ASCENT_OIL_DILUTION_RATIO | Oil dilution ratio | ECU | percent | 0 | 8 |  |  |  |  |
| 22 1155 | ASCENT_ESTIMATED_DIST_OIL | Estimated distance to oil change | Trips | kilometers | 0 | 8 | 100 |  |  |  |
| 22 1158 | ASCENT_MQI_FLV_1_1 | Micro-quantity-injection final learning value #1 cylinder #1 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1158 | ASCENT_MQI_FLV_2_1 | Micro-quantity-injection final learning value #2 cylinder #1 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 1158 | ASCENT_MQI_FLV_3_1 | Micro-quantity-injection final learning value #3 cylinder #1 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 1158 | ASCENT_MQI_FLV_4_1 | Micro-quantity-injection final learning value #4 cylinder #1 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 1158 | ASCENT_MQI_FLV_5_1 | Micro-quantity-injection final learning value #5 cylinder #1 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 1159 | ASCENT_MQI_FLV_1_2 | Micro-quantity-injection final learning value #1 cylinder #2 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1159 | ASCENT_MQI_FLV_2_2 | Micro-quantity-injection final learning value #2 cylinder #2 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 1159 | ASCENT_MQI_FLV_3_2 | Micro-quantity-injection final learning value #3 cylinder #2 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 1159 | ASCENT_MQI_FLV_4_2 | Micro-quantity-injection final learning value #4 cylinder #2 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 1159 | ASCENT_MQI_FLV_5_2 | Micro-quantity-injection final learning value #5 cylinder #2 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 115A | ASCENT_MQI_FLV_1_3 | Micro-quantity-injection final learning value #1 cylinder #3 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 115A | ASCENT_MQI_FLV_2_3 | Micro-quantity-injection final learning value #2 cylinder #3 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 115A | ASCENT_MQI_FLV_3_3 | Micro-quantity-injection final learning value #3 cylinder #3 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 115A | ASCENT_MQI_FLV_4_3 | Micro-quantity-injection final learning value #4 cylinder #3 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 115A | ASCENT_MQI_FLV_5_3 | Micro-quantity-injection final learning value #5 cylinder #3 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 115B | ASCENT_MQI_FLV_1_4 | Micro-quantity-injection final learning value #1 cylinder #4 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 115B | ASCENT_MQI_FLV_2_4 | Micro-quantity-injection final learning value #2 cylinder #4 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 115B | ASCENT_MQI_FLV_3_4 | Micro-quantity-injection final learning value #3 cylinder #4 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 115B | ASCENT_MQI_FLV_4_4 | Micro-quantity-injection final learning value #4 cylinder #4 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 115B | ASCENT_MQI_FLV_5_4 | Micro-quantity-injection final learning value #5 cylinder #4 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 1161 | ASCENT_INDIVIDUAL_PUMP_DIFFERENCE_LEARNING_VALUE | Individual pump difference learning value | ECU | milliamps | 0 | 16 |  |  |  |  |
| 22 1162 | ASCENT_FINAL_MAIN_INJECTION_PERIOD | Final main injection period | ECU | milliseconds | 0 | 16 |  | 1000 |  |  |
| 22 1189 | ASCENT_OIL_DILUTION_AMOUNT | Oil dilution amount | ECU | scalar | 0 | 8 |  | 200 |  |  |
| 22 11D0 | ASCENT_KNOCKING_SIGNAL | Knocking signal | Control | degrees | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 122F | ASCENT_CLUTCH_SWITCH | Clutch switch | Control | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 1230 | ASCENT_STOP_LIGHT_SWITCH | Stop light switch | Lights | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 1231 | ASCENT_CC_SET_COAST_SWITCH | Cruise control set/coast switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 1232 | ASCENT_CC_RESUME_ACCELERATE_SWITCH | Cruise control resume/accelerate switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 1233 | ASCENT_BRAKE_SWITCH | Brake switch | Control | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 1234 | ASCENT_CC_MAIN_TOGGLE_SWITCH | Cruise control main toggle switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 124A | ASCENT_CC_CANCEL_SWITCH | Cruise control cancel switch | Cruise control | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 124C | ASCENT_OIL_LEVEL_SWITCH | Oil level switch | ECU | scalar | 0 | 8 |  |  |  | from 2026;to 2019;only 2021,2022 |
| 22 124F | ASCENT_GLOW_RELAY_SWITCH | Glow relay switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 1251 | ASCENT_SUB_FUEL_PUMP_RELAY_SWITCH | Sub fuel pump relay switch | Fuel | scalar | 0 | 8 |  |  |  |  |
| 22 1254 | ASCENT_INJECTOR_LEARNING_SWITCH | Injector learning switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 129C | ASCENT_ENGINE_STARTING_TIME | Engine starting time | ECU | milliseconds | 0 | 16 | 10 |  |  | from 2026;to 2019;only 2021,2022 |
| 22 12ED | ASCENT_MAF_AVG | Mass air flow, average | Engine | gramsPerSecond | 0 | 16 |  | 100 |  | from 2026;to 2019;only 2021,2022 |
| 22 1314 | ASCENT_MONITOR_1 | Cylinder monitor #1 | ECU | rpm | 0 | 16 |  | 4 |  | from 2026;to 2019;only 2021,2022 |
| 22 1315 | ASCENT_MONITOR_2 | Cylinder monitor #2 | ECU | rpm | 0 | 16 |  | 4 |  | from 2026;to 2019;only 2021,2022 |
| 22 1316 | ASCENT_MONITOR_3 | Cylinder monitor #3 | ECU | rpm | 0 | 16 |  | 4 |  | from 2026;to 2019;only 2021,2022 |
| 22 1317 | ASCENT_MONITOR_4 | Cylinder monitor #4 | ECU | rpm | 0 | 16 |  | 4 |  | from 2026;to 2019;only 2021,2022 |
| 22 1321 | ASCENT_BAT_TERMINAL_VOLTAGE | Battery terminal voltage | Battery | volts | 0 | 16 |  | 1000 |  | from 2026;to 2019;only 2021,2022 |
| 22 1322 | ASCENT_BAT_CHARGE_DISCHARGE_CURRENT | Battery charge/discharge current | Battery | amps | 0 | 32 | 10 | 10000 | -2000 | from 2026;to 2019;only 2021,2022 |
| 22 1323 | ASCENT_ESTIMATED_BAT_T | Estimated battery temperature | Battery | celsius | 0 | 16 |  | 2 | -40 | from 2026;to 2019;only 2021,2022 |
| 22 1324 | ASCENT_REMAINING_BAT_CAPACITY | Remaining battery capacity | Battery | percent | 0 | 16 |  | 10 |  | from 2026;to 2019;only 2021,2022 |
| 22 307A | ASCENT_INLET_AIR_T | Inlet air temperature | Engine | fahrenheit | 0 | 8 | 1.8 |  | -40 |  |
## 7A3 -> 7AB (17 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 10C8 | ASCENT_LOCK_UP_DUTY_RATIO | Lock up duty ratio | ECU | percent | 0 | 8 |  | 2 |  | from 2026;to 2019;only 2021,2022 |
| 22 10C9 | ASCENT_TRANSFER_DUTY_RATIO | Transfer duty ratio | ECU | percent | 0 | 8 |  | 2 |  | from 2021;to 2019 |
| 22 10CB | ASCENT_TURBINE_SPEED | Turbine speed | Movement | rpm | 0 | 8 | 32 |  |  | from 2026;to 2019;only 2021,2022 |
| 22 10D2 | ASCENT_CVT_T | Continuously variable transmission temperature | Engine | celsius | 0 | 8 |  |  | -50 | from 2026;to 2019;only 2021,2022 |
| 22 1138 | ASCENT_SECONDARY_PULLEY_SPEED | Secondary pulley speed | Movement | rpm | 0 | 16 |  |  |  | from 2026;to 2022 |
| 22 113A | ASCENT_ACTUAL_SECONDARY_PRESSURE | Actual secondary pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  | from 2026;to 2022 |
| 22 113B | ASCENT_SECONDARY_SET_CURRENT | Secondary set current | ECU | milliamps | 0 | 16 |  |  |  | from 2026;to 2022 |
| 22 113C | ASCENT_SECONDARY_ACTUAL_CURRENT | Secondary actual current | ECU | milliamps | 0 | 16 |  |  |  | from 2026;to 2022 |
| 22 113D | ASCENT_TARGET_GEAR_RATIO | Target gear ratio | Transmission | scalar | 0 | 8 | 256 | 65535 |  | from 2026;to 2022 |
| 22 113E | ASCENT_ACTUAL_GEAR_RATIO | Actual gear ratio | Transmission | scalar | 0 | 16 | 256 | 65535 |  | from 2026;to 2022 |
| 22 1141 | ASCENT_ACTUAL_PRIMARY_PRESSURE | Actual primary pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  | from 2026;to 2022 |
| 22 1146 | ASCENT_PRIMARY_PULLEY_SPEED | Primary pulley speed | Movement | rpm | 0 | 16 |  |  |  | from 2026;to 2022 |
| 22 1147 | ASCENT_FRONT_WHEEL_SPEED | Front wheel speed | Movement | rpm | 0 | 16 |  |  |  | from 2026;to 2022 |
| 22 12B1 | ASCENT_ACTUAL_LINE_PRESSURE | Actual line pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  | from 2026;to 2022 |
| 22 12B2 | ASCENT_LIN_SOLENOID_ACTUAL_CURRENT | Lin. solenoid actual current | ECU | milliamps | 0 | 16 |  |  |  | from 2026;to 2022 |
| 22 12B4 | ASCENT_AWD_SOLENOID_SET_CURRENT | All-wheel drive solenoid set current | ECU | milliamps | 0 | 16 |  |  |  | from 2026;to 2022 |
| 22 12B5 | ASCENT_AWD_SOLENOID_ACTUAL_CURRENT | All-wheel drive solenoid actual current | ECU | milliamps | 0 | 16 |  |  |  | from 2026;to 2022 |
## 7B0 -> 7B8 (13 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 03 | ASCENT_TIRE_RL_SPD | Rear left wheel speed | Movement | kilometersPerHour | 0 | 8 | 256 | 200 |  |  |
| 21 03 | ASCENT_TIRE_FR_SPD | Front right wheel speed | Movement | kilometersPerHour | 8 | 8 | 256 | 200 |  |  |
| 21 03 | ASCENT_TIRE_FL_SPD | Front left wheel speed | Movement | kilometersPerHour | 16 | 8 | 256 | 200 |  |  |
| 21 03 | ASCENT_TIRE_RR_SPD | Rear right wheel speed | Movement | kilometersPerHour | 24 | 8 | 256 | 200 |  |  |
| 21 47 | ASCENT_LAT_G | Lateral g | Orientation | gravity | 0 | 8 |  | 50 |  |  |
| 21 47 | ASCENT_LNG_G | Longitudinal g | Orientation | gravity | 8 | 8 |  | 50 |  |  |
| 21 47 | ASCENT_YAW_RATE | Yaw rate | Orientation | degrees | 16 | 8 |  |  | -128 |  |
| 21 47 | ASCENT_STEER_ANGLE_7B0 | Steering wheel angle | Control | degrees | 24 | 16 |  | 10 | -3276.8 |  |
| 22 1024 | ASCENT_FR_VSS | Front right wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2026 |
| 22 1025 | ASCENT_FL_VSS | Front left wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2026 |
| 22 1026 | ASCENT_RR_VSS | Rear right wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2026 |
| 22 1027 | ASCENT_RL_VSS | Rear left wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  | from 2026 |
| 22 1029 | ASCENT_STEER_ANGLE | Steering wheel angle | Control | degrees | 0 | 16 |  |  |  | from 2026 |
## 7E0 -> 7E8 (50 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 01 | ASCENT_EOT | Engine oil temperature | Engine | celsius | 224 | 8 |  |  | -40 |  |
| 21 21 | ASCENT_CC_SPD | Cruise control speed | Cruise control | kilometersPerHour | 8 | 8 |  |  |  |  |
| 21 51 | ASCENT_PREV_TRIP_DST | Previous trip distance | Trips | kilometers | 40 | 16 |  | 100 |  |  |
| 21 51 | ASCENT_VVTOT | Variable valve timing oil temperature | Engine | celsius | 56 | 8 |  |  | -40 |  |
| 21 51 | ASCENT_EOT_7E0 | Engine oil temperature | Engine | celsius | 72 | 8 |  |  | -40 |  |
| 22 0005 | ASCENT_ECT_7E0 | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 002F | ASCENT_FLI | Fuel level | Fuel | percent | 0 | 8 | 100 | 255 |  |  |
| 22 101E | ASCENT_TRIP_CNT | Trip counter | Engine | scalar | 0 | 16 |  |  |  | from 2023;only 2020,2021 |
| 22 10A3 | ASCENT_FUEL_INJ_1_WIDTH | Fuel injection 1 pulse width | Fuel | milliseconds | 0 | 8 | 32 | 125 |  | from 2023;only 2020,2021 |
| 22 10AC | ASCENT_PRIMARY_BOOST_CTRL_7E0 | Primary boost control | Engine | percent | 0 | 8 | 20 | 51 |  | from 2023;only 2020,2021 |
| 22 10AF | ASCENT_TUMBLE_GEN_VLV_POS | Tumble generator valve position sensor right | Engine | volts | 0 | 8 |  | 50 |  | from 2023;only 2020,2021 |
| 22 10B0 | ASCENT_TUMBLE_GEN_VLV_POS_SENS | Tumble generator valve position sensor left | Engine | volts | 0 | 8 |  | 50 |  | from 2023;only 2020,2021 |
| 22 10E5 | ASCENT_ODO | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  | from 2023;only 2020 |
| 22 10E7 | ASCENT_EOT_V2 | Engine oil temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 10EC | ASCENT_EXH_VVT_RETARD_ANG | Exhaust VVT retard angle right | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;only 2020,2021 |
| 22 10ED | ASCENT_EXH_VVT_RETARD_ANG_LEFT | Exhaust VVT retard angle left | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;only 2020,2021 |
| 22 1149 | ASCENT_CUM_ASH_RAT_7E0 | Cumulative ash ratio | Engine | percent | 0 | 8 |  |  |  |  |
| 22 1155 | ASCENT_ESTIMATED_DIST_OIL_CHANGE | Estimated distance to oil change | Trips | kilometers | 0 | 8 | 100 |  |  |  |
| 22 11BE | ASCENT_INT_VVT_CLEANING | Intake VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  | from 2023;only 2020,2021 |
| 22 11BF | ASCENT_EXH_VVT_CLEANING | Exhaust VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  | from 2023;only 2020,2021 |
| 22 122F | ASCENT_CLUTCH_PRESSED | Clutch pedal position | Control | percent | 0 | 8 |  | 2.55 |  | from 2023;only 2021 |
| 22 1233 | ASCENT_BRAKE_PRESSED | Brake pedal position | Control | percent | 0 | 8 |  | 2.55 |  | from 2023;only 2021 |
| 22 1275 | ASCENT_THROTTLE_MOTOR_V | Throttle motor voltage | Battery | volts | 0 | 8 | 2 | 25 |  | from 2023;only 2020,2021 |
| 22 1276 | ASCENT_SUB_THROTTLE_SENS | Sub throttle sensor | Engine | volts | 0 | 8 |  | 50 |  | from 2023;only 2020,2021 |
| 22 1277 | ASCENT_MAIN_THROTTLE_SENS | Main throttle sensor | Engine | volts | 0 | 8 |  | 50 |  | from 2023;only 2020,2021 |
| 22 1278 | ASCENT_SUB_ACCEL_SENS | Sub accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  | from 2023;only 2020,2021 |
| 22 1279 | ASCENT_MAIN_ACCEL_SENS | Main accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  | from 2023;only 2020,2021 |
| 22 1289 | ASCENT_IDLE_MAF | Idle mass air flow | Engine | gramsPerSecond | 0 | 16 |  | 100 |  | from 2023;only 2021 |
| 22 128A | ASCENT_IDLE_MAF_FEEDBACK | Idle mass air flow feedback correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2023;only 2020,2021 |
| 22 128B | ASCENT_IDLE_SPD_CTRL | Idle speed control learning value | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2023;only 2020,2021 |
| 22 128C | ASCENT_IDLE_AC_LOAD_CORR | Idle A/C load correction | Engine | gramsPerSecond | 0 | 8 |  | 100 |  | from 2023;only 2020,2021 |
| 22 128D | ASCENT_ELEC_LOAD_FEEDBACK | Electric load feedback value | Engine | gramsPerSecond | 0 | 8 |  | 100 |  | from 2023;only 2020,2021 |
| 22 128E | ASCENT_IDLE_DIRTY_THROTTLE | Idle dirty throttle correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 | from 2023;only 2020,2021 |
| 22 128F | ASCENT_INT_VVT_ADVANCE_TGT | Intake VVT advance, target angle right | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;only 2020,2021 |
| 22 1290 | ASCENT_INT_VVT_ADVANCE_TGT_ANG | Intake VVT advance, target angle left | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;only 2020,2021 |
| 22 1291 | ASCENT_EXH_VVT_RETARD_TGT | Exhaust VVT retard, target angle right | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;only 2021 |
| 22 1292 | ASCENT_EXH_VVT_RETARD_TGT_ANG | Exhaust VVT retard, target angle left | Engine | degrees | 0 | 8 |  |  | -50 | from 2023;only 2020,2021 |
| 22 1295 | ASCENT_PURGE_DENSITY_LEARN | Purge density learn value | Engine | percent | 0 | 8 | 332 | 425 | -100 | from 2023;only 2020,2021 |
| 22 1298 | ASCENT_TRANS_TURBINE_SPD | Transmission turbine speed | Movement | rpm | 0 | 16 |  |  |  | from 2023;only 2020,2021 |
| 22 1299 | ASCENT_TRANS_LOCK_UP | Transmission lock-up | Engine | percent | 0 | 8 |  |  |  | from 2023;only 2020,2021 |
| 22 12CE | ASCENT_AMBIENT_T_SENS_SIG | Ambient temperature for sensor signal | Engine | celsius | 0 | 8 |  | 2 | -40 |  |
| 22 12D1 | ASCENT_AMBIENT_T_CTRL | Ambient temperature for control | Engine | celsius | 0 | 8 |  | 2 | -40 |  |
| 22 1352 | ASCENT_SPLIT_RAT_FUEL_INJ_1 | Split ratio of fuel injection 1 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1353 | ASCENT_SPLIT_RAT_FUEL_INJ_2 | Split ratio of fuel injection 2 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1354 | ASCENT_SPLIT_RAT_FUEL_INJ_3 | Split ratio of fuel injection 3 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1355 | ASCENT_SPLIT_RAT_FUEL_INJ_4 | Split ratio of fuel injection 4 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1357 | ASCENT_DIRECT_FUEL_INJ_TIME_1 | Direct fuel injection time 1 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 1358 | ASCENT_DIRECT_FUEL_INJ_TIME_2 | Direct fuel injection time 2 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 1359 | ASCENT_DIRECT_FUEL_INJ_TIME_3 | Direct fuel injection time 3 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 135A | ASCENT_DIRECT_FUEL_INJ_TIME_4 | Direct fuel injection time 4 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
## 7E1 -> 7E9 (4 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1045 | ASCENT_CVT_LOCKUP_DUTY | Torque converter lock-up duty | Transmission | percent | 0 | 8 |  | 2 |  |  |
| 22 1065 | ASCENT_AWD_TRANSFER_DUTY | All-wheel drive transfer clutch duty | Transmission | percent | 0 | 8 |  | 2 |  |  |
| 22 1067 | ASCENT_CVT_TURBINE_RPM | Turbine speed | Transmission | rpm | 0 | 8 | 32 |  |  |  |
| 22 11CB | ASCENT_TURBINE_REVOLUTION | Turbine revolution speed | Movement | rpm | 0 | 16 | 32 |  |  |  |
## 7E6 -> 7EE (14 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1052 | ASCENT_DRIVEMOTOR_TORQUE_OUTPUT_ACTUAL | Drive motor torque output actual | ECU | newtonMeters | 0 | 16 | 10 | 100 |  |  |
| 22 1055 | ASCENT_DRIVEMOTOR_OUTPUT_POWER | Drive motor output power | ECU | watts | 0 | 16 |  |  |  |  |
| 22 1057 | ASCENT_DRIVEMOTOR_TORQUE_TARGET | Drive motor torque target | ECU | newtonMeters | 0 | 16 | 10 | 100 |  |  |
| 22 1058 | ASCENT_DRIVEMOTOR_SPEED | Drive motor speed | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 1059 | ASCENT_DRIVEMOTOR_SPEED_TARGET | Drive motor speed target | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 105D | ASCENT_DRIVEMOTOR_TORQUE_UPPER_LIMIT | Drive motor torque upper limit | ECU | newtonMeters | 0 | 8 |  |  |  |  |
| 22 105E | ASCENT_DRIVEMOTOR_TORQUE_LOWER_LIMIT | Drive motor torque lower limit | ECU | newtonMeters | 0 | 8 |  |  |  |  |
| 22 1063 | ASCENT_DRIVEMOTOR_INVERTER_INPUT_HV_SENSOR | Drive motor inverter input HV sensor | ECU | volts | 0 | 16 | 2500 | 10000 |  | from 2021;to 2019 |
| 22 1065 | ASCENT_INVERTER_T_ESTIMATED | Inverter temperature estimated | Engine | celsius | 0 | 8 |  |  | -50 | from 2021;to 2019 |
| 22 1066 | ASCENT_DRIVEMOTOR_INVERTER_T_A | Drive motor inverter temperature a | Engine | celsius | 0 | 8 |  |  | -50 | from 2021;to 2019 |
| 22 1067 | ASCENT_DRIVEMOTOR_INVERTER_T_B | Drive motor inverter temperature b | Engine | celsius | 0 | 8 |  |  | -50 |  |
| 22 1068 | ASCENT_DRIVEMOTOR_INVERTER_T_C | Drive motor inverter temperature c | Engine | celsius | 0 | 8 |  |  | -50 |  |
| 22 106D | ASCENT_DRIVEMOTOR_T_A | Drive motor temperature a | Engine | celsius | 0 | 8 |  |  | -55 |  |
| 22 106E | ASCENT_DRIVEMOTOR_T_B | Drive motor temperature b | Engine | celsius | 0 | 8 |  |  | -55 |  |
## 7E7 -> 7EF (1 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 2006 | ASCENT_ENGINE_TORQUE_TARGET | Engine torque target | ECU | newtonMeters | 0 | 16 |  | 10 | -1000 | from 2021;to 2019 |

## ECUs of the source

- 7E0: engine
- 7E1: transmission
