# Google Play: what to fill in by hand

fastlane fills the listings. The forms below can only be filled in the Play Console, by the owner of the
developer account. These are drafts from what the apps do; check them before sending. They must fit the
[privacy policy](https://andiwand.github.io/kinora/privacy/).

Two apps, both free, in the private developer account: **Kinora** (`at.stefl.kinora`, phone and watch) and
**Kinora Watch Face** (`at.stefl.kinora.watchface`).

## Both

| Form | Answer |
|---|---|
| Category | Kinora: Health & Fitness. The face: Personalization |
| Privacy policy | `https://andiwand.github.io/kinora/privacy/` |
| Ads, account, in-app purchases | None. All functions are open without a sign-in |
| Target audience | 18 and over. No content for children |
| Form factors | Add Wear OS (Test and release, Advanced settings, Form factors) before the first upload, or the track `wear:internal` does not exist. Its review policy is accepted later, for a public release |
| Store page | By hand until the app is public: Google refuses the lane `listing` for a draft app unless the service account may also "Edit and delete draft apps", which we do not give it |

Do not save anything in the Play Console while `android-release` uploads: Google then throws the upload away. A version
code is used up once its upload is saved, so the next try needs a new version.

The forms for location, foreground services and the single health permissions only appear once a release is rolled out on
the internal track. A draft is not enough. They were filled in on 2026-12-25.

## Kinora: health apps declaration

Activity and fitness, nutrition and weight management, sleep management, and stress management (the app shows "Stress
signs" and imported stress). **Not** a medical device, no diagnosis, no research.

Health Connect on the phone, only after the user switches it on:

| Permission | Why |
|---|---|
| Read weight, body fat | Shown as a trend; weight goes into the calories burned |
| Read sleep | The night, when the watch did not record it |
| Read heart rate variability | Readiness in the morning |
| Read breathing rate, blood oxygen, skin temperature | Shown beside each night, and compared with the user's own usual values |
| Write exercise, distance, heart rate, weight | So that other apps the user chooses can see workouts and weights |

On the watch: `READ_HEART_RATE` and `READ_HEALTH_DATA_IN_BACKGROUND` for the heart rate of the day and the night,
which is the core of the app and goes on while the screen is off.

## Kinora: foreground services (each wants a short video)

| Type | Where | Why, and what the video shows |
|---|---|---|
| Health, location | Phone and watch | The user starts a workout; route, pace and heart rate are recorded with the screen off, with a notification, until the user stops it |
| Connected device | Watch | Keeps the connection to the user's heart rate strap |

## Kinora: location

Precise location, only while the user records a workout they started, and just before it to find the satellites.
No location in the background (`ACCESS_BACKGROUND_LOCATION` is not requested). Approximate location for sunrise and sunset.

## Kinora: data safety

- Nothing goes to us: no server, no analytics, no crash reports.
- **Approximate and precise location**: leaves the device for the map (OpenFreeMap) and, if switched on, for the weather and the
  town of a workout (Open-Meteo, Google's geocoder). Precise too, because Google calls everything below 3 km² precise: a map
  tile has about 2.7 km², and the town is asked for to about one kilometre. For the function of the app, optional (both can
  be off), over HTTPS. Declare it.
- Health and fitness data between phone and watch are encrypted from end to end by Google's Data Layer, which Google's
  form exempts. Health Connect, exports and backups stay with the user or go where the user sends them.
- Deletion: removing the app deletes everything. There is no account.

## Watch face

Collects and shares nothing. It shows the heart rate and steps of the watch and sends them nowhere.
