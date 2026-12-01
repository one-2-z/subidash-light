# SubiDash Light

[Русский](README.ru.md) · English

A lightweight Android dashboard for Subaru cars. It reads live data from the engine ECU and the automatic gearbox over the car's diagnostic port and shows it on the head unit's screen: gauges, warnings, fault codes, fuel use and a built-in media player.

> **Based on [CarPulse](https://github.com/surtaeff/subaru-ssm-dashboard)** (GPL-3.0, formerly Subaru Dashboard). SubiDash Light started as a fork of it and is now a separate app with its own development: it is not kept in step with the original. See [Credits](#credits).

## Key features

- **Live ECU data over SSM** through a KKL (FTDI) cable on the K-line, a Tactrix OpenPort, or an ELM327 adapter (Bluetooth, Wi-Fi or USB). Standard OBD-II for other cars.
- **Engine watch:** coolant and oil temperature, warm-up (also with a colder thermostat), knock (IAM, FBKC, FLKC), mixture, idle, cooling, battery and alternator. A warning appears when a value leaves its normal range.
- **Gearbox:** ATF temperature, slip and the data of the automatic transmission unit.
- **Fault codes:** read and clear for the engine and the gearbox, with descriptions.
- **Warm idle check:** half a minute of idle against the factory values of the engine, with a list of what is still missing when the check does not start.
- **Dashboards:** a home screen with gauges in several designs, a free layout, your own screen, and a presets mechanism. «Replace» a card in one tap.
- **Trips and fuel:** trip log, consumption, refills, maintenance reminders.
- **Media:** own player with an equalizer (or the head unit's own one), Bluetooth audio, Yandex Music, FM radio and a mini map.
- **Extra sensors and displays:** SensorBox on an Arduino or ESP32 (ESP32-S3, ESP32-C3 SuperMini) with OLED, LCD, TM1637 and ST7735 displays, and USB colour screens.
- **Head unit friendly:** it can be the unit's home screen, starts together with it, adapts to 1024×600 and 1280×720 screens and works on a phone in landscape.
- **Optional log sending to the developer** (off by default, you see exactly what is sent) and **updates from GitHub releases** with a SHA-256 check.
- **Russian and English** interface, demo mode to try it without a car.
- **Small:** about 12 MB.

### What is not in Light

Compared with CarPulse, Light has no 3D car and 3D engine, voice control, built-in video, torrents, tyre pressure sensors, performance measurements (dyno, laps), internet radio and the pre-1999 SSM1 protocol. They were left out on purpose to keep the app small and calm.

## Requirements

- Android 7.0 or later (minSdk 24). Tested on an Android 9 head unit.
- A Subaru with a diagnostic port, and a cable or adapter from the list above. A KKL (FTDI) cable is the most reliable link for live data.

Tested on a Subaru Legacy 2.5i 2008 (K-line). Reports from other models are welcome in [Issues](https://github.com/one-2-z/subidash-light/issues).

## Install and update

1. Download the latest `subidash-light-<version>.apk` from [Releases](https://github.com/one-2-z/subidash-light/releases).
2. Check it against the `sha256` in the release notes:
   ```
   sha256sum subidash-light-<version>.apk
   ```
3. Install it on the head unit (allow installs from this source).

Later you can update from inside the app: **Settings → System → App update**. The app takes the newest release, checks the file against the SHA-256 and hands it to the system installer. Your data stays: new versions are signed with the same key. SubiDash Light has its own application id (`com.o2z.subidash.light`), so it installs next to CarPulse and does not replace it.

## Safety

Use the app with the car stationary or with a passenger. Warnings are advisory and do not replace a check in a workshop.

## Build

- Kotlin, Jetpack Compose (Material 3), Android Gradle Plugin 9.2, Gradle 9.4.1, JDK 17.
- `./gradlew assembleRelease` builds the APK, `./gradlew test` runs the unit tests. A Docker recipe is in [BUILD_DOCKER_AGP9.md](BUILD_DOCKER_AGP9.md).
- The release is signed with the key given by the `SUBARU_RELEASE_STORE`, `SUBARU_RELEASE_ALIAS` and `SUBARU_RELEASE_PASSWORD` properties.

### Publishing a release

Attach `subidash-light-<version>.apk` to a GitHub release (tag `v<version>`) and put one line in the notes: `sha256: <64 hex characters>`. The in-app update refuses a release without a checksum.

## Credits

- Based on [CarPulse](https://github.com/surtaeff/subaru-ssm-dashboard) by its author and contributors, GPL-3.0.
- Data of the vehicle databases: OBDb (CC BY-SA 4.0) and obdex (CC0); their licences are shown in the app.

## Licence

GPL-3.0, see [LICENSE](LICENSE).
