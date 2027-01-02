# CarPulse

The files under `upstream/` come from [CarPulse by surtaeff and contributors](https://github.com/surtaeff/subaru-ssm-dashboard).
They are distributed under the [GNU General Public License, version 3](upstream/LICENSE).
The exact revision, source paths, destination paths and Git object IDs are recorded in [carpulse.json](carpulse.json).

SubiDash Light changed two files on 2027-01-02. The copy of `ssm/RomRaider.kt` contains the standalone
`RrExpr` class. The copy of `RomEditTest.kt` omits the CarPulse add-on visibility test. The changes are
recorded in [carpulse-patches.json](carpulse-patches.json). The original source comments and attributions
are retained in the imported components. The application adapters and the simulator are separate Light code.

The Light timing-pull layer adapts the nearest-cell and deepest-event behavior of CarPulse
`rom/RomKnock.kt` at v1.0-beta53. The Light implementation excludes out-of-range events and
separates manual viewing from ROM hash matches. The virtual trial and recovery screens follow
the interaction in `ecuflash/FlashSession.kt`, `FlashRules.kt`, `FlashShelf.kt` and `ui/EcuFlashUi.kt`.
The corresponding Light files and checks are listed in [carpulse-adapters.json](carpulse-adapters.json).

The Light USB identity screen and local BIN checks use the adapter and chip combinations described
in CarPulse beta53 `FlashPick.kt`, `FlashWires.kt`, `EcuChip.kt`, `RomStore.kt` and `FlashRules.kt`.
Light uses its own diagnostic sessions for standard SSM and OBD-II identity reads. File checks
operate on local documents only.

## Android ECU driver · 2027-01-02

[carpulse-driver.json](carpulse-driver.json) records the separate CarPulse v1.0-beta53 import.
The paths are the same in both repositories. The Git object IDs identify the original sources.
The Kotlin driver in `app/src/main/java/kg/forester/sg/ecuflash/` comes from the same GPL-3.0
revision as the editor. Light changed the following files on 2027-01-02.

- `FlashWires.kt` adapts the serial reader and OpenPort to the Android libraries used by Light.
- `FlashSession.kt` reads a fresh backup, checks operating conditions and binds recovery to the recorded plan.
- `FlashShelf.kt` records adapter details and the permitted blocks in a checksummed journal.
- `Kernel.kt` limits retries to the confirmed block list.

The separate Light implementation under `com/o2z/subidash/light/` owns Android service lifetime,
adapter selection, diagnostics, backup import, library integration, the confirmation UI and recovery.
It does not include the CarPulse application or its store.
The ECU driver messages in `app/src/main/assets/i18n/en.tsv` include English translations from
the corresponding sections of the CarPulse file at the same path (Git blob
`6ad55dcb65c63cd383f3046ceaf2dc651a7f4ab0`).

The three **FastECU** RAM programs in `app/src/main/assets/ecuflash/` were copied byte for byte
from that CarPulse revision. See [CarPulse credits](https://github.com/surtaeff/subaru-ssm-dashboard/blob/v1.0-beta53/README.md),
[FastECU](https://github.com/miikasyvanen/FastECU),
[FastECU-kernels](https://github.com/miikasyvanen/FastECU-kernels) and
[the asset inventory](carpulse-driver.json). The project owner has confirmed that permission to
redistribute these three binaries has been obtained. Their exact upstream build revisions remain
unverified; the permission confirmation does not establish which source revision produced each
binary. No vehicle ROMs or ECUFlash XML definitions are included.
