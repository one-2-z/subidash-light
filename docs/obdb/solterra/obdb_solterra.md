# OBDb: solterra signal set

Source: OBDb (Open Basic Diagnostics database), https://github.com/OBDb, the OBDb/Subaru-Legacy repository. Data by OBDb volunteers, licensed CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). Derived here: converted to tables, nothing added. Share alike with attribution.

Repository: https://github.com/OBDb/Subaru-Solterra, commit bfaffa1465a7f3740baa1b782165ff1487629168. Value = (raw * mul / div) + add; raw is `bits` bits at bit `bix` of the answer to `mode pid` sent to `tx`, answered from `rx`.

## 745 -> 74D (27 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 106E | SOLTERRA_HVAC_P_745 | Climate power, charging control | Climate | kilowatts | 0 | 8 |  | 20 |  | from 2025 |
| 22 10D1 | SOLTERRA_CTRL_MODE | Control system mode | Battery |  | 0 | 8 |  |  |  | from 2025 |
| 22 10D4 | SOLTERRA_CHG_P | Battery charging power | Battery | kilowatts | 0 | 16 |  | 100 | -327.68 | from 2025 |
| 22 1619 | SOLTERRA_AC_P_TGT | AC target power | Battery | kilowatts | 0 | 16 |  | 100 | -327.68 | from 2025 |
| 22 1619 | SOLTERRA_AC_A_LIMIT | AC current limit | Battery | amps | 24 | 16 |  | 100 | -327.68 | from 2025 |
| 22 1619 | SOLTERRA_CHGR_OP | Charger operation status | Battery |  | 16 | 8 |  |  |  | from 2025 |
| 22 161C | SOLTERRA_CHG_V_TYPE | Charger supply voltage type | Battery |  | 0 | 8 |  |  |  | from 2025 |
| 22 161D | SOLTERRA_CHG_IN_P | Charger input power | Battery | kilowatts | 0 | 16 |  | 200 |  | from 2025 |
| 22 161E | SOLTERRA_CHGR_OUT_P | Charger output power | Battery | kilowatts | 0 | 16 |  | 200 |  | from 2025 |
| 22 161E | SOLTERRA_CHGR_OUT_P_TGT | Charger output power, target | Battery | kilowatts | 16 | 16 |  | 200 |  | from 2025 |
| 22 1625 | SOLTERRA_CHG_LID | Charging lid open | Doors | noyes | 14 | 1 |  |  |  | from 2025 |
| 22 1665 | SOLTERRA_AC_P_USABLE | AC usable power | Battery | kilowatts | 0 | 8 |  | 100 |  | from 2025 |
| 22 1666 | SOLTERRA_HLC | DC high level communication state | Battery | scalar | 0 | 8 |  |  |  | from 2025 |
| 22 1667 | SOLTERRA_CHG_STOP_REQ | Charge stop request code | Battery | scalar | 0 | 8 |  |  |  | from 2025 |
| 22 1669 | SOLTERRA_PISW | Plug-in switch status | Battery | scalar | 0 | 8 |  |  |  | from 2025 |
| 22 166A | SOLTERRA_DC_STA_P_MAX | DC charger maximum power | Battery | kilowatts | 0 | 16 |  | 100 |  | from 2025 |
| 22 166B | SOLTERRA_DC_STA_V | DC charger present voltage | Battery | volts | 0 | 16 |  |  |  | from 2025 |
| 22 166C | SOLTERRA_DC_STA_A | DC charger present current | Battery | amps | 0 | 16 |  |  |  | from 2025 |
| 22 166D | SOLTERRA_CHG_A_TGT | Target charging current | Battery | amps | 0 | 16 |  |  |  | from 2025 |
| 22 1679 | SOLTERRA_DC_STA_A_MAX | DC charger maximum current | Battery | amps | 0 | 16 |  |  |  | from 2025 |
| 22 1681 | SOLTERRA_DC_STA_V_MAX | DC charger maximum voltage | Battery | volts | 0 | 16 |  |  |  | from 2025 |
| 22 1684 | SOLTERRA_AC_OP | AC charging operation status | Battery |  | 0 | 8 |  |  |  | from 2025 |
| 22 1688 | SOLTERRA_CHG_OUTCOME | Last charge outcome code | Battery | scalar | 0 | 8 |  |  |  | from 2025 |
| 22 1692 | SOLTERRA_MY_ROOM | Cabin mode active while parked | Climate | noyes | 15 | 1 |  |  |  | from 2025 |
| 22 16A1 | SOLTERRA_CHG_P_PERMIT | Minimum permission power | Battery | kilowatts | 0 | 16 |  | 100 |  | from 2025 |
| 22 1738 | SOLTERRA_SOC_745 | State of charge, charging control | Battery | percent | 0 | 8 |  |  |  | from 2025 |
| 22 1739 | SOLTERRA_HVBAT_SOC_DISPLAY | Displayed HV battery charge | Battery | percent | 0 | 8 |  |  |  | from 2026 |
## 746 -> 74E (1 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1032 | SOLTERRA_STEER_ANGLE_746 | Steering wheel angle, v2 | Control | degrees | 0 | 8 | 5 |  |  | from 2025;to 2023 |
## 747 -> 74F (13 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 0103 | SOLTERRA_ODO_RAW | Odometer, in the cluster's unit | Trips | scalar | 8 | 24 |  |  |  | from 2026 |
| 22 0103 | SOLTERRA_ODO_UNIT | Odometer unit | Trips |  | 0 | 8 |  |  |  | from 2026 |
| 22 182E | SOLTERRA_HVBAT_CMU01_VOLT | HV battery module 01 voltage | Battery.Modules.01 | volts | 0 | 16 |  | 13107 |  | from 2026 |
| 22 182E | SOLTERRA_HVBAT_CMU02_VOLT | HV battery module 02 voltage | Battery.Modules.02 | volts | 16 | 16 |  | 13107 |  | from 2026 |
| 22 1D3E | SOLTERRA_CAP_1 | Full charge capacity 1 | Battery | ampereHours | 0 | 16 |  | 100 |  | from 2025 |
| 22 1D3E | SOLTERRA_CAP_2 | Full charge capacity 2 | Battery | ampereHours | 16 | 16 |  | 100 |  | from 2025 |
| 22 1D3E | SOLTERRA_CAP_3 | Full charge capacity 3 | Battery | ampereHours | 32 | 16 |  | 100 |  | from 2025 |
| 22 1D3E | SOLTERRA_CAP_4 | Full charge capacity 4 | Battery | ampereHours | 48 | 16 |  | 100 |  | from 2025 |
| 22 1D3E | SOLTERRA_CAP_5 | Full charge capacity 5 | Battery | ampereHours | 64 | 16 |  | 100 |  | from 2025 |
| 22 1D3E | SOLTERRA_CAP_6 | Full charge capacity 6 | Battery | ampereHours | 80 | 16 |  | 100 |  | from 2025 |
| 22 1D3E | SOLTERRA_CAP_7 | Full charge capacity 7 | Battery | ampereHours | 96 | 16 |  | 100 |  | from 2025 |
| 22 1D3E | SOLTERRA_CAP_8 | Full charge capacity 8 | Battery | ampereHours | 112 | 16 |  | 100 |  | from 2025 |
| 22 1F5B | SOLTERRA_SOC_747 | State of charge, battery ECU | Battery | percent | 0 | 8 |  | 2.55 |  | from 2025 |
## 750 -> 758 (12 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1004 | SOLTERRA_TT_1 | Front right tire temperature | Tires | celsius | 0 | 8 |  |  | -40 | from 2026 |
| 22 1004 | SOLTERRA_TT_2 | Front left tire temperature | Tires | celsius | 8 | 8 |  |  | -40 | from 2026 |
| 22 1004 | SOLTERRA_TT_3 | Rear right tire temperature | Tires | celsius | 16 | 8 |  |  | -40 | from 2026 |
| 22 1004 | SOLTERRA_TT_4 | Rear left tire temperature | Tires | celsius | 24 | 8 |  |  | -40 | from 2026 |
| 22 1005 | SOLTERRA_TP_1 | Rear left tire pressure | Tires | psi | 8 | 8 |  | 4.125 | -5.6969697 | from 2026 |
| 22 1005 | SOLTERRA_TP_2 | Front left tire pressure | Tires | psi | 24 | 8 |  | 4.125 | -5.6969697 | from 2026 |
| 22 1005 | SOLTERRA_TP_3 | Rear right tire pressure | Tires | psi | 40 | 8 |  | 4.125 | -5.6969697 | from 2026 |
| 22 1005 | SOLTERRA_TP_4 | Front right tire pressure | Tires | psi | 56 | 8 |  | 4.125 | -5.6969697 | from 2026 |
| 22 2021 | SOLTERRA_TID_1 | Tire 1 position | Tires |  | 0 | 8 |  |  |  | from 2026 |
| 22 2021 | SOLTERRA_TID_2 | Tire 2 position | Tires |  | 8 | 8 |  |  |  | from 2026 |
| 22 2021 | SOLTERRA_TID_3 | Tire 3 position | Tires |  | 16 | 8 |  |  |  | from 2026 |
| 22 2021 | SOLTERRA_TID_4 | Tire 4 position | Tires |  | 24 | 8 |  |  |  | from 2026 |
## 7A2 -> 7AA (1 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 10A1 | SOLTERRA_7A2_10A1_RAW | Body module 10A1 raw value | ECU | scalar | 0 | 8 |  |  |  | from 2025;to 2023 |
## 7B0 -> 7B8 (3 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1006 | SOLTERRA_MASTER_CYL_TEMP | Master cylinder sensor temperature | Brakes | celsius | 0 | 8 |  |  | -80 | from 2025 |
| 22 1045 | SOLTERRA_EPB | Parking brake actuator status | Brakes |  | 0 | 8 |  |  |  | from 2025 |
| 22 104C | SOLTERRA_BRAKE_STROKE | Brake pedal stroke | Control | millimeters | 0 | 8 |  |  |  | from 2025 |
## 7C4 -> 7CC (5 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 1001 | SOLTERRA_CABIN_T | Cabin temperature | Climate | celsius | 0 | 16 |  | 100 |  | from 2025 |
| 22 1002 | SOLTERRA_AAT_7C4 | Ambient temperature, climate | Climate | celsius | 0 | 16 |  | 100 |  | from 2025 |
| 22 1036 | SOLTERRA_HVAC_SET_RAW | Climate set point code | Climate | scalar | 0 | 8 |  |  |  | from 2025 |
| 22 1086 | SOLTERRA_HEATER_RAW | Electric heater power count | Climate | scalar | 0 | 16 |  |  |  | from 2025 |
| 22 2801 | SOLTERRA_BLOWER | Blower level | Climate | scalar | 0 | 8 |  |  |  | from 2025 |
## 7D2 -> 7DA (41 signals)

