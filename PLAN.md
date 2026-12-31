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
- **Workouts with steps and training plans** ([spec/plan.md](spec/plan.md)): cues by vibration and voice on both devices, plans made by the
  app or brought as text. Not tried on a real run yet: whether the cues come in time with the screen off, and what they cost in battery
- **Watch face** with weather, heart rate, calories, steps and goal, battery, the next alarm, and a landscape under the real sun and moon. Not tried yet: the
  alarm of a real phone on a real watch
- Corrected tracks, two recordings into one workout, zones, load, VO2max, best efforts, unnoticed walks, sleep with
  phases as an estimate
- Straps over the standard Bluetooth service, RENPHO scales, Health Connect, import of GPX and TCX, export of GPX,
  backup and restore
- A recording survives a crash and goes on: tried by killing the app on both devices. It also starts with every
  permission refused
- Walks, runs and rides nobody started become workouts; workouts can be joined and taken apart
- The maximum heart rate learned from the workouts, unless the user gives one
- Shoes and bikes with their distance, and the usual life of shoes
- **Electronic shifting:** gear, shifts and battery of a Shimano Di2 on the phone, live and recorded. **Open:** try it on the real bike: whether the
  chainring is read right, whether the gear is known before the first shift, and whether a bike computer can listen at the same time
  (spec/shifting.md). Then the watch, and gears beside slope and heart rate
- Import, backup and restore: tried on the emulator, with damaged and foreign files too
- A strap that is on is used all day. Tried with a made-up strap between two emulators; what it costs in battery is open
- What the day will probably burn, a goal for food, and a food diary with protein, carbohydrate and fat, typed in by hand
- Large charts behind every card, running form, and each value of a workout beside one's own average. **Open:** whether the Pixel Watch
  gives ground contact time and vertical movement to other apps (`GROUND_CONTACT_TIME`, `VERTICAL_OSCILLATION`); without them
  the curves are missing
- **Months and years:** each sport by week and month, beside the time before, and every trend of the body over all years. Tried with four made-up years
  on the emulator. **Open:** how long "All" of steps, floors and calories takes on the phone with nine real years, because each day is added up from its minutes
- **Readiness** with a hint for unusual nights, stress signs, breathing, blood oxygen and skin temperature; weather and town of a workout; import of a whole
  Google Takeout. Tried with one real Takeout on the emulator: 6,600 workouts in about three minutes. **Open:** whether Google Health writes the values of
  the night into Health Connect; without that, readiness goes on with the resting heart rate of the watch alone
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
| Skin temperature, blood oxygen, breathing, heart rate variability at night | Watch, through Google | Read from Health Connect when Google writes them there, not seen yet on the real phone. Always in a Google Takeout |
| Stress | Watch, through Google | Its skin sensor is closed to other apps. Own signs from the heart rate; they don't agree with Google's |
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
- **Weather and town of a workout only when the user switches it on**, because asking tells somebody roughly where they were.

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

- The new watch face on the real watch: is it readable in the sun, and what do the fuller face at rest and the moving ships and birds
  cost in battery? On the emulator the moving face needs about ten times the processor time of the still one, only while the screen is on. If it is too much, let it stand still by default
- **A review of what Kinora costs in battery**, on phone and watch: the day without a workout, a night, a workout with GPS, a strap worn all day, the
  watch face in use and at rest, and the sync between the two. Measure first. If it is worth it, a mode that saves battery, and say what it leaves out

### 3. Better numbers

- Steps and GPS together: steps carry the pace through tunnels and for the live display, GPS calibrates the stride
- Align the clocks of two recordings by what both saw
- Elevation from a terrain model. almucantar already reads Copernicus tiles
- A route and a distance for walks, runs and rides nobody started: begin with GPS on the watch when it notices one. It needs the location in
  the background, and battery; to be measured
- Heart rate that arrives after a noticed workout was made should still get into it
- Correct start and end of what was detected
- Test the limits for unusual nights against days on which the user said so. Readiness is done; show it on the watch too
- Heart rate variability from the intervals of a strap, which are recorded already
- The GPS of the watch searching before the start
- Pace corrected for slope, drift of heart rate against pace
- If Google's sleep phases can be read, show them beside ours
- The Polar SDK, only if it is needed: recording on the sensor by itself, and raw signals

### 4. Use it every day

- Editing: cut a workout, or split it at a chosen moment. Curves that leave out long breaks
- One device shows what the other records, with pause, lap and stop on both. The one that was started records and
  decides; when the connection breaks it just goes on. To be measured: what it costs in battery
- Auto-pause, choosing the pages while training
- Streaks
- Food: scan a barcode. The open databases would learn what one eats, so ask first, or keep a list on the phone
- Energy that a planned workout will use, in what one will probably burn
- The parts of a bike: chain, tyres, brake pads, each with its own distance
- **Google Play:** 0.2.0 of Kinora was rejected on 2026-12-31: the watch app was not black, the listing named neither the tile nor the
  complications, and the privacy policy had no such heading. 0.3.1 changes all three and was sent the same day, for everyone; it goes public by
  itself once approved. The lake behind the four main pages of the watch stays for now; if Google objects to it, make them black. The watch
  face of 0.2.0 was rejected for a syntax error, and 0.3.0 was sent in its place on 2026-12-30. Open: the answers of both reviews. Until then
  a release would start them again; `PLAY_APPS` says which apps it uploads, now `phone wear`.
  Then move the real devices over, with a backup first (AGENTS.md, Releasing)

### 5. Import, backup and server

Not urgent: nine years with a whole Google Takeout are about 220 MB on the phone (measured on 2026-12-24). The reasons are a backup, a
second or new device and a big screen, not the size. In this order:

- **Import:** FIT files, and Fit's daily sums from before Google Health. Google Takeout with the activities of Fit and with
  Google Health is done (see [spec/data.md](spec/data.md))
- **Backup by itself**, encrypted, to a WebDAV folder: allod, Nextcloud or a NAS. It needs no server of ours. Until then there is only the
  backup by hand, which isn't encrypted
- **Server:** one Docker image like the other projects, self-hosted, optional. It takes the raw recordings and calculates with
  `core/`, so on the JVM
- **Dashboard** on it: years side by side, all routes on one map, long trends beside training, a workout on a big screen. It only shows
  at first; editing stays on the phone

**Suggested: a server of its own, not a part of allod.** allod is TypeScript, so every calculation would exist twice. Its files are the truth,
which fits recordings but not a million minutes and results that are calculated again. Kinora should also work without it. What speaks for allod
are its accounts, sharing and encryption: it can keep the backups, and later link to the dashboard or do its sign-in.

**Not to miss:** Google moves Fit into Google Health during 2027 and announces the end of the Fit APIs in
advance. Export Fit with Google Takeout now, and again before the move.

### 6. The rest of Strava, without the social side

Own segments and records on them, a heatmap of everywhere one has been, routes to plan and follow on the
watch, matched runs, photos, a year in review, cycling power and other Bluetooth sensors.

## Open questions

- **Offline maps** for the phone, and a map on the watch?
- **Google Health API:** it has the night values, but all its permissions are restricted and need a review by
  Google. Is it usable for one's own account without one?
- **Public or only for us?** Health Services and the Data
  Layer need Google's services, so F-Droid would get less. Before going public, check the name "Kinora" in a trademark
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
