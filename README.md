# Kinora

**Your training and health data, on your own devices.**

Kinora is an open-source fitness and health app for Android phones and Wear OS watches, with its own
watch face. It is meant to replace Google Fit, Google Health and the training side of Strava: workouts
with GPS, steps and floors, heart rate, VO2max, recovery and trends. No account, no ads, no tracking.

The name comes from the Kinora, an early hand-cranked viewer for moving pictures.

## Where it is

Just started. The apps build and open, but don't record anything yet. What comes when is in the
[plan](PLAN.md), what changed in the [changelog](CHANGELOG.md).

## Build

A JDK 17 or later (Android Studio's) and the Android SDK, then:

```sh
cd android
./gradlew build
```

| Module | Result |
|---|---|
| `phone` | The phone app, Android 14 or later |
| `wear` | The watch app, Wear OS 4 or later |
| `watchface` | The watch face, Wear OS 4 or later |

MIT licence.
