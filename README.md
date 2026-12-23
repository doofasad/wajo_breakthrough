# Breakthrough (wajo_breakthrough)

Breakthrough Android spike: a smart silent mode where VIP callers and quick
repeat callers ring through focus, everything else is silenced, and every
decision is logged with its reason.

This is the Phase 1 spike, not the final app. Its only job is to prove four
behaviours on a real phone before any larger build is committed to:

- [ ] An unknown caller is silenced while focus is on.
- [ ] A VIP caller rings through while focus is on.
- [ ] The same non-VIP number calling again within 3 minutes rings through on the second call.
- [ ] **The headline test:** with system Do Not Disturb ON and focus on, a VIP call still rings.

None of these is claimed done until tested on the phone and checked in the
in-app decision log. The first three were inherited from two earlier spike
repos (`wabi-breakthrough`, `instinct-breakthrough`); the fourth is the one
neither of them ever ran, and it is the behaviour the whole product promises.

## What this spike does differently

Built on what worked in the two predecessor spikes and fixing what did not:

| Lesson | Where it landed |
|---|---|
| Rules belong in a pure object with JVM tests | `Rules.kt`, 9 unit tests including the window edge and Indian number canonicalisation |
| A verdict you can trust needs its logic tested too | `Verdict.kt` is a pure engine with 11 unit tests, one per branch |
| Silence and diagnose are different jobs | `ScreeningService` decides; `WatchService` only observes and logs |
| "No calls logged" hides three different failures | `SERVICE created`, `SERVICE bound`, and `CALL screened` are logged separately, so a paper role, an unbound service, and a killed process are distinguishable |
| A lost screening role must not silently break the repeat window | The watch records a RINGING sighting as a call time, so the repeat rule survives |
| Android 11+ needs package visibility for the screening check | `<queries>` for the CallScreeningService intent is declared |
| Blocking disk writes inside the screening callback are a hazard | Storage uses `apply()` everywhere |
| The verdict must be on screen, not in a README | The app shows the current verdict and its evidence at the top of the main screen |

## How the spike works

- **Decision rules (`Rules.kt`, pure Kotlin, unit tested):** focus off = ring
  normally. Focus on = VIP rings, a repeat call from the same number within
  3 minutes rings, everything else (including withheld numbers) is silenced.
  Numbers canonicalise to their last 10 digits so +91, leading-zero, and bare
  forms compare equal.
- **Call screening service:** Android's `CallScreeningService` runs before the
  phone rings and applies the decision. Allowed calls ring normally; silenced
  calls are not allowed to ring, are not rejected (the caller can still reach
  voicemail), and still appear in the call log and missed-call notification.
- **Verdict engine (`Verdict.kt`, pure Kotlin, unit tested):** reads the
  evidence (role offered/held, service created/bound, calls screened, numbers
  readable, ringing seen by the permission-free path, watch alive) and states
  the one conclusion that matters, including the dead ends: an OEM that never
  binds the service, a carrier that withholds numbers, or a device without
  the role at all.
- **Watch service (diagnostic):** while focus is on, a foreground service logs
  telephony call state and the audio mode (no permission needed) as they
  change. Its log tells a missing screening role apart from a killed process:
  - `CALL` entry = the screening service ran and decided;
  - `PHONE`/`AUDIO` entry only = the call was seen, but screening did not run;
  - nothing at all = the process was killed (check battery settings).
- **On-device only:** VIP numbers, call times, and both logs live in the app's
  private storage. No account, no server, no analytics, no network permission
  declared at all, no contacts access (VIP numbers are typed in manually).

## Permissions the spike asks for

| Permission / role | Why |
|---|---|
| Call screening role (Android 10+) | Required before Android lets any app screen a call before it rings. Requested from the in-app setup checklist. |
| Do Not Disturb access | Checked in setup; later builds use it for focus/DND control. The spike's silencing comes from call screening. |
| Phone state (`READ_PHONE_STATE`) | Lets the watch log incoming numbers so test results are visible in the decision log. |
| Notifications (Android 13+) | Shows the focus notification while focus is on. |
| Battery settings (OEM-specific) | OEM battery savers can kill background components; the setup checklist links to the system battery screen. |

## Test it on the phone

