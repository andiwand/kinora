# Kinora — plan

A fitness and health app for the Pixel 9 Pro and the Pixel Watch that replaces Google Fit, Google
Health and the training side of Strava. Modern, quick and good to look at. Rules and layout:
[AGENTS.md](AGENTS.md). What the data means: [spec/data.md](spec/data.md).

## Done

- The project: phone app, watch app, watch face and `core`, with tests, lint and CI. The watch app and
  the watch face build but have not run yet: that needs a watch or a Wear OS emulator

## What the devices give us

Checked in the documentation on 2026-12-24, **not yet on the real devices**. Step 1 does that.

| Data | From | Notes |
|---|---|---|
| Steps, floors, distance, calories all day | Watch: Health Services, passive. Phone: step counter, barometer | Batched by the watch, at intervals nobody promises. Registrations end at a reboot and must be made again |
| Heart rate all day | Watch: Health Services, passive | The interval is up to the watch |
| Workout data: heart rate, GPS, pace, cadence, elevation | Watch: Health Services, exercise | **Only one app at a time can record a workout on the watch.** A second one ends the first |
| Asleep or awake | Watch: Health Services | Sleep stages would be our own estimate |
| Heart rate, beat-to-beat intervals, raw optical signal, motion | Verity Sense: Polar SDK | Live, or recorded on the sensor and fetched later. Beat-to-beat intervals and raw modes at high rates exclude each other |
| Motion, pressure, GPS | Phone and watch: Android | Raw signals for our own detection |
| Skin temperature, blood oxygen, heart rate variability at night | Watch, through Google | No documented direct way for other apps. Perhaps through Health Connect or the Google Health API |
| ECG, skin conductance, raw optical signal of the watch | – | No documented way for other apps |

What follows from it:

- **Heart rate variability needs the Verity Sense**, or Google's nightly values. The watch gives other
  apps only beats per minute.
- **Google's own workout detection on the watch must be off**, or it can end our recording.
- **Google Health stays installed** as long as we want its night values.

## Decisions

- **Native Android:** Kotlin and Compose, one Gradle project. Health Services on the watch, Room for
  storage, the Wearable Data Layer between the devices.
- **Health Connect is a door, not the storage.** We read from it and write to it, so other apps work with
  Kinora. Our own store keeps what it has no place for: raw samples, sources, edits.
- **The watch face is a package of its own** in the Watch Face Format, which Google requires. It has
  no code. Time, steps and heart rate come from the system; everything else (rings, VO2max,
  recovery, last workout) comes from the watch app as complications.
- **Calculations live in `core/`**, plain Kotlin without Android, tested with recorded data.
- **Room for a server from the start:** IDs made on the device, raw data that never changes, syncing
  twice does no harm. No server is needed for anything before step 7.
- **The Polar SDK** is free to use but not open source, and comes from JitPack. It stays behind an
  interface of ours. The standard Bluetooth heart rate service is the fallback, and works with other
  straps too.

## Steps

Each step ends with something to use every day.

### 1. Find out what the devices really do

A hidden page in both apps that lists every sensor and data type and records them to a file.

- Which data types, at which intervals, on the real Pixel Watch? What does an hour of GPS and heart
  rate cost in battery?
- The Polar SDK on the watch: Polar says it should work but doesn't promise it. Phone and watch in
  turn, recording on the sensor, and connecting while the watch app is in the background.
- What does Google Health write to Health Connect, and how late? Above all sleep phases and night values
- One night of sleep: how often do heart rate and motion arrive on the watch, what does it cost in
  battery, and is the Verity Sense comfortable and charged long enough for a whole night?
- Then: choose the file format, and correct the table above.

### 2. The design

HTML pages in `design/` as in the other projects. Chosen from five directions: the look
of Still with the data of Soft (`design/2026-12-24-still-soft.html`), with the main screens of phone, watch,
face and website. Open: the logo, motion, first start and permissions, settings, editing a workout, empty and
error states, tiles and widgets.

**The watch face** shows the time, weekday, day and month, heart rate, calories, steps with the goal as a ring,
temperature and weather, floors, battery, and the hills of the day. The format has all of it but
calories, floors and the hills. Those come from the watch app as complications, the hills as a picture, and
refresh at most every five minutes. Weather needs version 2 of the format. To try on the watch: the hills as
a picture complication, sharpness and battery.

### 3. Record a workout

- Phone and watch, each alone: run, walk, hike, ride, and "other". Start, pause, lap, auto-pause,
  screens to choose from, spoken or felt splits
- Verity Sense on either device, or by itself and fetched afterwards
- Written to disk all the time, and picked up again after a crash
- Sync, and two recordings of one workout become one
- The workout page: map, pace, heart rate, elevation, splits, zones
- Export as GPX and FIT

