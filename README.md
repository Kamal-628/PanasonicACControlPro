# Panasonic AC Control Pro

Native Android app (Kotlin, Jetpack Compose, Material 3, MVVM, Hilt, Room, DataStore, WorkManager, Glance widget, Quick Settings tile)
for a Panasonic split AC (**CS-NU18BKY5WX**, cooling-only) using the **MirAIe** cloud.

## Build status (read first)
- **Not built for Android in the authoring environment**: no Android SDK and no Google/Maven/Gradle network access there
  (every host returned a connection failure). **No APK is included, and none was faked.**
- What *was* verified: domain logic and the MirAIe protocol layer were compiled with the Kotlin compiler (2.0.21) and their checks run and pass
  (command encoding, payloads, status parsing, room-temperature decoding, profile ordering, scheduling maths, automation, energy maths).
  The Android UI/Hilt/Room/WorkManager code has only been statically reviewed – expect possibly a few compile errors on first build.
- **Never tested against a physical AC.** All control behaviour rests on community-documented protocol details.

## Build on Fedora (Android Studio)
```bash
sudo dnf install java-17-openjdk-devel unzip        # JDK 17
unzip PanasonicACControlPro-AndroidStudio.zip && cd PanasonicACControlPro
# Android SDK: install Android Studio (flatpak or tarball) and let it download SDK 35 + build-tools, or:
export ANDROID_HOME=$HOME/Android/Sdk               # must contain platforms;android-35
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew assembleDebug                             # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest                         # unit tests
```
Or in Android Studio: **File → Open** the folder, let Gradle sync, press **Run ▶**.
Install the APK: `adb install -r app/build/outputs/apk/debug/app-debug.apk` (or copy it to the phone and open it; allow "install unknown apps").
If you hit compile errors, paste them back and they can be fixed quickly.

## Using it
1. Starts in **Demo mode** (orange banner). Everything is simulated; results say "Demo only".
2. Settings → **MirAIe account**: e-mail or `+91…` mobile + password → *Sign in & test*. The AC must already be in your MirAIe app.
3. Home shows *Connected* when the cloud is reachable. Use Settings → Logs → **Capabilities / Diagnostics** if anything fails.
4. Widget: Widgets → Panasonic AC. Quick tile: add "AC". Both show last known state and toggle power.

## Supported controls (real command path – community-documented, unofficial)
| Control | Notes |
|---|---|
| Power, temperature 16–30 °C (clamped) | `ps`, `actmp` |
| Modes Cool, Dry, Fan, Auto | `acmd`. **Heat is shown disabled**: the model is cooling-only (`AcLimits.HEAT_SUPPORTED`) |
| Fan Auto/Quiet/Low/Medium/High | `acfs` |
| Eco, Powerful | `acem`, `acpm` (mutually exclusive; the other is switched off first) |
| Vertical louvre swing + positions 1–5 | `acvs`, sent as **integers** (firmware ignores strings). Enabled only if the AC reports it |
| Horizontal louvre swing + positions 1–5 | `achs`, **separate** from vertical. Enabled only if reported (many cooling-only units have none) |
| Display light, Clean, nanoe | `acdc`, `acec`, `acng`; enabled only if reported. Clean only works while the AC is off |
| Converti8 0/40–110 % | `cnv` — **experimental**: field documented by one source, value type unverified; enabled only if reported, success only if the status echoes it |
| Presets Default, Sleep, Eco, Turbo, Comfort, Dry, Away | Customise, reset, duplicate; custom profiles create/edit/duplicate/delete |
| AC ON/OFF timers | One-shot, sent to the AC (`actm`); cannot be read back, so the app shows its own record |
| Recurring and one-time schedules, sleep timer, rules | **Local (this phone, WorkManager)**, not MirAIe cloud; approximate timing, need internet; re-planned on time-zone change; notification on run/failure |

## Unavailable / not implemented (and why)
- **Beep sound**: the AC's status field `bzr` is documented, so the current value is shown **read-only** when reported. No verified command format exists, so no switch.
- **Auto Clean (scheduled/automatic)**: no verified command in any source found. "Clean" (`acec`) is the only verified clean function.
- **Heat**: cooling-only model. **Matter**: no public path for an Android app. **MirAIe cloud schedules / "Default profile"**: not implemented (semantics unverified).
- **Energy**: MirAIe energy readings are not verified/implemented. The Energy screen shows *measured AC-on time* (from reported status) and shows kWh/cost only if you enter an average wattage, labelled as an estimate.
- Reading timers back from status (field unknown).

## Reliability design
- One `AcRepository` picks the real or demo controller. Commands are **serialised** (one batch at a time); UI ignores taps while a command is pending.
- Temperature changes are debounced (700 ms) so slider/+/- bursts become one command.
- Offline: commands are not sent while the app believes it is offline; it probes once first.
- Auth: on a rejected session it logs in again once from the encrypted saved login, then retries. Publish has an 8 s timeout.
- Result states: **Confirmed** (status echoed the change), **Not confirmed** (sent, no echo), **Failed**, **Simulated** (demo). Optional features the AC never reported are skipped and the result says so.
- Database: Room v2 with an explicit migration (no destructive migration); your data is preserved.

## MirAIe authentication status
Password login follows the community flow (`auth.miraie.in` → `app.miraie.in`, MQTT `mqtt.miraie.in:8883`). A 2026 community fork reports MirAIe moved to
OAuth2; if login fails with "no accessToken" or HTTP errors, implement the OAuth2 flow in `MirAIeApi.login()`. Unverified assumptions: MQTT username = homeId /
password = access token, `/status` and `/connectionStatus` topic suffixes, per-field `ki` values (single source).

## Security
Login is stored in Android Keystore-backed EncryptedSharedPreferences; never in backups/exports/logs. Diagnostics masks tokens/passwords and is memory-only.
Android auto-backup is off. No secrets are hardcoded (the MirAIe `clientId` is a public app identifier used by community clients).

## Architecture
```
domain/  AcState, AcCommand, CommandResult, ProfileSpec, presets, pure logic (SleepPlanner, ScheduleTime, AutomationEngine, EnergyEstimator)
data/    AcRepository; miraie/ (MirAIeSpec, MirAIeProtocol, MirAIeApi, MirAIeController, DemoController, CredentialStore, DiagLog);
         db/ (Room v2), settings/ (DataStore), BackupManager, Notifier
work/    CommandWorker, ScheduleWorker, PollWorker, ScheduleManager, SleepManager, PollManager
ui/      Compose screens (Home, Airflow & features, Profiles, Schedules, Energy, Automation, Settings, Logs) + Hilt ViewModels; widget/; tile/
```
Battery: MQTT is open only while the app is visible; background work connects briefly, publishes, disconnects; the 15-min poll runs only while an automation rule is on.

## Known limitations
- No physical-device testing; community protocol may change or differ per firmware.
- Room temperature on firmware that packs it: fraction bytes ≤ 50 are indistinguishable from plain values and may read high.
- Louvre position numbering (which is "highest") is unverified.
- Multi-device: all devices in the account are listed; one is controlled at a time.
- Release minification is off (HiveMQ needs custom R8 rules).
