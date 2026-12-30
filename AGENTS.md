# AGENTS.md

Orientation for agents: what this is, the rules, the layout and the conventions. The plan is in
[`PLAN.md`](PLAN.md), the user documentation in [`README.md`](README.md).

## What this is

Kinora is an open-source fitness and health app for Android phones and Wear OS watches, with its own
watch face. It is meant to replace Google Fit, Google Health and the training side of Strava for one
person. The devices it is made for: Pixel 9 Pro, Pixel Watch and Polar Verity Sense. MIT licence.

## Rules

- **Each device stands alone.** The phone and the watch record without each other. They combine what
  they have when they meet. Nothing may need the other device, a server or the network to record.
- **Raw data is never changed.** Corrected tracks, merged days and scores are calculated from it and
  can be calculated again with a better method. What the user edits is stored beside it.
- **Never lose a workout.** Samples go to disk while recording, not at the end. A crash, an empty
  battery or another app taking over costs seconds, not the workout.
- **Say where a number comes from.** Every value knows its source and whether it is measured,
  estimated or imported. An estimate is shown as one. No data is shown as no data, never as zero.
- **Health data is private.** No telemetry, no ads, no account. It stays out of logs, cloud backups
  and the repository. It leaves the device only to where the user sends it.
- **Not a medical device.** Show trends and facts, no diagnoses.
- **Out of scope for now:** the social side of Strava (feed, followers, public segments), iOS.

## Layout

| Path | What |
|---|---|
| `android/core/` | Plain Kotlin without Android: the data model and all calculations. Tested on the JVM. Package `at.stefl.kinora.core`. |
| `android/shared/` | What both apps share: storage (Room), the recorder, straps, sync, the shore, the live pages, texts for both. Package `at.stefl.kinora.shared`. |
| `android/phone/` | The phone app, Compose with Material 3. Package `at.stefl.kinora`. |
| `android/wear/` | The watch app, Compose for Wear OS. Package `at.stefl.kinora.wear`. |
| `android/watchface/` | The watch face in the Watch Face Format: only resources, no code. Application ID `at.stefl.kinora.watchface`. |
| `spec/` | What the data means and how it is combined, one Markdown file per topic. Change the spec and the code together. |
| `design/` | The design, as HTML pages that need no build. `2026-12-24-still-soft.html` is the chosen look: Still's shore above, Soft's cards below. Follow it. `2026-12-24-directions.html` is how we got there. |
| `assets/` | The font (Hanken Grotesk, OFL) and the sources of the watch face's pictures, with `render.sh`. `draw.py` draws the places of the face, and the lake for the apps. |
| `website/` | The website, for GitHub Pages: plain HTML and CSS, no build step. Its pictures are screenshots with made-up data. |
| `screenshots/`, `scripts/screenshots/` | The store pictures: how they are taken, framed and checked. `screenshots/README.md`. |
| `android/fastlane/` | The lanes for Google Play, the store listings (`metadata/`), and the forms to fill in by hand (`play-console.md`). |
| `.github/workflows/` | CI, with path filters: `android.yml`, `website.yml`, `screenshots.yml`, `android-release.yml`. |

Planned: `server/` (see PLAN.md).

- The phone and the watch app have the same application ID, `at.stefl.kinora`, and must be signed
  with the same key. The Wearable Data Layer connects them only then.
- A calculation belongs in `core/`, so it can be tested with recorded data and used by a server later.

## Development

- The JDK of Android Studio
  (`JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`) and `ANDROID_HOME`.
- `cd android && ./gradlew build spotlessCheck` builds, tests and lints everything;
  `./gradlew spotlessApply` formats (ktfmt, Kotlin style). Versions are in `gradle/libs.versions.toml`.
- `scripts/check-watchface.sh` checks the watch face with Google's validator, as Google Play does. Run it after every change to
  `watchface.xml`: neither the build nor a watch notices every mistake. CI runs it too, before a release is built.
- Install on an emulator only (`ANDROID_SERIAL`), because a phone or a watch can be connected. Real
  devices only when the user asks: they hold real health data.