### 4. Correct the track

- Throw out jumps, notice standing still, smooth forwards and backwards over the whole track
- Fuse the GPS of phone and watch, weighted by accuracy, after aligning their clocks
- Distance and pace from GPS and steps together: steps carry the pace through tunnels and for the
  live display, GPS calibrates the stride
- Elevation from the barometer, tied to a terrain model. almucantar already reads Copernicus tiles
- Test tracks with a known length: a running track, a measured road. Raw and corrected stay comparable
  in the app

### 5. All day

- Steps, floors, moving minutes, distance, calories, resting heart rate, on both devices, never
  counted twice
- Goals, streaks, hourly charts, day, week, month and year
- **Detect workouts:** walking, running, cycling first. From cadence, speed, motion and heart rate, with
  start and end corrected afterwards. The user confirms or it is saved by itself, as they like.
  A detected workout has no GPS before the moment it was noticed; the app says so
- **Sleep**, in three stages of its own:
  1. When and how long, from the watch's asleep and awake, corrected with motion and heart rate. The
     user can change the times. Naps count too
  2. The night: heart rate, its lowest point, restlessness, regular bedtimes, sleep debt against one's own need
  3. Phases (light, deep, dream) as our own estimate from motion and heart rate, shown as one. A night with
     the Verity Sense adds beat-to-beat intervals, so variability and probably better phases. If
     Google's phases can be read, show them beside ours to see how far apart they are
- Tiles and complications, then the full watch face
- Widgets on the phone

### 6. What it means

Every score has a page that says how it is calculated, from what, and how sure it is.

| Score | How |
|---|---|
| VO2max | Heart rate against speed and slope in steady outdoor runs (ACSM equation), extended to the maximum heart rate. Later walks. A range, not only a number |
| Maximum heart rate and zones | From hard workouts, not only from age |
| Training load, fitness, fatigue, form | Load of each workout from heart rate; long and short running averages |
| Recovery, readiness | Resting heart rate, variability and sleep against one's own normal |
| Best efforts, race predictions | Fastest 1 km, 5 km, 10 km and so on inside any workout |
| Running form | Cadence, stride, pace corrected for slope, drift of heart rate against pace |

### 7. Import, backup, server

- **Import:** Google Takeout (Fit, and Fitbit or Google Health), Strava's export, GPX, TCX, FIT.
  Imported data keeps its origin, and duplicates are found
- **Backup** to a file the user chooses, encrypted. Moves forward to step 3 in a simple form: no real
  data without a backup
- **Server:** one Docker image like the other projects, self-hosted, optional. Sync, backup, a web
  view on a big screen, heavy calculations. The language is open; running `core/` on it speaks for the JVM

**Not to miss:** Google moves Fit into Google Health during 2027 and announces the end of the Fit APIs in
advance. Export Fit with Google Takeout now, and again before the move.

### 8. The rest of Strava, without the social side

Own segments and records on them, a heatmap of everywhere one has been, routes to plan and follow on the
watch, matched runs, a training calendar and plans, gear with its mileage, structured workouts with
intervals on the watch, photos, a year in review, cycling power and other Bluetooth sensors.

## Open questions

- **Which Pixel Watch?** Generations differ in sensors, and in the version of the Watch Face Format.
- **Which features of Google Fit are missed most?** They move forward in step 5.
- **File format of the raw samples:** an hour of motion data at 50 Hz is too much for JSON, so something
  binary and documented. Decide in step 1 with real sizes.
- **Maps:** MapLibre with OpenStreetMap data is the favourite; where do the tiles come from, and offline?
- **Google Health API:** it has the night values, but all its permissions are restricted and need a review by
  Google. Is it usable for one's own account without one?
- **Public or only for us?** Google Play has extra rules for health data. Health Services and the Data
  Layer need Google's services, so F-Droid would get less. Check the name "Kinora" in a trademark
  register first; Kinea and Kinera are fitness apps with close names.

## Later: iPhone

Not planned. If Kinora ever comes to the iPhone, the calculations should exist once, not twice:
track correction, merging, detection and scores must give the same numbers everywhere. The candidate is
**a shared C++ core** with a binding per platform, as in almucantar and OpenDocument.core. The other
way is Kotlin Multiplatform, which would keep today's code. Decide when it is real.

What keeps the door open now:

- `core/` has no Android in it, and takes and returns plain data
- The rules are in `spec/`, and examples with expected results should go there too, so that a second
  implementation can be tested against them
- The file format doesn't depend on Kotlin

If the calculations get heavy earlier than that, the C++ core can come first.
