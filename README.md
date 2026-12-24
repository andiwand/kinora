# Kinora

**See how your day went.** Your training, sleep and every step, on your own devices.

Kinora is an open-source fitness and health app for Android phones and Wear OS watches, with its own
watch face. It is meant to replace Google Fit, Google Health and the training side of Strava. No account, no
ads, no tracking.

Above your day lies a lake in the mountains. The sun rises and sets there when the real one does, and at night the moon takes over.

- **Record** runs, walks, hikes, rides and strength training, on the phone or on the watch alone
- **While you train**, pages made for the sport: pace or speed, heart rate zones, the route, kilometres, laps, sets
- **Afterwards** a corrected GPS track, splits, training load, fitness and fatigue, VO2max, best efforts
- **All day** steps, floors, moving minutes, calories and heart rate; walks, runs and rides you forgot to start
  become workouts by themselves, and workouts can be joined
- **At night** when and how long you slept, with an estimate of the phases
- **In the morning** how ready you are for something hard, and a word of caution when you may be getting ill
- **Connects** to heart rate straps such as the Polar Verity Sense, RENPHO scales and Health Connect
- **Yours:** import GPX, TCX and a whole Google Takeout, export GPX, back up everything into one file

The name comes from the Kinora, an early hand-cranked viewer for moving pictures.

## Where it is

Young. It is tested on emulators with made-up data, and has been installed on a Pixel 9 Pro and a Pixel Watch 3 since
2026-12-24. Real workouts, nights, straps and scales are still to be tried. What comes next is in
the [plan](PLAN.md), what changed in the [changelog](CHANGELOG.md), and how every number is calculated in
[spec/data.md](spec/data.md). Training plans are plain text: [spec/plan.md](spec/plan.md).

Kinora is not a medical device. It shows trends, no diagnoses.

## Build

A JDK 17 or later (Android Studio's) and the Android SDK, then:

```sh
cd android
./gradlew build
```

| Module | Result |
|---|---|
| `phone` | The phone app, Android 14 or later |
| `wear` | The watch app, Wear OS 5 or later |
| `watchface` | The watch face, Wear OS 5 or later |

The phone app and the watch app must be signed with the same key, or they don't find each other.

For your own devices build `./gradlew assembleRelease -PdebugKey`: signed with the debug key of your computer, and much
faster than a debug build, above all on the watch.

**Maps** come from [OpenFreeMap](https://openfreemap.org), without a key. For Google Maps, put
`MAPS_API_KEY=…` into `~/.gradle/gradle.properties` before building. The map can be switched off in the
settings; then only the path is drawn, and nothing is loaded.

MIT licence. The font is Hanken Grotesk, under the SIL Open Font License.
