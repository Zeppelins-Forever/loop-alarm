# Building LoopAlarm

This guide takes you from a fresh computer to an APK on your phone, on Windows, Linux or macOS.
You don't need Android Studio. The whole build is one Gradle command, and every tool and library version is pinned in the repository.

- [1. What you need](#1-what-you-need)
- [2. Setup on Windows](#2-setup-on-windows)
- [3. Setup on Linux](#3-setup-on-linux)
- [4. Setup on macOS](#4-setup-on-macos)
- [5. Building](#5-building)
- [6. Release signing (keep this key safe)](#6-release-signing-keep-this-key-safe)
- [7. Installing on a phone](#7-installing-on-a-phone)
- [8. First run on a new phone](#8-first-run-on-a-new-phone)
- [9. Testing on a real phone](#9-testing-on-a-real-phone)
- [10. Project layout](#10-project-layout)
- [11. Upgrading versions safely](#11-upgrading-versions-safely)
- [12. Things to keep in mind](#12-things-to-keep-in-mind)
- [13. Publishing on Google Play later](#13-publishing-on-google-play-later)
- [14. Troubleshooting](#14-troubleshooting)
- [15. Publishing the source on GitHub](#15-publishing-the-source-on-github)

---

## 1. What you need

| Tool | Version | Notes |
|---|---|---|
| JDK | **17, 21 or 25** (21 recommended) | Builds were verified on all three. Temurin is a good free build; Oracle Java works too. |
| Android SDK command-line tools | latest | Provides `sdkmanager`. Android Studio installs these too. |
| Android SDK packages | `platforms;android-37.2`, `build-tools;37.0.0`, `platform-tools` | Installed with `sdkmanager` (step-by-step below). |
| Gradle | **don't install it** | The project's `gradlew` / `gradlew.bat` downloads the exact Gradle version (9.9.3) and verifies its checksum. |
| Disk | ~3 GB | SDK + Gradle caches. |
| Internet | first build only | Downloads Gradle and libraries from Google and Maven Central. Later builds work offline. |

Everything else (Kotlin, Compose, Media3 and so on) is downloaded by Gradle at the exact versions listed in `gradle/libs.versions.toml`.

**Already have Android Studio?** Open the folder in Android Studio once, let it offer to install the missing SDK packages, then skip to [5. Building](#5-building). Studio's bundled JDK works.

---

## 2. Setup on Windows

All commands are for **PowerShell**.

**Step 1: install a JDK** (skip this if `java -version` already shows 17, 21 or 25).

```powershell
winget install EclipseAdoptium.Temurin.21.JDK
```

Close and reopen PowerShell, then check:

```powershell
java -version      # should say 21.x
```

If `java -version` shows a version older than 17, or one newer than 25, point the build at JDK 21 for this user:

```powershell
$jdk = (Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory | Where-Object Name -like "jdk-21*" | Select-Object -First 1).FullName
[Environment]::SetEnvironmentVariable("JAVA_HOME", $jdk, "User")
```

Then reopen PowerShell. Gradle uses `JAVA_HOME` when it's set.

**Step 2: install the Android command-line tools.**

1. Download "Command line tools only" for Windows from <https://developer.android.com/studio#command-tools>. The file is named like `commandlinetools-win-XXXXXXXX_latest.zip`.
2. Unpack it so the folder layout is exactly this. The extra `latest` level matters:

```powershell
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
New-Item -ItemType Directory -Force "$sdk\cmdline-tools" | Out-Null
Expand-Archive "$HOME\Downloads\commandlinetools-win-*_latest.zip" -DestinationPath "$sdk\cmdline-tools\tmp"
Move-Item "$sdk\cmdline-tools\tmp\cmdline-tools" "$sdk\cmdline-tools\latest"
Remove-Item "$sdk\cmdline-tools\tmp"
```

3. Tell tools where the SDK is (permanently, for your user):

```powershell
[Environment]::SetEnvironmentVariable("ANDROID_HOME", "$env:LOCALAPPDATA\Android\Sdk", "User")
```

Reopen PowerShell.

**Step 3: install the SDK packages and accept the licences.**

```powershell
& "$env:ANDROID_HOME\cmdline-tools\latest\bin\sdkmanager.bat" --licenses        # answer y to each
& "$env:ANDROID_HOME\cmdline-tools\latest\bin\sdkmanager.bat" "platform-tools" "platforms;android-37.2" "build-tools;37.0.0"
```

> Newer command-line tools print a notice that `sdkmanager` is deprecated in favour of `android sdk`. `sdkmanager` still works, so the commands above are fine.

**Step 4 (optional): add `adb` to PATH,** for installing builds over USB:

```powershell
$pt = "$env:LOCALAPPDATA\Android\Sdk\platform-tools"
[Environment]::SetEnvironmentVariable("Path", [Environment]::GetEnvironmentVariable("Path","User") + ";$pt", "User")
```

**Then build:** see [5. Building](#5-building). On Windows use `.\gradlew.bat` instead of `./gradlew`.

> Windows tips: keep the project in a short path without spaces (e.g. `C:\Users\you\Documents\Code\Android\LoopAlarm` is fine). If builds are very slow, exclude the project folder and `%USERPROFILE%\.gradle` from real-time antivirus scanning.

---

## 3. Setup on Linux

**Step 1: install JDK 21.**

```bash
# Debian / Ubuntu
sudo apt install openjdk-21-jdk
# Fedora
sudo dnf install java-21-openjdk-devel
# Arch
sudo pacman -S jdk21-openjdk
java -version
```

**Step 2: install the command-line tools.** Download the Linux zip from <https://developer.android.com/studio#command-tools>, then:

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
mkdir -p "$ANDROID_HOME/cmdline-tools"
unzip ~/Downloads/commandlinetools-linux-*_latest.zip -d "$ANDROID_HOME/cmdline-tools"
mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
```

Make it permanent by adding these lines to `~/.bashrc` (or your shell's equivalent):

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools"
```

**Step 3: install the SDK packages.**

```bash
yes | sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-37.2" "build-tools;37.0.0"
```

**Step 4 (optional), for USB installs:** on most distros `adb` works out of the box. On some you need the `android-udev-rules` package so your user can access the phone.

---

## 4. Setup on macOS

With [Homebrew](https://brew.sh):

```bash
brew install --cask temurin@21
brew install --cask android-commandlinetools
```

Add to `~/.zshrc`:

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
export ANDROID_HOME="$(brew --prefix)/share/android-commandlinetools"
export PATH="$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools"
```

Open a new terminal, then:

```bash
yes | sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-37.2" "build-tools;37.0.0"
```

Both Apple Silicon and Intel Macs work.

---

## 5. Building

Run these from the project folder. (Windows: `.\gradlew.bat` instead of `./gradlew`.)

```bash
./gradlew test               # all automated tests (logic + simulated-Android tests)
./gradlew assembleDebug      # debug APK
./gradlew assembleRelease    # signed, minified release APK (needs keystore.properties, see section 6)
./gradlew lint               # Android lint; the build fails on lint errors
./gradlew clean              # delete build output
```

The first build downloads Gradle and the libraries, which takes a few minutes. Later builds take seconds to a minute.

**Where the APKs end up:**

- Debug: `app/build/outputs/apk/debug/app-debug.apk`. Its package is `com.cornetum.loopalarm.debug` and it shows up as a separate app, so you can keep the release version installed alongside it.
- Release: `app/build/outputs/apk/release/app-release.apk`. Package `com.cornetum.loopalarm`. About 4 MB.

**"SDK location not found"?** Either set `ANDROID_HOME` as above, or create a file `local.properties` in the project folder containing one line:

```
# Windows: backslashes and the colon must be escaped
sdk.dir=C\:\\Users\\you\\AppData\\Local\\Android\\Sdk
# Linux/macOS
sdk.dir=/home/you/Android/Sdk
```

`local.properties` is machine-specific and git-ignored.

**What the tests cover:** `./gradlew test` runs these suites.

- `core/CoreTest`: scheduling maths (including daylight-saving changes), random pool picking and weights, the bulk creator, volume steps, and the save-file format.
- `system/SystemTest`: runs in Robolectric, a simulated Android on your PC. It covers alarm registration with the OS, firing, "newest alarm wins", missed-alarm reports, upcoming notifications, Skip and Undo, reboot re-scheduling, the ringing service (snooze, and falling back when a sound file is gone), and recovering from a corrupt save file.

- `ui/ScreenshotTest`: renders every screen to `app/build/screenshots/*.png` so you can look at layouts without a phone. It isn't pass/fail. Run it on its own with `./gradlew testDebugUnitTest --tests '*ScreenshotTest*'`.

The first `test` run downloads a ~220 MB simulated Android image once (cached afterwards). None of this replaces testing on a real phone (section 9).

---

## 6. Release signing (keep this key safe)

Android only installs an update over an existing app if both are **signed with the same key**. If the key is lost, the only way forward is to uninstall the app, which deletes all its alarms and sounds, and install a build signed with a new key. If the app is ever on Google Play, the key matters even more.

The build reads signing details from `keystore.properties` in the project root:

```properties
storeFile=signing/loopalarm-release.jks
storePassword=...
keyAlias=loopalarm
keyPassword=...
```

Both `keystore.properties` and `signing/` are in `.gitignore` and must **never** be committed.

> ### ⚠️ Back up the key now
> Copy **both** `signing/loopalarm-release.jks` and `keystore.properties` (it holds the password) to two places outside this folder: for example a password manager that supports file attachments, plus an offline USB drive. Without them, future versions can't be installed as updates.

**Making a new key** (only if you're starting fresh, or on a fork):

```bash
keytool -genkeypair -v -keystore signing/loopalarm-release.jks -storetype PKCS12 \
  -alias loopalarm -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=LoopAlarm"
```

`keytool` comes with the JDK. Then write `keystore.properties` as above.

If `keystore.properties` is missing, `assembleRelease` still builds but produces an **unsigned** APK that phones refuse to install. Debug builds are always signed automatically with a per-computer debug key.

---

## 7. Installing on a phone

**Option A: copy and tap (no cable tools).**

1. Copy the APK to the phone by USB file transfer, cloud drive, email or similar.
2. On the phone, open it from the Files app.
3. Allow "Install unknown apps" for that Files app when Android asks.

**Option B: over USB with adb (fastest for repeated testing).**

1. On the phone, open Settings → About phone and tap **Build number** 7 times. This enables Developer options.
2. Go to Settings → System → Developer options and turn on **USB debugging**.
3. Connect the cable and accept the "Allow USB debugging?" prompt on the phone.
4. Run:

```bash
adb devices                                   # the phone should be listed as "device"
adb install -r app/build/outputs/apk/release/app-release.apk
```

`-r` replaces an existing install and keeps its data. That only works if the new APK is signed with the same key (section 6).

---

## 8. First run on a new phone

1. Open LoopAlarm and allow notifications.
2. Go to **Settings → Setup check**. Fix every red item, and ideally the yellow ones. Each row has a button that opens the right Android settings page. The screen also shows advice for your phone's brand (Samsung, Xiaomi, OnePlus and others add their own battery killers).
3. Tap **Test alarm in 30 seconds**, lock the phone, and wait. The alarm screen should appear over the lock screen and play sound.
4. Under **Settings → Alarm volume**, choose the locked volume.

---

## 9. Testing on a real phone

The automated tests can't check the lock screen, real audio, or what a manufacturer's battery manager does. Work through this list on each phone model you care about, and again after big Android updates.

**Basic**

- [ ] Test alarm (Setup check) rings over the lock screen with the screen off.
- [ ] Snooze, Dismiss, and the snooze-length chips all work. A snoozed alarm comes back.
- [ ] With the phone unlocked and in another app, an alarm shows as a heads-up notification with Snooze/Dismiss.
- [ ] Auto-silence: an alarm left ringing stops after the set time (default 5 min).
- [ ] A new alarm firing while one rings replaces it with the new sound.
- [ ] Pools: several rings in a row never repeat the previous sound when the pool has more than one.

**Volume**

- [ ] Lower the alarm volume with the phone's volume panel before an alarm. It rings at the locked level.
- [ ] While ringing, volume keys do nothing until "Unlock volume" is tapped, then they and the slider work.
- [ ] A per-alarm custom volume overrides the app-wide lock.
- [ ] Sound gain above 100% is audibly louder on a quiet file.

**Reliability**

- [ ] **Reboot before unlocking:** set an alarm 5 min ahead, restart the phone, and **don't enter the PIN**. The alarm must still ring (imported and built-in sounds play; linked and phone sounds fall back to the built-in sound).
- [ ] Doze: with the phone connected over adb, run `adb shell dumpsys deviceidle force-idle`, then wait for an alarm. Afterwards run `adb shell dumpsys deviceidle unforce`.
- [ ] Leave the phone untouched overnight with a morning alarm (the real test).
- [ ] Change the time zone. Alarms keep their local time.
- [ ] Skip an upcoming alarm from its notification, then Undo.
- [ ] Remove the imported file's original: the imported copy still plays. Delete a *linked* file: the alarm falls back to the built-in sound and the alarm screen says so.

**Android 17 background-audio rules**

```bash
adb shell cmd audio set-enable-hardening enable   # strictest mode, stricter than real life for alarm apps
# ... run the test alarm, check it's audible ...
adb shell cmd audio set-enable-hardening disable
```

**Debug-build test hooks.** Debug builds include a small receiver (`app/src/debug/…/DebugHooks.kt`) that adb can trigger even while the phone is locked. It doesn't exist in release builds, and only adb or the system can call it:

```bash
H=com.cornetum.loopalarm.debug/com.cornetum.loopalarm.debug.DebugHooks
adb shell am broadcast -n $H -a test_alarm --ei seconds 20            # ring in 20 s
adb shell am broadcast -n $H -a add_alarm --ei minutes 30 --es label Gym   # one-time alarm 30 min from now
adb shell am broadcast -n $H -a skip_all                              # "I'm awake"
adb shell am broadcast -n $H -a clear                                 # delete all alarms and snoozes
adb shell am broadcast -n $H -a set_lock --ei percent 100             # volume lock for tests (0 = off)
```

(PowerShell: use `$H = "…"` and `$H` instead of `H=…` and `$H`.)

**Useful adb commands while testing**

```bash
adb logcat -s LoopAlarm.Ring LoopAlarm.Scheduler LoopAlarm.Volume LoopAlarm.Store LoopAlarm.Sounds
adb shell dumpsys alarm | grep -A4 loopalarm            # is the next alarm registered?
adb shell dumpsys audio | grep STREAM_ALARM              # who changed the alarm volume, and when
adb shell dumpsys activity services RingService          # is the ringing service running?
```

---

## 10. Project layout

```
app/src/main/java/com/cornetum/loopalarm/
  core/      Pure Kotlin, no Android imports: data model, scheduling maths, pool picker,
             bulk creator, volume rules. Unit-tested on the PC.
  data/      Store: the single JSON save file (device-protected storage, atomic writes).
  system/    Android integration:
             Scheduler      the ONLY place alarms are registered with Android (sync())
             AlarmReceiver  wake-ups and notification buttons
             RingService    plays the ringing alarm (foreground service), volume lock, fallbacks
             Notifications, UpcomingNotifier, VolumeGuard, SoundLibrary, Health (Setup check)
  ui/        Jetpack Compose screens (Alarms, Sounds, Pools, Settings, editors, ring screen)
app/src/test/  CoreTest (pure logic), SystemTest (Robolectric), ScreenshotTest (renders screens)
app/src/main/res/raw/  three built-in alarm sounds (generated tones, no licensing issues)
gradle/libs.versions.toml  every version, in one place
```

**The rules that keep it reliable:**

1. Every change to alarms goes through `Store.update { … }`, which saves and then calls `Scheduler.sync()`. `sync()` recomputes everything from scratch, so calling it too often is harmless and forgetting a special case is hard.
2. Each alarm stores an `anchor` time: "everything at or before this has been dealt with". The next ring is simply the first occurrence after the anchor. Ringing, skipping and missing an alarm all just move the anchor.
3. The ringing service always has something to play: chosen sound → built-in sound → the phone's default alarm tone, with vibration alongside.

---

## 11. Upgrading versions safely

All versions are in `gradle/libs.versions.toml`, and the Gradle version is in `gradle/wrapper/gradle-wrapper.properties`.

1. Change **one** thing at a time, for example just the Compose BOM.
2. Run `./gradlew clean test assembleDebug assembleRelease lint`.
3. Install on a phone and run the basic tests in section 9.
4. Commit.

**Upgrading Gradle itself** (pins the checksum too):

```bash
./gradlew wrapper --gradle-version X.Y.Z --gradle-distribution-sha256-sum <sha256 from https://gradle.org/release-checksums/>
```

**Known sensitive spots:**

- **Media3:** `setAudioSessionId` is marked "unstable API" in Media3, and the app opts in to it (in `RingService` and `PreviewPlayer`). It's only needed for gain above 100%. If an upgrade breaks it, the simplest fix is to cap gain at 100%.
- **AGP 9 "built-in Kotlin":** the Android Gradle plugin compiles Kotlin itself. The Kotlin version comes from the `kotlin` entry, through the Compose and serialization plugins.
- **compileSdk 37.2:** recent Compose versions require compiling against API 37.1 or newer. compileSdk only controls which APIs the code can *see*; it doesn't change app behaviour.

---

## 12. Things to keep in mind

- **targetSdk is 36 on purpose.** Android 17 (API 37) adds background-audio rules. Apps that *target* 37 face a stricter version for audio played from a service started in the background. Alarm apps with the exact-alarm permission are exempt for alarm audio, but this needs testing on a real Android 17 phone before targetSdk goes up. When you raise it, test with the hardening command in section 9 and a real overnight alarm.
- **minSdk is 31 (Android 12).** Raising it to 33 would remove a couple of small version checks.
- **No internet permission.** The app never goes online. (Media3 adds `ACCESS_NETWORK_STATE`, which can only check whether a network exists.) Alarms and sounds live only on the phone, and uninstalling deletes them. Backups are deliberately off (see `res/xml/data_extraction_rules.xml`). An export/import feature would be the right way to move between phones.
- **Force stop** (Android Settings → Apps → LoopAlarm → Force stop) cancels all alarms until the app is opened again. That's how Android works; no app can prevent it.
- **Volume steps:** a phone's alarm volume has only 7–15 steps, and the lowest is often 1, not 0. That's why sliders show "Step 5 of 7".
- **Release builds are minified (R8).** If something works in debug but not release, check `app/proguard-rules.pro`. The data model is kept un-renamed there.

---

## 13. Publishing on Google Play later

The app is written to fit Play policy, but these are the steps you'll meet:

- **Build an App Bundle:** `./gradlew bundleRelease` gives `app/build/outputs/bundle/release/app-release.aab`. Enrol in Play App Signing; your current key then becomes the *upload* key.
- **Declarations in Play Console:**
  - Exact alarms (`USE_EXACT_ALARM`): declare the app as an alarm clock app.
  - Full-screen intent: alarm functionality.
  - Foreground service type `systemExempted`: describe it as "continuing an alarm that is ringing".
  - `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`: justify it as an alarm app whose core function breaks if delayed. If a reviewer pushes back, change the Setup check button to open the battery settings list instead (`Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`) and drop the permission.
- **Data safety form:** no data collected or shared.
- **Target API:** Play requires a recent targetSdk each year, so plan the 36 → 37 move (section 12) before Play's deadline.
- **Package name:** `com.cornetum.loopalarm` is permanent once published.

---

## 14. Troubleshooting

| Problem | Fix |
|---|---|
| `SDK location not found` | Set `ANDROID_HOME`, or create `local.properties` (section 5). |
| `Failed to find target with hash string 'android-37.2'` or `Failed to install the following SDK components` | Run the `sdkmanager` line from your OS section. |
| Licence errors | `sdkmanager --licenses` and answer `y`. |
| `Unsupported class file major version` / Gradle won't start | Wrong Java. Check `java -version` shows 17, 21 or 25. Set `JAVA_HOME` to JDK 21. |
| `Could not resolve …` / HTTP 429 | Network or a temporary download limit from Maven Central. Wait a minute and retry. |
| Daemon "disappeared unexpectedly" | Out of memory. Close other apps, or lower `-Xmx4g` in `gradle.properties` to `-Xmx3g`. |
| Phone says "App not installed" | Signed with a different key than the installed copy (uninstall first, which loses data), or the APK is unsigned (missing `keystore.properties`). |
| `adb devices` shows `unauthorized` | Unlock the phone and accept the USB debugging prompt. |
| Alarm screen doesn't appear, only a notification | Setup check → "Full-screen alarm screen" and "Ringing alarm notifications". |
| Alarm late or missing | Setup check → battery items and the brand-specific tip. Also see <https://dontkillmyapp.com>. |

---

## 15. Publishing the source on GitHub

The project is already a git repository on branch `main`. Its `.gitignore` keeps out everything that must not be public.

**Never commit**, and double-check before every push:

- `keystore.properties`: holds your signing password.
- `signing/`: your release key (`loopalarm-release.jks`).
- `local.properties`: your machine's SDK path.
- `build/`, `app/build/`, `.gradle/`, `.kotlin/`: build output and caches.
- `dist/`: built APKs.
- Exported backup zips (`LoopAlarm-*.zip`): they contain your alarms and audio files.

**Do commit:** everything else git already tracks. That includes `gradle/wrapper/gradle-wrapper.jar`, which is needed so others can build with `./gradlew`.

To check what would be published:

```bash
git status --ignored          # ignored files are listed under "Ignored files"
git ls-files | grep -Ei "keystore|\.jks|signing/|\.apk|local.properties"   # must print nothing
```

**First push** (create an empty repository on GitHub first, without a README or .gitignore):

```bash
git remote add origin https://github.com/<your-user>/LoopAlarm.git
git push -u origin main
```

**APKs go in a Release, not in the repository.** Git keeps every version of every file forever, so committed APKs make the repository bigger with each version. Attach the APK to a GitHub Release instead:

- **Web:** your repo → Releases → *Draft a new release* → tag `v0.2.1` → attach `dist/LoopAlarm-0.2.1-release.apk`.
- **Command line** (with the [GitHub CLI](https://cli.github.com)):

```bash
git tag v0.2.1 && git push origin v0.2.1
gh release create v0.2.1 dist/LoopAlarm-0.2.1-release.apk --title "LoopAlarm 0.2.1" --notes "See README for features."
```

Publish only the **release** APK. It's signed with your key, so people can update from one release to the next. The debug APK is signed with a per-computer debug key and has a different package name.

**Before each release:** raise `versionCode` (by 1) and `versionName` in `app/build.gradle.kts`, run `./gradlew clean test lint assembleRelease`, and test the APK on a phone.

**Licence:** a public repository without a `LICENSE` file is "all rights reserved" by default. If you want others to be able to use or change the code, add a licence (for example MIT, Apache-2.0 or GPL-3.0; GitHub's "Add file → Create new file → LICENSE" offers templates).
