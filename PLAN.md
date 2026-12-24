# Kinora — plan

A fitness and health app for the Pixel 9 Pro and the Pixel Watch that replaces Google Fit, Google
Health and the training side of Strava. Modern, quick and good to look at. Rules and layout:
[AGENTS.md](AGENTS.md). What the data means: [spec/data.md](spec/data.md).

## Done

Tested on emulators with made-up data. Since 2026-12-24 it is installed on the Pixel 9 Pro and the Pixel Watch 3, so **changes of
the database need a migration**. No real workout or night has been checked yet.

- The look, from the design in `design/`, on phone, watch and watch face
- **Phone:** day, training, sleep, body, workout page with map, settings, widget. Records by itself
- **Watch:** records by itself, with Health Services and, when that isn't there, with the plain sensors. The day,
  the night, a list of workouts, a tile, the offer to record a walk or run that is under way
- **While training:** pages for each sport, on both devices: the main numbers, more numbers, heart rate with zones, the
  route, kilometres, sets for strength training
- **Watch face** with weather, heart rate, calories, steps and goal, floors, battery and the hills of the day
- Corrected tracks, two recordings into one workout, zones, load, VO2max, best efforts, unnoticed walks, sleep with
  phases as an estimate
- Straps over the standard Bluetooth service, RENPHO scales, Health Connect, import of GPX and TCX, export of GPX,
  backup and restore
- A recording survives a crash and goes on: tried by killing the app on both devices. It also starts with every
  permission refused
- Walks, runs and rides nobody started become workouts; workouts can be joined and taken apart
- The maximum heart rate learned from the workouts, unless the user gives one
- Shoes and bikes with their distance, and the usual life of shoes
- Import, backup and restore: tried on the emulator, with damaged and foreign files too
- A strap that is on is used all day. Tried with a made-up strap between two emulators; what it costs in battery is open
- The website in `website/`

## What the devices give us

Checked in the documentation on 2026-12-24, **not yet confirmed on the real devices**. That is the next step.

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
  twice does no harm. No server is needed for anything before step 5.
- **Straps over the standard Bluetooth heart rate service**, which gives beat-to-beat intervals and works with every
  maker. The Polar SDK is free to use but not open source; it can come later for what only it can do.
- **Maps** from OpenFreeMap through MapLibre, without a key. Google Maps when the app is built with a key. Without
  either, the path alone.
- **The file of a recording is text**, one line per sample (see [spec/data.md](spec/data.md)). Raw motion at 50 Hz
  isn't recorded, so size is no problem.
- **No weather in the apps**, only on the watch face, where the system has it: asking for it would tell somebody
  where the user is.

## Next

### 1. Try it on the real devices

- Which data types arrive, at which intervals? What does an hour of GPS and heart rate cost in battery, and the watch
  face in a day?
- Phone and watch together: sync, and one workout out of two recordings
- The Verity Sense on the phone and on the watch; the RENPHO scale (ES-CS20M, see [spec/scale.md](spec/scale.md))
- A measured road or a running track, to see how good the corrected distance is
- Running and sleep first: they are used most
- One night with the watch: does "asleep" arrive, and how often the heart rate?
- Health Connect: what does Google Health write, and how late? Above all night values
- Then correct the table above

### 2. Asked for, next

- **Intervals and pace:** warm-up, repeats and rests by distance or time, a target pace, and a cue when one is off it. Spoken, by
  vibration or both, on phone and watch; a default, and a choice for each run
- **Training plans** for endurance or pace, made in the app, imported (also when a language model wrote them) and
  exported, in a documented text format. They contain the workouts above
- **Charts:** every card opens to a large curve. A run shows pace, height, heart rate, cadence, step length, ground contact time
  and vertical movement, each with the value of this workout beside one's own average. Health Services has data types for
  them (`STRIDE_LENGTH`, `GROUND_CONTACT_TIME`, `VERTICAL_OSCILLATION`); whether the watch sends them is to be checked
- **Calories:** first what one will probably burn today, from the resting energy, the day so far and one's usual days, shown
  as an estimate. Then a goal, and simple tracking of food with calories and macronutrients
- **A nicer watch face,** above all at rest: more than the steps

### 3. Better numbers

- Steps and GPS together: steps carry the pace through tunnels and for the live display, GPS calibrates the stride
- Align the clocks of two recordings by what both saw
- Elevation from a terrain model. almucantar already reads Copernicus tiles
- A route and a distance for walks, runs and rides nobody started: begin with GPS on the watch when it notices one. It needs the location in
  the background, and battery; to be measured
- Heart rate that arrives after a noticed workout was made should still get into it
- Correct start and end of what was detected
- Recovery from resting heart rate, variability and sleep against one's own normal
- Heart rate variability from the intervals of a strap, which are recorded already
- The GPS of the watch searching before the start
- Running form: stride, pace corrected for slope, drift of heart rate against pace
- If Google's sleep phases can be read, show them beside ours
- The Polar SDK, only if it is needed: recording on the sensor by itself, and raw signals

### 4. Use it every day

- Editing: cut a workout, or split it at a chosen moment. Curves that leave out long breaks
- One device shows what the other records, with pause, lap and stop on both. The one that was started records and
  decides; when the connection breaks it just goes on. To be measured: what it costs in battery
- Auto-pause, spoken splits on the watch, choosing the pages while training
- Week, month and year for everything; streaks
- The parts of a bike: chain, tyres, brake pads, each with its own distance
- The licences of the libraries and the font, on a page in the apps
- Encrypted backups, and one by itself now and then
- A release: signing, CI, Google Play or only a file

### 5. Import and server

- **Import:** daily values from Google Takeout (Fit, and Fitbit or Google Health), and FIT files.
  Imported data keeps its origin, and duplicates are found
- **Server:** one Docker image like the other projects, self-hosted, optional. Sync, backup, a web
  view on a big screen, heavy calculations. The language is open; running `core/` on it speaks for the JVM

**Not to miss:** Google moves Fit into Google Health during 2027 and announces the end of the Fit APIs in
advance. Export Fit with Google Takeout now, and again before the move.

### 6. The rest of Strava, without the social side

Own segments and records on them, a heatmap of everywhere one has been, routes to plan and follow on the
watch, matched runs, photos, a year in review, cycling power and other Bluetooth sensors.

## Open questions

- **Offline maps** for the phone, and a map on the watch?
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