| Request | ID | Name | Group | Unit | bix | bits | mul | div | add | Years |
|---|---|---|---|---|---|---|---|---|---|---|
| 22 0103 | SOLTERRA_ODO_7D2_RAW | Odometer, in the cluster's unit | Trips | scalar | 8 | 24 |  |  |  | from 2025 |
| 22 0103 | SOLTERRA_ODO_7D2_UNIT | Odometer unit | Trips |  | 0 | 8 |  |  |  | from 2025 |
| 22 1004 | SOLTERRA_DRIVE_MODE | Drive mode | Drivetrain |  | 0 | 8 |  |  |  | from 2025;to 2023 |
| 22 1040 | SOLTERRA_TRANSAXLE_OIL_T | Transaxle oil temperature | Engine | celsius | 16 | 8 |  |  | -40 |  |
| 22 1060 | SOLTERRA_APP | Accelerator pedal position | Engine | percent | 0 | 8 |  | 2 |  | from 2025 |
| 22 1061 | SOLTERRA_SHIFT | Shift position | Transmission |  | 0 | 8 |  |  |  | from 2025 |
| 22 106C | SOLTERRA_HVBAT_SOC_MAX | Maximum HV battery charge | Battery | percent | 8 | 8 |  | 2 |  | from 2025 |
| 22 106C | SOLTERRA_HVBAT_SOC_MIN | Minimum HV battery charge | Battery | percent | 16 | 8 |  | 2 |  | from 2025 |
| 22 106E | SOLTERRA_HVAC_P | Climate power | Climate | kilowatts | 0 | 8 |  | 20 |  | from 2025 |
| 22 1075 | SOLTERRA_FR_WHEEL_VSS | Front right wheel speed | Movement | kilometersPerHour | 0 | 16 |  | 100 | -327.68 | from 2026 |
| 22 1075 | SOLTERRA_FL_WHEEL_VSS | Front left wheel speed | Movement | kilometersPerHour | 16 | 16 |  | 100 | -327.68 | from 2026 |
| 22 1075 | SOLTERRA_RR_WHEEL_VSS | Rear right wheel speed | Movement | kilometersPerHour | 32 | 16 |  | 100 | -327.68 | from 2026 |
| 22 1075 | SOLTERRA_RL_WHEEL_VSS | Rear left wheel speed | Movement | kilometersPerHour | 48 | 16 |  | 100 | -327.68 | from 2026 |
| 22 1076 | SOLTERRA_READY | Ready to drive | Drivetrain | noyes | 15 | 1 |  |  |  | from 2025 |
| 22 1087 | SOLTERRA_AWD_MODE | All-wheel drive mode | Drivetrain |  | 8 | 8 |  |  |  | from 2025 |
| 22 10A1 | SOLTERRA_RPM | Motor RPM | Engine | rpm | 0 | 16 |  |  | -32768 | from 2025 |
| 22 10A1 | SOLTERRA_TQ | Motor torque | Engine | newtonMeters | 48 | 16 |  | 8 | -4096 | from 2025 |
| 22 10A2 | SOLTERRA_RM_TQ_REQ | Rear motor torque, requested | Engine | newtonMeters | 0 | 16 |  |  | -32768 | from 2025 |
| 22 10A2 | SOLTERRA_RM_TQ | Rear motor torque | Engine | newtonMeters | 48 | 16 |  | 8 | -4096 | from 2025 |
| 22 10A6 | SOLTERRA_RM_INVRT_COOL_T | Rear motor inverter, coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 | from 2025 |
| 22 10A6 | SOLTERRA_M_INVRT_MAX_T | Motor inverter, maximum temperature | Engine | celsius | 16 | 8 |  |  | -40 | from 2025 |
| 22 10B2 | SOLTERRA_INVRT_COOLANT_T | Inverter coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 | from 2025 |
| 22 15E5 | SOLTERRA_12V_CAP | 12V battery full charge capacity | Electrical | ampereHours | 0 | 8 |  | 2 |  | from 2025 |
| 22 15E8 | SOLTERRA_12V_AH_IN | 12V battery charge, total | Electrical | ampereHours | 0 | 32 |  | 10 |  | from 2025 |
| 22 15E8 | SOLTERRA_12V_AH_OUT | 12V battery discharge, total | Electrical | ampereHours | 32 | 32 |  | 10 |  | from 2025 |
| 22 15E8 | SOLTERRA_READY_HOURS | Ready-on time, total | Stats | hours | 80 | 16 |  |  |  | from 2025 |
| 22 15EE | SOLTERRA_12V_V | 12V battery voltage | Battery | volts | 0 | 8 | 0.31448 |  | 0.0125 | from 2025 |
| 22 15F7 | SOLTERRA_12V_C | 12V battery current | Battery | amps | 0 | 16 | 38.147 | 10000 | -125 | from 2025 |
| 22 15F8 | SOLTERRA_12V_T | 12V battery temperature | Battery | celsius | 0 | 16 |  | 10 | -40 | from 2025 |
| 22 1609 | SOLTERRA_HVBAT_CHRG_V | HV battery charge voltage | Battery | volts | 0 | 16 |  | 10 |  | from 2025 |
| 22 1829 | SOLTERRA_HVBAT_MAX_T | HV battery maximum temperature | Battery | celsius | 0 | 8 |  |  | -50 | from 2025 |
| 22 182A | SOLTERRA_HVBAT_MIN_T | HV battery minimum temperature | Battery | celsius | 0 | 8 |  |  | -50 | from 2025 |
| 22 1F05 | SOLTERRA_COOL_T | Coolant temperature | Engine | celsius | 0 | 8 |  |  | -40 |  |
| 22 1F0D | SOLTERRA_VSS | Vehicle speed | Movement | kilometersPerHour | 0 | 8 |  |  |  | from 2026 |
| 22 1F46 | SOLTERRA_AAT | Ambient temperature | Engine | celsius | 0 | 8 |  |  | -40 | from 2025 |
| 22 1F49 | SOLTERRA_ACC_PEDAL_POS_1 | Accelerator pedal, position 1 | Control | percent | 0 | 8 | 100 | 255 |  | from 2025 |
| 22 1F4A | SOLTERRA_ACC_PEDAL_POS_2 | Accelerator pedal, position 2 | Control | percent | 0 | 8 | 100 | 255 |  | from 2025 |
| 22 1F5B | SOLTERRA_HVBAT_SOC | HV battery charge | Battery | percent | 0 | 8 | 100 | 255 |  | from 2026 |
| 22 1F9A | SOLTERRA_HVBAT_V | HV battery voltage | Battery | volts | 16 | 16 | 156.25 | 10000 |  | from 2025 |
| 22 1F9A | SOLTERRA_HVBAT_C | HV battery current | Battery | amps | 32 | 16 |  | 10 |  | from 2025 |
| 22 1FA6 | SOLTERRA_ODO_1FA6 | Odometer | Trips | kilometers | 0 | 32 |  | 10 |  | from 2025 |

## ECUs of the source
