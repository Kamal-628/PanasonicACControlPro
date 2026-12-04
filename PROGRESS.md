# Progress log

## Final phase (session 4)
### Done
- [x] Inspected project; kept architecture. Verified vs unverified commands documented in README.
- [x] Controls: power, temp (clamped 16–30), Cool/Dry/Fan/Auto, fan 5 speeds, Eco, Powerful, vertical + horizontal louvre (separate, integer values), display, Clean, nanoe, Converti8 (experimental, gated).
- [x] Beep: status field `bzr` verified → read-only indicator; command unverified → no control. Auto Clean: no verified command → unavailable.
- [x] Reliability: command queue, tap guard, debounce, offline probe, re-login retry, timeouts, honest result states.
- [x] Profiles: Default/Sleep/Eco/Turbo + others; customise, reset, duplicate, create, edit, delete.
- [x] Schedules: recurring + one-time (Room migration 1→2, non-destructive), notifications on run/failure, time-zone re-plan; cloud one-shot ON/OFF timers.
- [x] Energy: no invented values – measured runtime; kWh/cost only with user-entered wattage.
- [x] Diagnostics: command history, automation history, **Capabilities** tab, masked protocol log.
- [x] UI: deep-navy theme, dial, Home, Airflow & features, Profiles, status line (pending/confirmed).
- [x] Gradle wrapper (gradlew + jar, Gradle 8.9) added.
- [x] Tests written (`LogicTest.kt`); pure logic + protocol checks compiled with kotlinc and PASS (31 assertions across runners).

### Blocked / not done
- [ ] `./gradlew assembleDebug` — **blocked**: no Android SDK / Google Maven / Gradle distribution reachable in the authoring sandbox. No APK exists.
- [ ] JUnit/Hilt/Room/Compose code never compiled; ViewModel/repository tests not written (need Android toolchain).
- [ ] Physical-AC testing; OAuth2 login if password login fails; cloud schedules; Default profile; timer read-back; Auto Clean; beep command; screenshots-based UI polish (none supplied).

### Next steps (on your Fedora PC)
1. `echo "sdk.dir=$HOME/Android/Sdk" > local.properties && ./gradlew assembleDebug`
2. Paste any compile errors back; fix; then `./gradlew testDebugUnitTest`.
3. Sign in, open Settings → Logs → Capabilities to see which optional features your AC reports; check Diagnostics if login fails.