- For a real device build `assembleRelease -PdebugKey`: signed with the debug key, so it goes over an installed debug build
  and keeps the data. A debug build is slow on the watch.
- **Made-up data** for an emulator, debug builds only. The receiver refuses to run on a real device:
  `adb shell am broadcast -a at.stefl.kinora.DEMO -n at.stefl.kinora/at.stefl.kinora.shared.DemoReceiver`
  (`--ez years true` adds the four years before, for the long trends; it takes some minutes)
- **Every live page with the widest numbers**, to see whether the texts have room. Look at them after a change:
  `adb shell am start -n at.stefl.kinora/.PreviewActivity --es sport RIDE --ei page 1` (on the watch
  `.wear.PreviewActivity`; `--ez usual true` shows an ordinary run)
- **A made-up strap:** the phone emulator can be the strap of the watch emulator, because they share a made-up Bluetooth. Grant
  `BLUETOOTH_ADVERTISE` and `BLUETOOTH_CONNECT`, then
  `adb shell am start -n at.stefl.kinora/.DemoStrapActivity --ei bpm 77`
- When the emulator has no room for the phone app, build it for one processor:
  `-Pandroid.injected.build.abi=arm64-v8a`; the APK is then in `build/intermediates/apk/debug/`.
- Show the watch face: `adb shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es
  operation set-watchface --es watchFaceId at.stefl.kinora.watchface`
- Sensors, Bluetooth and battery life can't be judged on an emulator. Say so when something was
  tested only there.
- Tests use made-up or synthetic data. Never commit a real track, heart rate or export; `/data/` is
  ignored for local ones.

## Releasing

Kinora belongs to the private developer account of Andreas Stefl on Google Play, not to a company.

1. In `CHANGELOG.md`, turn `## Unreleased` into the version. Write what is new into
   `android/fastlane/metadata/*/en-US/changelogs/default.txt` (at most 500 characters).
2. Publish a GitHub release with the tag `android-vX.Y.Z`. `android-release.yml` builds and signs the three apps, attaches the
   APKs, uploads the bundles to internal testing (the watch has its own track, `wear:internal`), takes the store pictures
   and fills the listings. Its head says which secrets it needs.
3. Move it on to more testers or to everyone in the Play Console.

- While Google reviews an app, leave it out with the repository variable `PLAY_APPS` (for example `watchface`): an upload cancels
  the review and starts it again.
- The version code is `(major * 10000 + minor * 100 + patch) * 10`, for the watch app one more. The tag gives the version.
- A release can be tried with a manual run of the workflow: track `none` uploads nothing.
- **Changing the signature deletes the data.** Android installs an app only over one with the same signature. There are three: the debug
  key, the upload key (APKs of the GitHub release) and Google's key (Google Play). To move a device from one to another:
  1. Open Kinora on the watch and the phone, near each other, until the last workout of the watch is on the phone.
     The phone never sends old days back to the watch.
  2. On the phone: Settings, Save a backup. Copy the file off the phone too.
  3. Uninstall on both, install the new ones, both with the same signature. On the phone: Decide later, Settings, Restore a backup.
  4. Give the permissions again, switch Health Connect on again, choose the watch face, connect the strap on the watch.

  Tried on a phone emulator on 2026-12-24: every row, recording and setting was the same afterwards. Not tried with a watch.

## Conventions

- Push only when asked.
- Keep PLAN.md current and short: what is done is one bullet, what is open says what is left to do.
- Commit messages follow Conventional Commits with the part as scope: `feat(phone): …`,
  `fix(wear): …`, `feat(core): …`, `feat(watchface): …`, `docs: …`, `ci: …`.
- A change a user notices gets a line under `## Unreleased` in `CHANGELOG.md`, in the same commit.
- **Texts must not touch** on any page, also with the largest system font. Pages that can't scroll limit how far the font
  grows.
- Internally everything is SI: metres, seconds, metres per second. Units for people are made in the
  user interface.
