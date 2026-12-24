# OBDb: _common signal set

Source: OBDb (Open Basic Diagnostics database), https://github.com/OBDb, the OBDb/Subaru-Legacy repository. Data by OBDb volunteers, licensed CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). Derived here: converted to tables, nothing added. Share alike with attribution.

Repository: https://github.com/OBDb/Subaru, commit bc49a4f9f2879b2d7078c928b9862b1066e9c701. Value = (raw * mul / div) + add; raw is `bits` bits at bit `bix` of the answer to `mode pid` sent to `tx`, answered from `rx`.

## 745 -> 74D (27 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 106E | SUBARU_HVAC_P_745 | Climate power, charging control | Climate | kilowatts | 0 | 8 |  | 20 |  |  |
| 22 10D1 | SUBARU_CTRL_MODE | Control system mode | Battery |  | 0 | 8 |  |  |  |  |
| 22 10D4 | SUBARU_CHG_P | Battery charging power | Battery | kilowatts | 0 | 16 |  | 100 | -327.68 |  |
| 22 1619 | SUBARU_AC_P_TGT | AC target power | Battery | kilowatts | 0 | 16 |  | 100 | -327.68 |  |
| 22 1619 | SUBARU_AC_A_LIMIT | AC current limit | Battery | amps | 24 | 16 |  | 100 | -327.68 |  |
| 22 1619 | SUBARU_CHGR_OP | Charger operation status | Battery |  | 16 | 8 |  |  |  |  |
| 22 161C | SUBARU_CHG_V_TYPE | Charger supply voltage type | Battery |  | 0 | 8 |  |  |  |  |
| 22 161D | SUBARU_CHG_IN_P | Charger input power | Battery | kilowatts | 0 | 16 |  | 200 |  |  |
| 22 161E | SUBARU_CHGR_OUT_P | Charger output power | Battery | kilowatts | 0 | 16 |  | 200 |  |  |
| 22 161E | SUBARU_CHGR_OUT_P_TGT | Charger output power, target | Battery | kilowatts | 16 | 16 |  | 200 |  |  |
| 22 1625 | SUBARU_CHG_LID | Charging lid open | Doors | noyes | 14 | 1 |  |  |  |  |
| 22 1665 | SUBARU_AC_P_USABLE | AC usable power | Battery | kilowatts | 0 | 8 |  | 100 |  |  |
| 22 1666 | SUBARU_HLC | DC high level communication state | Battery | scalar | 0 | 8 |  |  |  |  |
| 22 1667 | SUBARU_CHG_STOP_REQ | Charge stop request code | Battery | scalar | 0 | 8 |  |  |  |  |
| 22 1669 | SUBARU_PISW | Plug-in switch status | Battery | scalar | 0 | 8 |  |  |  |  |
| 22 166A | SUBARU_DC_STA_P_MAX | DC charger maximum power | Battery | kilowatts | 0 | 16 |  | 100 |  |  |
| 22 166B | SUBARU_DC_STA_V | DC charger present voltage | Battery | volts | 0 | 16 |  |  |  |  |
| 22 166C | SUBARU_DC_STA_A | DC charger present current | Battery | amps | 0 | 16 |  |  |  |  |
| 22 166D | SUBARU_CHG_A_TGT | Target charging current | Battery | amps | 0 | 16 |  |  |  |  |
| 22 1679 | SUBARU_DC_STA_A_MAX | DC charger maximum current | Battery | amps | 0 | 16 |  |  |  |  |
| 22 1681 | SUBARU_DC_STA_V_MAX | DC charger maximum voltage | Battery | volts | 0 | 16 |  |  |  |  |
| 22 1684 | SUBARU_AC_OP | AC charging operation status | Battery |  | 0 | 8 |  |  |  |  |
| 22 1688 | SUBARU_CHG_OUTCOME | Last charge outcome code | Battery | scalar | 0 | 8 |  |  |  |  |
| 22 1692 | SUBARU_MY_ROOM | Cabin mode active while parked | Climate | noyes | 15 | 1 |  |  |  |  |
| 22 16A1 | SUBARU_CHG_P_PERMIT | Minimum permission power | Battery | kilowatts | 0 | 16 |  | 100 |  |  |
| 22 1738 | SUBARU_SOC_745 | State of charge, charging control | Battery | percent | 0 | 8 |  |  |  |  |
| 22 1739 | SUBARU_HVBAT_SOC_DISPLAY | Displayed HV battery charge | Battery | percent | 0 | 8 |  |  |  |  |
## 746 -> 748 (1 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1032 | SUBARU_STEER_ANGLE_746 | Steering wheel angle, v2 | Control | degrees | 0 | 8 | 5 |  |  |  |
## 747 -> 74F (13 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 0103 | SUBARU_ODO_RAW | Odometer, in the cluster's unit | Trips | scalar | 8 | 24 |  |  |  |  |
| 22 0103 | SUBARU_ODO_UNIT | Odometer unit | Trips |  | 0 | 8 |  |  |  |  |
| 22 182E | SUBARU_HVBAT_CMU01_VOLT | HV battery module 01 voltage | Battery.Modules.01 | volts | 0 | 16 |  | 13107 |  |  |
| 22 182E | SUBARU_HVBAT_CMU02_VOLT | HV battery module 02 voltage | Battery.Modules.02 | volts | 16 | 16 |  | 13107 |  |  |
| 22 1D3E | SUBARU_CAP_1 | Full charge capacity 1 | Battery | ampereHours | 0 | 16 |  | 100 |  |  |
| 22 1D3E | SUBARU_CAP_2 | Full charge capacity 2 | Battery | ampereHours | 16 | 16 |  | 100 |  |  |
| 22 1D3E | SUBARU_CAP_3 | Full charge capacity 3 | Battery | ampereHours | 32 | 16 |  | 100 |  |  |
| 22 1D3E | SUBARU_CAP_4 | Full charge capacity 4 | Battery | ampereHours | 48 | 16 |  | 100 |  |  |
| 22 1D3E | SUBARU_CAP_5 | Full charge capacity 5 | Battery | ampereHours | 64 | 16 |  | 100 |  |  |
| 22 1D3E | SUBARU_CAP_6 | Full charge capacity 6 | Battery | ampereHours | 80 | 16 |  | 100 |  |  |
| 22 1D3E | SUBARU_CAP_7 | Full charge capacity 7 | Battery | ampereHours | 96 | 16 |  | 100 |  |  |
| 22 1D3E | SUBARU_CAP_8 | Full charge capacity 8 | Battery | ampereHours | 112 | 16 |  | 100 |  |  |
| 22 1F5B | SUBARU_SOC_747 | State of charge, battery ECU | Battery | percent | 0 | 8 |  | 2.55 |  |  |
## 750 -> 758 (27 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 15 | SUBARU_TP_2_FL | Front left tire pressure, variant 2 | Tires | bars | 0 | 8 |  | 58 | -0.5 |  |
| 21 15 | SUBARU_TP_2_FR | Front right tire pressure, variant 2 | Tires | bars | 8 | 8 |  | 58 | -0.5 |  |
| 21 15 | SUBARU_TP_2_RL | Rear left tire pressure, variant 2 | Tires | bars | 16 | 8 |  | 58 | -0.5 |  |
| 21 15 | SUBARU_TP_2_RR | Rear right tire pressure, variant 2 | Tires | bars | 24 | 8 |  | 58 | -0.5 |  |
| 21 15 | SUBARU_TP_2_SPARE | Spare tire pressure, variant 2 | Tires | bars | 32 | 8 |  | 58 | -0.5 |  |
| 21 30 | SUBARU_TP_FL_750 | Front left tire pressure | Tires | bars | 0 | 8 |  | 58 | -0.5 |  |
| 21 30 | SUBARU_TP_FR_750 | Front right tire pressure | Tires | bars | 8 | 8 |  | 58 | -0.5 |  |
| 21 30 | SUBARU_TP_RL_750 | Rear left tire pressure | Tires | bars | 16 | 8 |  | 58 | -0.5 |  |
| 21 30 | SUBARU_TP_RR_750 | Rear right tire pressure | Tires | bars | 24 | 8 |  | 58 | -0.5 |  |
| 21 30 | SUBARU_TP_SPARE | Spare tire pressure | Tires | bars | 32 | 8 |  | 58 | -0.5 |  |
| 21 16 | SUBARU_TT_RL | Rear left tire temperature | Tires | celsius | 0 | 8 |  |  | -40 |  |
| 21 16 | SUBARU_TT_FR | Front right tire temperature | Tires | celsius | 8 | 8 |  |  | -40 |  |
| 21 16 | SUBARU_TT_FL | Front left tire temperature | Tires | celsius | 16 | 8 |  |  | -40 |  |
| 21 16 | SUBARU_TT_RR | Rear right tire temperature | Tires | celsius | 24 | 8 |  |  | -40 |  |
| 21 16 | SUBARU_TT_SPARE | Spare tire temperature | Tires | celsius | 32 | 8 |  |  | -40 |  |
| 22 1004 | SUBARU_TT_1 | Front right tire temperature | Tires | celsius | 0 | 8 |  |  | -40 |  |
| 22 1004 | SUBARU_TT_2 | Front left tire temperature | Tires | celsius | 8 | 8 |  |  | -40 |  |
| 22 1004 | SUBARU_TT_3 | Rear right tire temperature | Tires | celsius | 16 | 8 |  |  | -40 |  |
| 22 1004 | SUBARU_TT_4 | Rear left tire temperature | Tires | celsius | 24 | 8 |  |  | -40 |  |
| 22 1005 | SUBARU_TP_1 | Rear left tire pressure | Tires | psi | 8 | 8 |  | 4.125 | -5.6969697 |  |
| 22 1005 | SUBARU_TP_2 | Front left tire pressure | Tires | psi | 24 | 8 |  | 4.125 | -5.6969697 |  |
| 22 1005 | SUBARU_TP_3 | Rear right tire pressure | Tires | psi | 40 | 8 |  | 4.125 | -5.6969697 |  |
| 22 1005 | SUBARU_TP_4 | Front right tire pressure | Tires | psi | 56 | 8 |  | 4.125 | -5.6969697 |  |
| 22 2021 | SUBARU_TID_1 | Tire 1 position | Tires |  | 0 | 8 |  |  |  |  |
| 22 2021 | SUBARU_TID_2 | Tire 2 position | Tires |  | 8 | 8 |  |  |  |  |
| 22 2021 | SUBARU_TID_3 | Tire 3 position | Tires |  | 16 | 8 |  |  |  |  |
| 22 2021 | SUBARU_TID_4 | Tire 4 position | Tires |  | 24 | 8 |  |  |  |  |
## 753 -> 75B (8 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1022 | SUBARU_TP_FL | Front left tire pressure | Tires | psi | 0 | 8 |  | 5 |  |  |
| 22 1022 | SUBARU_TP_FR | Front right tire pressure | Tires | psi | 8 | 8 |  | 5 |  |  |
| 22 1022 | SUBARU_TP_RR | Rear right tire pressure | Tires | psi | 16 | 8 |  | 5 |  |  |
| 22 1022 | SUBARU_TP_RL | Rear left tire pressure | Tires | psi | 24 | 8 |  | 5 |  |  |
| 22 1028 | SUBARU_TID1 | Tire 1 id | Tires | scalar | 0 | 24 |  |  |  |  |
| 22 1028 | SUBARU_TID2 | Tire 2 id | Tires | scalar | 24 | 24 |  |  |  |  |
| 22 1028 | SUBARU_TID3 | Tire 3 id | Tires | scalar | 48 | 24 |  |  |  |  |
| 22 1028 | SUBARU_TID4 | Tire 4 id | Tires | scalar | 72 | 24 |  |  |  |  |
## 7A2 -> 7A8 (3 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 10A6 | SUBARU_ACC_POS | Accelerator pedal position | Control | percent | 0 | 8 | 100 | 255 |  |  |
| 22 1135 | SUBARU_12V_C | 12V battery current | Battery | milliamps | 0 | 8 |  |  | -128 |  |
| 22 1136 | SUBARU_12V_T | 12V battery temperature | Battery | celsius | 0 | 8 |  |  | -40 |  |
## 7A2 -> 7AA (107 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 0005 | SUBARU_ECT | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 0023 | SUBARU_FRP | Fuel rail pressure | Fuel | kilopascal | 0 | 16 |  |  |  |  |
| 22 003C | SUBARU_EGT_AT_CATALYST_INLET | Exhaust gas temperature, catalyst inlet | Engine | celsius | 0 | 16 |  |  |  |  |
| 22 003E | SUBARU_EGT_DPF_INLET | Exhaust gas temperature at DPF inlet | Engine | celsius | 0 | 16 |  |  |  |  |
| 22 10A1 | SUBARU_MAF_VOLTAGE | Mass airflow sensor voltage | Battery | volts | 0 | 8 |  | 50 |  |  |
| 22 10A1 | SUBARU_7A2_10A1_RAW | Body module 10A1 raw value | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 10A4 | SUBARU_FUEL_INJECTOR_2_PULSE_WIDTH | Fuel injector #2 pulse width | Fuel | milliseconds | 0 | 8 |  | 3.90625 |  |  |
| 22 10A5 | SUBARU_ODO_7A2_10A5 | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  |  |
| 22 10A7 | SUBARU_FUEL_T | Fuel temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 10AB | SUBARU_RADIATOR_FAN | Radiator fan control | ECU | percent | 0 | 8 |  |  |  |  |
| 22 10AC | SUBARU_PRIMARY_BOOST_CTRL | Primary boost control | Engine | percent | 0 | 8 | 20 | 51 |  |  |
| 22 10AE | SUBARU_CPC_VALVE_DUTY_CYCLE | Canister purge control valve duty cycle | ECU | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10B1 | SUBARU_EGR_STEPS | Exhaust gas recirculation steps | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 10B2 | SUBARU_ALTERNATOR_DUTY | Alternator duty | ECU | percent | 0 | 8 |  |  |  |  |
| 22 10B3 | SUBARU_FUEL_PUMP_DUTY | Fuel pump duty | Fuel | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10B4 | SUBARU_INTAKE_VVT_ADVANCE_RIGHT | Intake VVT advance angle right | ECU | degrees | 0 | 8 |  |  | -50 |  |
| 22 10B5 | SUBARU_INTAKE_VVT_ADVANCE_LEFT | Intake VVT advance angle left | ECU | degrees | 0 | 8 |  |  | -50 |  |
| 22 10B6 | SUBARU_OCV_DUTY_RIGHT | Oil control valve duty right | ECU | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10B7 | SUBARU_OCV_DUTY_LEFT | Oil control valve duty left | ECU | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10BE | SUBARU_A_F_SENSOR_1 | A/F sensor #1 | ECU | scalar | 0 | 8 | 1.99 | 255 |  |  |
| 22 10D2 | SUBARU_EWG_VALVE_POSITION_SENSOR_LEARNING_CLOSED | Electric waste gate valve position sensor learning value at fully-closed position | Engine | millimeters | 0 | 8 | 39.8 | 255 | -10 |  |
| 22 10D3 | SUBARU_EWG_VALVE_REQUEST_POSITION | Electric waste gate valve request position value | ECU | millimeters | 0 | 16 | 40 | 65535 | -10 |  |
| 22 10D4 | SUBARU_EWG_VALVE_ACTUAL_POSITION | Electric waste gate valve actual position value | ECU | millimeters | 0 | 16 | 40 | 65535 | -10 |  |
| 22 10DE | SUBARU_THROTTLE_MOTOR_DUTY | Throttle motor duty | ECU | percent | 0 | 8 | 0.784 |  | -100 |  |
| 22 10E3 | SUBARU_CRUISE_VSS_T | Cruise speed, set | Cruise control | kilometersPerHour | 0 | 8 |  |  |  |  |
| 22 10E5 | SUBARU_ODO_7A2_10E5 | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  |  |
| 22 10E6 | SUBARU_FUEL_TANK_AIR_PRESSURE | Fuel tank air pressure | Fuel | unknown | 0 | 16 |  | 100 |  |  |
| 22 10E8 | SUBARU_OSV_DUTY_RIGHT | Oil supply value, duty right | ECU | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10E9 | SUBARU_OSV_DUTY_LEFT | Oil supply value, duty left | ECU | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10EE | SUBARU_EXHAUST_OCV_DUTY_RIGHT | Exhaust OCV duty right | ECU | percent | 0 | 8 | 100 | 255 |  |  |
| 22 10EF | SUBARU_EXHAUST_OCV_DUTY_LEFT | Exhaust OCV duty left | ECU | percent | 0 | 8 | 100 | 255 |  |  |
| 22 110B | SUBARU_ROUGHNESS_MONITOR_1 | Roughness monitor #1 | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 110C | SUBARU_ROUGHNESS_MONITOR_2 | Roughness monitor #2 | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 110D | SUBARU_ROUGHNESS_MONITOR_3 | Roughness monitor #3 | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 110E | SUBARU_ROUGHNESS_MONITOR_4 | Roughness monitor #4 | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 1116 | SUBARU_FINAL_INJECTION_AMOUNT_MM_ST | Final injection amount | ECU | scalar | 0 | 16 |  |  |  |  |
| 22 1118 | SUBARU_TARGET_INTAKE_MANIFOLD_PRESSURE | Target intake manifold pressure | ECU | kilopascal | 0 | 8 |  |  |  |  |
| 22 111B | SUBARU_EGR_TARGET_VALVE_OPENING_ANGLE | Exhaust gas recirculation target valve opening angle | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 111C | SUBARU_EGR_VALVE_OPENING_ANGLE | Exhaust gas recirculation valve opening angle | ECU | degrees | 0 | 8 |  |  | -50 |  |
| 22 111F | SUBARU_INLET_AIR_T_AFTER_AIR_FILTER | Inlet air temperature, after air filter | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 1121 | SUBARU_TARGET_ENGINE_SPEED | Target engine speed | Movement | rpm | 0 | 16 |  | 4 |  |  |
| 22 112A | SUBARU_MILEAGE_AFTER_INJECTOR_LEARNING | Mileage after injector learning | ECU | kilometers | 0 | 16 | 5 |  |  |  |
| 22 112B | SUBARU_MILEAGE_AFTER_INJECTOR_REPLACEMENT | Mileage after injector replacement | ECU | kilometers | 0 | 16 | 5 |  |  |  |
| 22 112C | SUBARU_INTERIOR_HEATER | Interior heater | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 112D | SUBARU_QUANTITY_CORRECTION_1 | Quantity correction cylinder #1 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 112E | SUBARU_QUANTITY_CORRECTION_2 | Quantity correction cylinder #2 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 112F | SUBARU_QUANTITY_CORRECTION_3 | Quantity correction cylinder #3 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1130 | SUBARU_QUANTITY_CORRECTION_4 | Quantity correction cylinder #4 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1149 | SUBARU_CUM_ASH_RAT | Cumulative ash ratio | Engine | percent | 0 | 8 |  |  |  |  |
| 22 114A | SUBARU_PRESSURE_DIFFERENCE_BETWEEN_DPF_INLET_AND_OUTLET | Pressure difference between DPF inlet and outlet | ECU | kilopascal | 0 | 8 |  |  |  |  |
| 22 114B | SUBARU_ESTIMATED_CATALYST_T | Estimated catalyst temperature | Engine | celsius | 0 | 8 | 5 |  | -40 |  |
| 22 114C | SUBARU_ESTIMATED_DPF_T | Estimated DPF temperature | Engine | celsius | 0 | 8 | 5 |  | -40 |  |
| 22 114D | SUBARU_SOOT_ACCUMULATION_RATIO | Soot accumulation ratio | ECU | percent | 0 | 8 |  |  |  |  |
| 22 114E | SUBARU_OIL_DILUTION_RATIO | Oil dilution ratio | ECU | percent | 0 | 8 |  |  |  |  |
| 22 1155 | SUBARU_ESTIMATED_DIST_OIL | Estimated distance to oil change | Trips | kilometers | 0 | 8 | 100 |  |  |  |
| 22 1156 | SUBARU_RUNNING_DISTANCE_SINCE_LAST_DPF_REGENERATION | Running distance since last DPF regeneration | Trips | kilometers | 0 | 16 |  |  |  |  |
| 22 1157 | SUBARU_DPF_REGENERATION_COUNT | Diesel particulate filter regeneration count | ECU | scalar | 0 | 16 |  |  |  |  |
| 22 1158 | SUBARU_MQI_FLV_1_1 | Micro-quantity-injection final learning value #1 cylinder #1 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1158 | SUBARU_MQI_FLV_2_1 | Micro-quantity-injection final learning value #2 cylinder #1 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 1158 | SUBARU_MQI_FLV_3_1 | Micro-quantity-injection final learning value #3 cylinder #1 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 1158 | SUBARU_MQI_FLV_4_1 | Micro-quantity-injection final learning value #4 cylinder #1 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 1158 | SUBARU_MQI_FLV_5_1 | Micro-quantity-injection final learning value #5 cylinder #1 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 1159 | SUBARU_MQI_FLV_1_2 | Micro-quantity-injection final learning value #1 cylinder #2 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 1159 | SUBARU_MQI_FLV_2_2 | Micro-quantity-injection final learning value #2 cylinder #2 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 1159 | SUBARU_MQI_FLV_3_2 | Micro-quantity-injection final learning value #3 cylinder #2 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 1159 | SUBARU_MQI_FLV_4_2 | Micro-quantity-injection final learning value #4 cylinder #2 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 1159 | SUBARU_MQI_FLV_5_2 | Micro-quantity-injection final learning value #5 cylinder #2 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 115A | SUBARU_MQI_FLV_1_3 | Micro-quantity-injection final learning value #1 cylinder #3 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 115A | SUBARU_MQI_FLV_2_3 | Micro-quantity-injection final learning value #2 cylinder #3 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 115A | SUBARU_MQI_FLV_3_3 | Micro-quantity-injection final learning value #3 cylinder #3 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 115A | SUBARU_MQI_FLV_4_3 | Micro-quantity-injection final learning value #4 cylinder #3 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 115A | SUBARU_MQI_FLV_5_3 | Micro-quantity-injection final learning value #5 cylinder #3 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 115B | SUBARU_MQI_FLV_1_4 | Micro-quantity-injection final learning value #1 cylinder #4 | ECU | milliseconds | 0 | 8 |  |  |  |  |
| 22 115B | SUBARU_MQI_FLV_2_4 | Micro-quantity-injection final learning value #2 cylinder #4 | ECU | milliseconds | 8 | 8 |  |  |  |  |
| 22 115B | SUBARU_MQI_FLV_3_4 | Micro-quantity-injection final learning value #3 cylinder #4 | ECU | milliseconds | 16 | 8 |  |  |  |  |
| 22 115B | SUBARU_MQI_FLV_4_4 | Micro-quantity-injection final learning value #4 cylinder #4 | ECU | milliseconds | 24 | 8 |  |  |  |  |
| 22 115B | SUBARU_MQI_FLV_5_4 | Micro-quantity-injection final learning value #5 cylinder #4 | ECU | milliseconds | 32 | 8 |  |  |  |  |
| 22 1161 | SUBARU_INDIVIDUAL_PUMP_DIFFERENCE_LEARNING_VALUE | Individual pump difference learning value | ECU | milliamps | 0 | 16 |  |  |  |  |
| 22 1162 | SUBARU_FINAL_MAIN_INJECTION_PERIOD | Final main injection period | ECU | milliseconds | 0 | 16 |  | 1000 |  |  |
| 22 116A | SUBARU_DIST_SINCE_PF_WARN | Distance since particulate filter warning | Trips | kilometers | 0 | 16 |  |  |  |  |
| 22 1189 | SUBARU_OIL_DILUTION_AMOUNT | Oil dilution amount | ECU | scalar | 0 | 8 |  | 200 |  |  |
| 22 11A1 | SUBARU_DPF_REGEN_CNT | Diesel particulate filter regeneration attempts | Engine | scalar | 0 | 16 |  |  |  |  |
| 22 11D0 | SUBARU_KNOCKING_SIGNAL | Knocking signal | Control | degrees | 0 | 8 |  |  |  |  |
| 22 122F | SUBARU_CLUTCH_SWITCH | Clutch switch | Control | scalar | 0 | 8 |  |  |  |  |
| 22 1230 | SUBARU_STOP_LIGHT_SWITCH | Stop light switch | Lights | scalar | 0 | 8 |  |  |  |  |
| 22 1231 | SUBARU_CC_SET_COAST_SWITCH | Cruise control set/coast switch | Cruise control | scalar | 0 | 8 |  |  |  |  |
| 22 1232 | SUBARU_CC_RESUME_ACCELERATE_SWITCH | Cruise control resume/accelerate switch | Cruise control | scalar | 0 | 8 |  |  |  |  |
| 22 1233 | SUBARU_BRAKE_SWITCH | Brake switch | Control | scalar | 0 | 8 |  |  |  |  |
| 22 1234 | SUBARU_CC_MAIN_TOGGLE_SWITCH | Cruise control main toggle switch | Cruise control | scalar | 0 | 8 |  |  |  |  |
| 22 124A | SUBARU_CC_CANCEL_SWITCH | Cruise control cancel switch | Cruise control | scalar | 0 | 8 |  |  |  |  |
| 22 124C | SUBARU_OIL_LEVEL_SWITCH | Oil level switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 124F | SUBARU_GLOW_RELAY_SWITCH | Glow relay switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 1251 | SUBARU_SUB_FUEL_PUMP_RELAY_SWITCH | Sub fuel pump relay switch | Fuel | scalar | 0 | 8 |  |  |  |  |
| 22 1254 | SUBARU_INJECTOR_LEARNING_SWITCH | Injector learning switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 125B | SUBARU_DPF_ACTIVE_REGENERATION_SWITCH | Diesel particulate filter active regeneration switch | ECU | scalar | 0 | 8 |  |  |  |  |
| 22 129C | SUBARU_ENGINE_STARTING_TIME | Engine starting time | ECU | milliseconds | 0 | 16 | 10 |  |  |  |
| 22 12ED | SUBARU_MAF_AVG | Mass air flow, average | Engine | gramsPerSecond | 0 | 16 |  | 100 |  |  |
| 22 12ED | SUBARU_MASS_AIR_FLOW_AVERAGE | Mass air flow average | ECU | gramsPerSecond | 0 | 16 |  | 100 |  |  |
| 22 1314 | SUBARU_MONITOR_1 | Cylinder monitor #1 | ECU | rpm | 0 | 16 |  | 4 |  |  |
| 22 1315 | SUBARU_MONITOR_2 | Cylinder monitor #2 | ECU | rpm | 0 | 16 |  | 4 |  |  |
| 22 1316 | SUBARU_MONITOR_3 | Cylinder monitor #3 | ECU | rpm | 0 | 16 |  | 4 |  |  |
| 22 1317 | SUBARU_MONITOR_4 | Cylinder monitor #4 | ECU | rpm | 0 | 16 |  | 4 |  |  |
| 22 1321 | SUBARU_BAT_TERMINAL_VOLTAGE | Battery terminal voltage | Battery | volts | 0 | 16 |  | 1000 |  |  |
| 22 1322 | SUBARU_BAT_CHARGE_DISCHARGE_CURRENT | Battery charge/discharge current | Battery | amps | 0 | 32 | 10 | 10000 | -2000 |  |
| 22 1323 | SUBARU_ESTIMATED_BAT_T | Estimated battery temperature | Battery | celsius | 0 | 16 |  | 2 | -40 |  |
| 22 1324 | SUBARU_REMAINING_BAT_CAPACITY | Remaining battery capacity | Battery | percent | 0 | 16 |  | 10 |  |  |
| 22 307A | SUBARU_INLET_AIR_T | Inlet air temperature | Engine | fahrenheit | 0 | 8 | 1.8 |  | -40 |  |
## 7A3 -> 7AB (18 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 10C8 | SUBARU_LOCK_UP_DUTY_RATIO | Lock up duty ratio | ECU | percent | 0 | 8 |  | 2 |  |  |
| 22 10C9 | SUBARU_TRANSFER_DUTY_RATIO | Transfer duty ratio | ECU | percent | 0 | 8 |  | 2 |  |  |
| 22 10CB | SUBARU_TURBINE_SPEED | Turbine speed | Movement | rpm | 0 | 8 | 32 |  |  |  |
| 22 10D2 | SUBARU_CVT_T | Continuously variable transmission temperature | Engine | celsius | 0 | 8 |  |  | -50 |  |
| 22 10D2 | SUBARU_TCM_ATF_T | Transmission fluid temperature | Engine | celsius | 0 | 8 |  |  | -50 |  |
| 22 1138 | SUBARU_SECONDARY_PULLEY_SPEED | Secondary pulley speed | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 113A | SUBARU_ACTUAL_SECONDARY_PRESSURE | Actual secondary pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  |  |
| 22 113B | SUBARU_SECONDARY_SET_CURRENT | Secondary set current | ECU | milliamps | 0 | 16 |  |  |  |  |
| 22 113C | SUBARU_SECONDARY_ACTUAL_CURRENT | Secondary actual current | ECU | milliamps | 0 | 16 |  |  |  |  |
| 22 113D | SUBARU_TARGET_GEAR_RATIO | Target gear ratio | Transmission | scalar | 0 | 8 | 256 | 65535 |  |  |
| 22 113E | SUBARU_ACTUAL_GEAR_RATIO | Actual gear ratio | Transmission | scalar | 0 | 16 | 256 | 65535 |  |  |
| 22 1141 | SUBARU_ACTUAL_PRIMARY_PRESSURE | Actual primary pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  |  |
| 22 1146 | SUBARU_PRIMARY_PULLEY_SPEED | Primary pulley speed | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 1147 | SUBARU_FRONT_WHEEL_SPEED | Front wheel speed | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 12B1 | SUBARU_ACTUAL_LINE_PRESSURE | Actual line pressure | ECU | unknown | 0 | 16 | 25.6 | 65535 |  |  |
| 22 12B2 | SUBARU_LIN_SOLENOID_ACTUAL_CURRENT | Lin. solenoid actual current | ECU | milliamps | 0 | 16 |  |  |  |  |
| 22 12B4 | SUBARU_AWD_SOLENOID_SET_CURRENT | All-wheel drive solenoid set current | ECU | milliamps | 0 | 16 |  |  |  |  |
| 22 12B5 | SUBARU_AWD_SOLENOID_ACTUAL_CURRENT | All-wheel drive solenoid actual current | ECU | milliamps | 0 | 16 |  |  |  |  |
## 7B0 -> 7B8 (16 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 03 | SUBARU_TIRE_RL_SPD | Rear left wheel speed | Movement | kilometersPerHour | 0 | 8 | 256 | 200 |  |  |
| 21 03 | SUBARU_TIRE_FR_SPD | Front right wheel speed | Movement | kilometersPerHour | 8 | 8 | 256 | 200 |  |  |
| 21 03 | SUBARU_TIRE_FL_SPD | Front left wheel speed | Movement | kilometersPerHour | 16 | 8 | 256 | 200 |  |  |
| 21 03 | SUBARU_TIRE_RR_SPD | Rear right wheel speed | Movement | kilometersPerHour | 24 | 8 | 256 | 200 |  |  |
| 21 47 | SUBARU_LAT_G | Lateral g | Orientation | gravity | 0 | 8 |  | 50 |  |  |
| 21 47 | SUBARU_LNG_G | Longitudinal g | Orientation | gravity | 8 | 8 |  | 50 |  |  |
| 21 47 | SUBARU_YAW_RATE | Yaw rate | Orientation | degrees | 16 | 8 |  |  | -128 |  |
| 21 47 | SUBARU_STEER_ANGLE_7B0 | Steering wheel angle | Control | degrees | 24 | 16 |  | 10 | -3276.8 |  |
| 22 1006 | SUBARU_MASTER_CYL_TEMP | Master cylinder sensor temperature | Brakes | celsius | 0 | 8 |  |  | -80 |  |
| 22 1024 | SUBARU_FR_VSS | Front right wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  |  |
| 22 1025 | SUBARU_FL_VSS | Front left wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  |  |
| 22 1026 | SUBARU_RR_VSS | Rear right wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  |  |
| 22 1027 | SUBARU_RL_VSS | Rear left wheel speed | Tires | kilometersPerHour | 0 | 16 | 562.5 | 10000 |  |  |
| 22 1029 | SUBARU_STEER_ANGLE | Steering wheel angle | Control | degrees | 0 | 16 |  |  |  |  |
| 22 1045 | SUBARU_EPB | Parking brake actuator status | Brakes |  | 0 | 8 |  |  |  |  |
| 22 104C | SUBARU_BRAKE_STROKE | Brake pedal stroke | Control | millimeters | 0 | 8 |  |  |  |  |
## 7C0 -> 7C8 (1 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 29 | SUBARU_FLI_VOL | Fuel level, volume | Fuel | liters | 0 | 8 |  | 2 |  |  |
## 7C4 -> 7CC (5 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1001 | SUBARU_CABIN_T | Cabin temperature | Climate | celsius | 0 | 16 |  | 100 |  |  |
| 22 1002 | SUBARU_AAT_7C4 | Ambient temperature, climate | Climate | celsius | 0 | 16 |  | 100 |  |  |
| 22 1036 | SUBARU_HVAC_SET_RAW | Climate set point code | Climate | scalar | 0 | 8 |  |  |  |  |
| 22 1086 | SUBARU_HEATER_RAW | Electric heater power count | Climate | scalar | 0 | 16 |  |  |  |  |
| 22 2801 | SUBARU_BLOWER | Blower level | Climate | scalar | 0 | 8 |  |  |  |  |
## 7D2 -> 7DA (41 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 0103 | SUBARU_ODO_7D2_RAW | Odometer, in the cluster's unit | Trips | scalar | 8 | 24 |  |  |  |  |
| 22 0103 | SUBARU_ODO_7D2_UNIT | Odometer unit | Trips |  | 0 | 8 |  |  |  |  |
| 22 1004 | SUBARU_DRIVE_MODE | Drive mode | Drivetrain |  | 0 | 8 |  |  |  |  |
| 22 1040 | SUBARU_TRANSAXLE_OIL_T | Transaxle oil temperature | Engine | celsius | 16 | 8 |  |  | -40 |  |
| 22 1060 | SUBARU_APP | Accelerator pedal position | Engine | percent | 0 | 8 |  | 2 |  |  |
| 22 1061 | SUBARU_SHIFT | Shift position | Transmission |  | 0 | 8 |  |  |  |  |
| 22 106C | SUBARU_HVBAT_SOC_MAX | Maximum HV battery charge | Battery | percent | 8 | 8 |  | 2 |  |  |
| 22 106C | SUBARU_HVBAT_SOC_MIN | Minimum HV battery charge | Battery | percent | 16 | 8 |  | 2 |  |  |
| 22 106E | SUBARU_HVAC_P | Climate power | Climate | kilowatts | 0 | 8 |  | 20 |  |  |
| 22 1075 | SUBARU_FR_WHEEL_VSS | Front right wheel speed | Movement | kilometersPerHour | 0 | 16 |  | 100 | -327.68 |  |
| 22 1075 | SUBARU_FL_WHEEL_VSS | Front left wheel speed | Movement | kilometersPerHour | 16 | 16 |  | 100 | -327.68 |  |
| 22 1075 | SUBARU_RR_WHEEL_VSS | Rear right wheel speed | Movement | kilometersPerHour | 32 | 16 |  | 100 | -327.68 |  |
| 22 1075 | SUBARU_RL_WHEEL_VSS | Rear left wheel speed | Movement | kilometersPerHour | 48 | 16 |  | 100 | -327.68 |  |
| 22 1076 | SUBARU_READY | Ready to drive | Drivetrain | noyes | 15 | 1 |  |  |  |  |
| 22 1087 | SUBARU_AWD_MODE | All-wheel drive mode | Drivetrain |  | 8 | 8 |  |  |  |  |
| 22 10A1 | SUBARU_RPM | Motor RPM | Engine | rpm | 0 | 16 |  |  | -32768 |  |
| 22 10A1 | SUBARU_TQ | Motor torque | Engine | newtonMeters | 48 | 16 |  | 8 | -4096 |  |
| 22 10A2 | SUBARU_RM_TQ_REQ | Rear motor torque, requested | Engine | newtonMeters | 0 | 16 |  |  | -32768 |  |
| 22 10A2 | SUBARU_RM_TQ | Rear motor torque | Engine | newtonMeters | 48 | 16 |  | 8 | -4096 |  |
| 22 10A6 | SUBARU_RM_INVRT_COOL_T | Rear motor inverter, coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 10A6 | SUBARU_M_INVRT_MAX_T | Motor inverter, maximum temperature | Engine | celsius | 16 | 8 |  |  | -40 |  |
| 22 10B2 | SUBARU_INVRT_COOLANT_T | Inverter coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 15E5 | SUBARU_12V_CAP | 12V battery full charge capacity | Electrical | ampereHours | 0 | 8 |  | 2 |  |  |
| 22 15E8 | SUBARU_12V_AH_IN | 12V battery charge, total | Electrical | ampereHours | 0 | 32 |  | 10 |  |  |
| 22 15E8 | SUBARU_12V_AH_OUT | 12V battery discharge, total | Electrical | ampereHours | 32 | 32 |  | 10 |  |  |
| 22 15E8 | SUBARU_READY_HOURS | Ready-on time, total | Stats | hours | 80 | 16 |  |  |  |  |
| 22 15EE | SUBARU_12V_V | 12V battery voltage | Battery | volts | 0 | 8 | 0.31448 |  | 0.0125 |  |
| 22 15F7 | SUBARU_12V_C_V2 | 12V battery current | Battery | amps | 0 | 16 | 38.147 | 10000 | -125 |  |
| 22 15F8 | SUBARU_12V_T_V2 | 12V battery temperature | Battery | celsius | 0 | 16 |  | 10 | -40 |  |
| 22 1609 | SUBARU_HVBAT_CHRG_V | HV battery charge voltage | Battery | volts | 0 | 16 |  | 10 |  |  |
| 22 1829 | SUBARU_HVBAT_MAX_T | HV battery maximum temperature | Battery | celsius | 0 | 8 |  |  | -50 |  |
| 22 182A | SUBARU_HVBAT_MIN_T | HV battery minimum temperature | Battery | celsius | 0 | 8 |  |  | -50 |  |
| 22 1F05 | SUBARU_COOL_T | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 1F0D | SUBARU_VSS | Vehicle speed | Movement | kilometersPerHour | 0 | 8 |  |  |  |  |
| 22 1F46 | SUBARU_AAT | Ambient temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 1F49 | SUBARU_ACC_PEDAL_POS_1 | Accelerator pedal, position 1 | Control | percent | 0 | 8 | 100 | 255 |  |  |
| 22 1F4A | SUBARU_ACC_PEDAL_POS_2 | Accelerator pedal, position 2 | Control | percent | 0 | 8 | 100 | 255 |  |  |
| 22 1F5B | SUBARU_HVBAT_SOC | HV battery charge | Battery | percent | 0 | 8 | 100 | 255 |  |  |
| 22 1F9A | SUBARU_HVBAT_V | HV battery voltage | Battery | volts | 16 | 16 | 156.25 | 10000 |  |  |
| 22 1F9A | SUBARU_HVBAT_C | HV battery current | Battery | amps | 32 | 16 |  | 10 |  |  |
| 22 1FA6 | SUBARU_ODO_1FA6 | Odometer | Trips | kilometers | 0 | 32 |  | 10 |  |  |
## 7E0 -> 7E8 (51 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 21 01 | SUBARU_EOT | Engine oil temperature | Engine | celsius | 224 | 8 |  |  | -40 |  |
| 21 21 | SUBARU_CC_SPD | Cruise control speed | Cruise control | kilometersPerHour | 8 | 8 |  |  |  |  |
| 21 51 | SUBARU_PREV_TRIP_DST | Previous trip distance | Trips | kilometers | 40 | 16 |  | 100 |  |  |
| 21 51 | SUBARU_VVTOT | Variable valve timing oil temperature | Engine | celsius | 56 | 8 |  |  | -40 |  |
| 21 51 | SUBARU_EOT_7E0 | Engine oil temperature | Engine | celsius | 72 | 8 |  |  | -40 |  |
| 22 0005 | SUBARU_ECT_7E0 | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 002F | SUBARU_FLI | Fuel level | Fuel | percent | 0 | 8 | 100 | 255 |  |  |
| 22 101E | SUBARU_TRIP_CNT | Trip counter | Engine | scalar | 0 | 16 |  |  |  |  |
| 22 10A3 | SUBARU_FUEL_INJ_1_WIDTH | Fuel injection 1 pulse width | Fuel | milliseconds | 0 | 8 | 32 | 125 |  |  |
| 22 10AC | SUBARU_PRIMARY_BOOST_CTRL_7E0 | Primary boost control | Engine | percent | 0 | 8 | 20 | 51 |  |  |
| 22 10AF | SUBARU_TUMBLE_GEN_VLV_POS | Tumble generator valve position sensor right | Engine | volts | 0 | 8 |  | 50 |  |  |
| 22 10B0 | SUBARU_TUMBLE_GEN_VLV_POS_SENS | Tumble generator valve position sensor left | Engine | volts | 0 | 8 |  | 50 |  |  |
| 22 10E5 | SUBARU_ODO | Odometer | Trips | kilometers | 0 | 16 | 2 |  |  |  |
| 22 10E7 | SUBARU_EOT_V2 | Engine oil temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 10EC | SUBARU_EXH_VVT_RETARD_ANG | Exhaust VVT retard angle right | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 10ED | SUBARU_EXH_VVT_RETARD_ANG_LEFT | Exhaust VVT retard angle left | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1149 | SUBARU_CUM_ASH_RAT_7E0 | Cumulative ash ratio | Engine | percent | 0 | 8 |  |  |  |  |
| 22 1155 | SUBARU_ESTIMATED_DIST_OIL_CHANGE | Estimated distance to oil change | Trips | kilometers | 0 | 8 | 100 |  |  |  |
| 22 116A | SUBARU_DIST_SINCE_PF_WARN_7E0 | Distance since particulate filter warning | Trips | kilometers | 0 | 16 |  |  |  |  |
| 22 11BE | SUBARU_INT_VVT_CLEANING | Intake VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  |  |
| 22 11BF | SUBARU_EXH_VVT_CLEANING | Exhaust VVT cleaning self-recovery counter | Engine | scalar | 0 | 8 |  |  |  |  |
| 22 122F | SUBARU_CLUTCH_PRESSED | Clutch pedal position | Control | percent | 0 | 8 |  | 2.55 |  |  |
| 22 1233 | SUBARU_BRAKE_PRESSED | Brake pedal position | Control | percent | 0 | 8 |  | 2.55 |  |  |
| 22 1275 | SUBARU_THROTTLE_MOTOR_V | Throttle motor voltage | Battery | volts | 0 | 8 | 2 | 25 |  |  |
| 22 1276 | SUBARU_SUB_THROTTLE_SENS | Sub throttle sensor | Engine | volts | 0 | 8 |  | 50 |  |  |
| 22 1277 | SUBARU_MAIN_THROTTLE_SENS | Main throttle sensor | Engine | volts | 0 | 8 |  | 50 |  |  |
| 22 1278 | SUBARU_SUB_ACCEL_SENS | Sub accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  |  |
| 22 1279 | SUBARU_MAIN_ACCEL_SENS | Main accelerator sensor | Movement | volts | 0 | 8 |  | 50 |  |  |
| 22 1289 | SUBARU_IDLE_MAF | Idle mass air flow | Engine | gramsPerSecond | 0 | 16 |  | 100 |  |  |
| 22 128A | SUBARU_IDLE_MAF_FEEDBACK | Idle mass air flow feedback correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 |  |
| 22 128B | SUBARU_IDLE_SPD_CTRL | Idle speed control learning value | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 |  |
| 22 128C | SUBARU_IDLE_AC_LOAD_CORR | Idle A/C load correction | Engine | gramsPerSecond | 0 | 8 |  | 100 |  |  |
| 22 128D | SUBARU_ELEC_LOAD_FEEDBACK | Electric load feedback value | Engine | gramsPerSecond | 0 | 8 |  | 100 |  |  |
| 22 128E | SUBARU_IDLE_DIRTY_THROTTLE | Idle dirty throttle correction | Engine | gramsPerSecond | 0 | 16 |  | 100 | -300 |  |
| 22 128F | SUBARU_INT_VVT_ADVANCE_TGT | Intake VVT advance, target angle right | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1290 | SUBARU_INT_VVT_ADVANCE_TGT_ANG | Intake VVT advance, target angle left | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1291 | SUBARU_EXH_VVT_RETARD_TGT | Exhaust VVT retard, target angle right | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1292 | SUBARU_EXH_VVT_RETARD_TGT_ANG | Exhaust VVT retard, target angle left | Engine | degrees | 0 | 8 |  |  | -50 |  |
| 22 1295 | SUBARU_PURGE_DENSITY_LEARN | Purge density learn value | Engine | percent | 0 | 8 | 332 | 425 | -100 |  |
| 22 1298 | SUBARU_TRANS_TURBINE_SPD | Transmission turbine speed | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 1299 | SUBARU_TRANS_LOCK_UP | Transmission lock-up | Engine | percent | 0 | 8 |  |  |  |  |
| 22 12CE | SUBARU_AMBIENT_T_SENS_SIG | Ambient temperature for sensor signal | Engine | celsius | 0 | 8 |  | 2 | -40 |  |
| 22 12D1 | SUBARU_AMBIENT_T_CTRL | Ambient temperature for control | Engine | celsius | 0 | 8 |  | 2 | -40 |  |
| 22 1352 | SUBARU_SPLIT_RAT_FUEL_INJ_1 | Split ratio of fuel injection 1 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1353 | SUBARU_SPLIT_RAT_FUEL_INJ_2 | Split ratio of fuel injection 2 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1354 | SUBARU_SPLIT_RAT_FUEL_INJ_3 | Split ratio of fuel injection 3 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1355 | SUBARU_SPLIT_RAT_FUEL_INJ_4 | Split ratio of fuel injection 4 | Fuel | percent | 0 | 8 | 20 | 51 |  |  |
| 22 1357 | SUBARU_DIRECT_FUEL_INJ_TIME_1 | Direct fuel injection time 1 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 1358 | SUBARU_DIRECT_FUEL_INJ_TIME_2 | Direct fuel injection time 2 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 1359 | SUBARU_DIRECT_FUEL_INJ_TIME_3 | Direct fuel injection time 3 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
| 22 135A | SUBARU_DIRECT_FUEL_INJ_TIME_4 | Direct fuel injection time 4 | Fuel | milliseconds | 0 | 16 |  | 250 |  |  |
## 7E1 -> 7E9 (9 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1017 | SUBARU_CVT_T_V2 | CVT fluid temperature | Transmission | celsius | 0 | 8 |  |  | -50 |  |
| 22 1045 | SUBARU_CVT_LOCKUP_DUTY | Torque converter lock-up duty | Transmission | percent | 0 | 8 |  | 2 |  |  |
| 22 1065 | SUBARU_AWD_TRANSFER_DUTY | All-wheel drive transfer clutch duty | Transmission | percent | 0 | 8 |  | 2 |  |  |
| 22 1067 | SUBARU_CVT_TURBINE_RPM | Turbine speed | Transmission | rpm | 0 | 8 | 32 |  |  |  |
| 22 11CB | SUBARU_TURBINE_REVOLUTION | Turbine revolution speed | Movement | rpm | 0 | 16 | 32 |  |  |  |
| 22 300E | SUBARU_CVT_PRI_PULLEY_RPM | CVT primary pulley speed | Transmission | rpm | 0 | 16 |  |  |  |  |
| 22 30D0 | SUBARU_CVT_SEC_PULLEY_RPM | CVT secondary pulley speed | Transmission | rpm | 0 | 16 |  |  |  |  |
| 22 30DA | SUBARU_CVT_RATIO | CVT gear ratio, actual | Transmission | scalar | 0 | 16 |  | 255 |  |  |
| 22 30F8 | SUBARU_CVT_RATIO_TGT | CVT gear ratio, target | Transmission | scalar | 0 | 16 |  | 255 |  |  |
## 7E3 -> 7EB (6 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1021 | SUBARU_HVBAT_ST_CHG | High voltage battery state of charge | Battery | percent | 0 | 8 |  | 2 |  |  |
| 22 102A | SUBARU_HVBAT_T_1 | High voltage battery temperature 1 | Battery | celsius | 0 | 16 |  | 2 | -100 |  |
| 22 102B | SUBARU_HVBAT_T_2 | High voltage battery temperature 2 | Battery | celsius | 0 | 16 |  | 2 | -100 |  |
| 22 102C | SUBARU_HVBAT_T_3 | High voltage battery temperature 3 | Battery | celsius | 0 | 16 |  | 2 | -100 |  |
| 22 102D | SUBARU_HVBAT_IAT | High voltage battery intake air temperature | Battery | celsius | 0 | 16 |  | 2 | -100 |  |
| 22 1143 | SUBARU_HVBAT_CELL_T | High voltage battery cell temperature estimated | Battery | celsius | 0 | 16 |  | 10 | -100 |  |
## 7E6 -> 7EE (18 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1052 | SUBARU_DRIVEMOTOR_TORQUE_OUTPUT_ACTUAL | Drive motor torque output actual | ECU | newtonMeters | 0 | 16 | 10 | 100 |  |  |
| 22 1055 | SUBARU_DRIVEMOTOR_OUTPUT_POWER | Drive motor output power | ECU | watts | 0 | 16 |  |  |  |  |
| 22 1057 | SUBARU_DRIVEMOTOR_TORQUE_TARGET | Drive motor torque target | ECU | newtonMeters | 0 | 16 | 10 | 100 |  |  |
| 22 1058 | SUBARU_DRIVEMOTOR_SPEED | Drive motor speed | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 1059 | SUBARU_DRIVEMOTOR_SPEED_TARGET | Drive motor speed target | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 105D | SUBARU_DRIVEMOTOR_TORQUE_UPPER_LIMIT | Drive motor torque upper limit | ECU | newtonMeters | 0 | 8 |  |  |  |  |
| 22 105E | SUBARU_DRIVEMOTOR_TORQUE_LOWER_LIMIT | Drive motor torque lower limit | ECU | newtonMeters | 0 | 8 |  |  |  |  |
| 22 1063 | SUBARU_DRIVEMOTOR_INVERTER_INPUT_HV_SENSOR | Drive motor inverter input HV sensor | ECU | volts | 0 | 16 | 2500 | 10000 |  |  |
| 22 1065 | SUBARU_INVERTER_T_ESTIMATED | Inverter temperature estimated | Engine | celsius | 0 | 8 |  |  | -50 |  |
| 22 1066 | SUBARU_DRIVEMOTOR_INVERTER_T_A | Drive motor inverter temperature a | Engine | celsius | 0 | 8 |  |  | -50 |  |
| 22 1067 | SUBARU_DRIVEMOTOR_INVERTER_T_B | Drive motor inverter temperature b | Engine | celsius | 0 | 8 |  |  | -50 |  |
| 22 1068 | SUBARU_DRIVEMOTOR_INVERTER_T_C | Drive motor inverter temperature c | Engine | celsius | 0 | 8 |  |  | -50 |  |
| 22 106B | SUBARU_ATF_T | Transmission fluid temperature | Engine | celsius | 0 | 8 |  |  | -50 |  |
| 22 106D | SUBARU_DRIVEMOTOR_T_A | Drive motor temperature a | Engine | celsius | 0 | 8 |  |  | -55 |  |
| 22 106E | SUBARU_DRIVEMOTOR_T_B | Drive motor temperature b | Engine | celsius | 0 | 8 |  |  | -55 |  |
| 22 1081 | SUBARU_HVBAT_COOLING_FAN | High voltage battery cooling fan speed | Battery | rpm | 0 | 16 |  |  |  |  |
| 22 1082 | SUBARU_HVBAT_COOLING_FAN_TGT | High voltage battery cooling fan duty, target | Battery | percent | 0 | 8 |  |  |  |  |
| 22 1084 | SUBARU_HVBAT_COOLING_FAN_DUTY | High voltage battery cooling fan duty output | Battery | percent | 0 | 32 |  |  |  |  |
## 7E7 -> 7EF (23 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1033 | SUBARU_HVBAT_ST_CHG_7E7 | High voltage battery state of charge | Battery | percent | 0 | 8 |  | 2 |  |  |
| 22 1037 | SUBARU_12V_AUX_BAT_VOLTAGE | 12V aux battery voltage | Battery | volts | 0 | 8 | 25.5 | 255 |  |  |
| 22 1039 | SUBARU_12V_ENGINE_RESTART_BAT_VOLTAGE | 12V engine restart battery voltage | Battery | volts | 0 | 8 | 25.5 | 255 |  |  |
| 22 1077 | SUBARU_12V_ENGINE_RESTART_BAT_SOC | 12V engine restart battery soc | Battery | percent | 0 | 8 | 127.5 | 255 |  |  |
| 22 1079 | SUBARU_12V_ENGINE_RESTART_BAT_T | 12V engine restart battery temperature | Battery | celsius | 0 | 8 |  |  | -40 |  |
| 22 107A | SUBARU_HVBAT_COOLING_FAN_DUTY_TGT | High voltage battery cooling fan duty, target | Battery | percent | 0 | 8 |  |  |  |  |
| 22 2006 | SUBARU_ENGINE_TORQUE_TARGET | Engine torque target | ECU | newtonMeters | 0 | 16 |  | 10 | -1000 |  |
| 22 2009 | SUBARU_HVBAT_TOT_V | High voltage battery total voltage | Battery | volts | 0 | 16 |  | 10 |  |  |
| 22 200A | SUBARU_HVBAT_CURRENT | High voltage battery current | Battery | amps | 0 | 16 |  | 10 | -200 |  |
| 22 200C | SUBARU_HVBAT_COOLING_FAN_DUTY_TGT_7E7 | High voltage battery cooling fan duty, target | Battery | rpm | 0 | 16 |  |  |  |  |
| 22 2012 | SUBARU_12V_CURRENT | 12V engine restart battery current | Battery | amps | 0 | 16 |  | 10 | -2000 |  |
| 22 2014 | SUBARU_12V_SOC_CONTROL | 12V engine restart battery soc control | Battery | percent | 0 | 8 | 127.5 | 255 |  |  |
| 22 2021 | SUBARU_HVBAT_ST_HEALTH | High voltage battery state of health | Battery | percent | 0 | 8 |  | 2 |  |  |
| 22 2022 | SUBARU_HVBAT_T_MAX | High voltage battery temperature max | Battery | percent | 0 | 8 |  | 2 | -40 |  |
| 22 2023 | SUBARU_HVBAT_T_MIN | High voltage battery temperature min | Battery | percent | 0 | 8 |  | 2 | -40 |  |
| 22 2024 | SUBARU_HVBAT_IAT_7E7 | High voltage battery intake air temperature | Battery | percent | 0 | 8 |  | 2 | -40 |  |
| 22 2025 | SUBARU_HVBAT_DCHG_POWER | High voltage battery discharge power | Battery | kilowatts | 0 | 8 |  | 10 |  |  |
| 22 2026 | SUBARU_HVBAT_CHG_POWER | High voltage battery charge power | Battery | kilowatts | 0 | 8 |  | 10 |  |  |
| 22 2034 | SUBARU_ELECTRIC_OIL_PUMP_SPEED | Electric oil pump speed | Movement | rpm | 0 | 16 |  |  |  |  |
| 22 2035 | SUBARU_ELECTRIC_OIL_PUMP_CURRENT | Electric oil pump current | ECU | amps | 0 | 8 |  | 16 |  |  |
| 22 2061 | SUBARU_ENGINE_TORQUE_UPPER_ECM | Engine torque upper | ECU | newtonMeters | 0 | 8 | 408 | 255 |  |  |
| 22 2062 | SUBARU_ENGINE_TORQUE_ACTUAL | Engine torque actual | ECU | newtonMeters | 0 | 16 |  | 10 | -1000 |  |
| 22 20E2 | SUBARU_12V_AUX_BAT_T | 12V aux battery temperature | Battery | celsius | 0 | 8 |  | 2 | -40 |  |

## ECUs of the source

- 753: tpms
- 7A2: engine
- 7E0: engine
- 7E1: transmission
- 7E6: motor
- 7E7: hybridControl