1. Build the debug APK (see Build) and install it.
2. Open Breakthrough and complete the setup checklist:
   - set Breakthrough as the **call screening** app,
   - allow Do Not Disturb access,
   - grant the phone-state and notification permissions,
   - set battery to **unrestricted** for Breakthrough if your ROM offers it.
3. Add the test phone's number (the second phone you will call from) as a **VIP**.
4. Read the **What the spike found** card: it states the current verdict and
   the evidence behind it. Re-run test calls until it says *Working*.
5. Run the four tests with focus on, checking the **decision log** after each:
   - call from a number that is **not** a VIP and has not called recently - expect **SILENCE / unknown**;
   - call from the **VIP** number - expect **RING / vip**;
   - call **twice within 3 minutes** from a non-VIP number - first **SILENCE / unknown**, second **RING / repeat**;
   - turn **system Do Not Disturb on**, keep focus on, call from the VIP number - expect the ring to sound.
6. Turn focus off when done. The watch notification stops.

The app also has **simulation buttons** (unknown / VIP / repeat). Simulations
run the same decision rule and write to the same log, but they do not place a
real call and prove nothing about Android call screening. They only check the
rule logic.

## What each verdict means

| Evidence | Meaning |
|---|---|
| Role held, calls screened with numbers | The call half works. VIP and repeat breakthrough are buildable. |
| Role held, calls screened, all without numbers | The role is grantable but numbers are withheld by the carrier or the phone maker. VIP breakthrough cannot work; the product would be notification-only. |
| Role held, service created and bound, no call after a real call | Telecom binds the service but does not hand it calls. One reboot and retest; if it repeats, the OEM's call path is the problem. |
| Service created but never bound | The role is held on paper only. Reboot and retest. |
| Ringing seen by PHONE/AUDIO, screening silent | The phone reports calls but never routes them to the screening service: OEM blocked. |
| Nothing logged, watch running | The process is alive; make a test call and check again. |
| Nothing logged, watch not running | Reopen the app so the watch starts, then make a test call. |
| Device does not offer the role | The call half is impossible on this device; notification-only product. |

## Build

Requirements: JDK 17 and the Android SDK (API 35). Built against Gradle 8.7,
Android Gradle Plugin 8.6.1, Kotlin 2.0.21, Jetpack Compose (Material 3).

The Gradle wrapper JAR is not committed (binaries in git are a bad habit).
Android Studio handles it on open, or generate it once:

```bash
gradle wrapper --gradle-version 8.7   # if you have Gradle installed
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The unit tests (20, all JVM) run with no device attached:

```bash
./gradlew :app:testDebugUnitTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
`local.properties` (SDK path) is git-ignored and must be created locally or by
Android Studio. No keystores are committed; debug builds sign with the local
debug key.

## Layout

- `app/src/main/java/com/wajo/breakthrough/Rules.kt` - pure decision rules + number matching.
- `.../Verdict.kt` - pure verdict engine over `SpikeFacts`.
- `.../ScreeningService.kt` - applies decisions to real calls, logs screening events.
- `.../WatchService.kt` - foreground observer used for spike diagnostics; records RINGING sightings.
- `.../SpikeStore.kt` - VIPs, focus flag, call times, decision log, event log (on-device only).
- `.../MainActivity.kt` - verdict card, setup checklist, focus toggle, VIP list, simulations, logs.
- `app/src/test/.../RulesTest.kt`, `.../VerdictTest.kt` - JVM unit tests.

## Known limitations of the spike

- Call screening needs the user-granted screening role; if the phone does not
  offer it to a sideloaded debug build, the call tests cannot pass yet and the
  verdict card will say so.
- Silencing here means "not allowed to ring, not rejected" via call screening,
  with system DND off. If a phone still shows a silent incoming-call screen,
  switch that branch to `setSilenceCall(true)` or to disallow/reject and
  re-test. The verdict comes from the phone.
- The DND-on VIP test is the real product claim. If DND-on blocks the VIP
  ring even with screening allowing the call, the next build must drive DND
  policy itself (priority-category calls from VIPs) instead of relying on
  screening alone. That experiment is what this spike exists to run.
- No calendar modes, app rules, contacts picker, quick-settings tile, reboot
  restore, notification digest, or billing yet. Those belong to the MVP only
  if the spike passes on the phone.
- Debug builds are for sideload testing only, not Play Store release; Play
  review of the screening role and the notification digest comes later.

## Licence

MIT.
