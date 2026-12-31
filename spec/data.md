# Data

What Kinora stores, and how data from several devices becomes one. The calculations are in
`android/core/`, storage and sync in `android/shared/`.

## Three layers

1. **Raw:** what a device measured, exactly as it arrived. Never changed.
2. **Edits:** what the user decided: a title, another sport, a distance, which workouts belong together. Stored beside
   the raw data.
3. **Derived:** everything calculated from the first two: the corrected track, the merged day, pace,
   zones, VO2max. A cache: it can be calculated again. A workout carries the version of the
   method, and is calculated again when that is an older one.

## Sources

Every raw value belongs to a **source**: one sensor on one device, for example the heart rate of the
watch, or a strap. The same strap is one source, whichever device received it.

## Recordings

A **recording** is what one device captured in one workout. It has an ID made on that device, a sport,
a start, an end, and streams of samples (position, heart rate, steps, pressure).

A **workout** is what the user sees. It has one or more recordings. When the phone and the watch both
recorded the same run, that is one workout with two recordings.

- Recordings from two devices belong together when they overlap for more than half of the shorter one and their
  sports don't contradict each other (all sports on foot fit together, and "other" fits everything). Two imports can also belong together, because two services
  may know the same run.
- Importing or syncing the same recording twice changes nothing: the ID decides.
- An imported file can state a distance. It counts when the file has no whole route: Google Fit gives walks it noticed a few scattered points.
  When more than 30 % of the time lies in gaps of over a minute, the route isn't used, only kept in the file.
  In a file that states no distance, a gap that ends within 100 m of where it began is a stop and doesn't count for that. A ride stated as slower
  than 1.5 m/s has no distance, since Fit counted steps there. The sport is the one that took longest.
- Two parts of one device, because it was started again, also become one workout when a recording of the other
  device joins them.
- A deleted workout is hidden. Its raw files stay, and nothing new is added to it.

## Time

- Samples carry the time since the start of the recording from a clock that never jumps, plus one
  anchor in UTC. The time zone is stored with the recording.
- Recordings of one workout are lined up by their start in UTC. Phone and watch keep their clocks within
  a second or so of each other. Not done yet: estimating the rest from what both saw, for example
  cadence.

## Combining

- **Streams are chosen, not averaged.** For each stream and stretch of time the best source wins: for
  heart rate a chest strap or armband before the watch. A gap is filled from the next source.
- **The order of trust for heart rate** is strap, watch, phone, imported. A worse source only fills
  stretches where the better ones say nothing for 5 seconds before and after.
- **Positions are the exception.** Two GPS tracks have independent errors, so all their points go into one
  correction, each weighted by its accuracy.
- **Counts are never added across devices.** Phone and watch count the same steps. In a workout the steps of
  the watch count, and parts of one device add up. In everyday life the source with more steps counts, for each quarter of an hour: the
  other one lay on a table.
- **Height** comes from the barometer of one device, never of two mixed. Its level comes from the GPS of the same time.
  What changes during a pause isn't climbed. GPS needs up to a minute to know the height: in the first two minutes, what comes
  before the last jump of more than 2 m/s (and 2 m) is left out.
- **Pauses** come from the watch when both recorded, and from the phone after the watch was stopped. **Laps and steps** come from the device that followed a plan, else from the watch. Each recording's laps
  count from its own start to its own end, also when several become one workout.
- **A gap is a gap.** Heart rate is never invented.

## Distance

The raw length of a track is the sum of the great-circle distances between its points, on a sphere
with a radius of 6 371 008.8 m. GPS noise makes it too long, above all when standing still, so the
distance shown to the user comes from the corrected track.

**The correction** throws out points worse than 60 m, splits the track at pauses and at gaps longer than
20 s (or three times the usual distance between two points, up to 2 min, for a file with few points), and runs a Kalman filter forwards and a Rauch–Tung–Striebel smoother backwards over each piece.
Who gets no further than 0.5 m/s in 30 s stands still, and standing adds no distance. A gap without a
pause (a tunnel) counts as a straight line; the way walked during a pause doesn't count.

**While recording** only the past is known, so distance and pace are simpler: a step counts when it is
larger than the noise, and pace is the last half minute. The result after the workout replaces them.

Without any position or distance yet, the distance is a dash, not zero.

A refused permission never stops a recording. What it would have given is missing; the time, the laps and
the sets are always there.

## File

One recording is one text file, UTF-8, one line for each sample, written while it happens. A file that was
cut off anywhere is still valid up to its last line break. Unknown lines are skipped, so a newer app can
write more. Fields are separated by one space.

```
kinora-recording 1 <id> <source> <sport> <start, UTC in ms> <time zone>
g <ms> <latitude> <longitude> <altitude or -> <accuracy in m or ->
h <ms> <beats per minute> <source>
b <ms> <one beat-to-beat interval in ms> <source>
s <ms> <steps since the start> <source>
p <ms> <air pressure in hPa> <source>
c <ms> <time the foot is on the ground in one step, in ms> <source>
o <ms> <up and down of the body in one step, in m> <source>
r <ms> <cog of an electronic shifting, 1 is the largest, 0 is unknown from here on> <source>
f <ms> <its chainring, 0 is unknown from here on> <source>
a <ms> <charge of its battery in percent> <source>
m <ms> PAUSE | RESUME | LAP | END
w 0 <the planned workout, see plan.md>
```

`<ms>` counts from the start. Sources are `s` strap, `w` watch, `p` phone, `i` imported. Samples are not
always in order: a watch with its screen off delivers them in bundles, each with its own time. A
recording without `END` was cut off.

**After a crash** the app goes on with the same file when Android starts it again or the user opens it, if the last
sample is less than 30 minutes old. The time in between counts, what happened in it is missing. A cut-off
recording that is older ends with its last sample and is taken in.

A live value is shown only while it is fresh. When the sensor falls silent, it becomes a dash.

## Everyday life

Stored by the minute and source: steps, floors, metres, energy and heart rate. An empty heart rate means
nobody measured.

- **Moving minutes** have 60 steps or more, or a heart rate from 60 % of the maximum on.
- **A day** ends at the next local midnight, so it has 23 or 25 hours when the clocks change.
- **Energy** is the resting energy (Mifflin–St Jeor) for the day so far, and what the watch measured above it.
  Without a watch: half a kilocalorie per kilogram and kilometre on foot.
- **A strap that is switched on is used all day,** not only in a workout. The watch looks for it with little power, connects by
  itself and keeps one value for each minute, the average of its beats. Where the strap says something, its value counts
  and not the one of the watch, also for sleep and resting heart rate. A connected strap that says nothing for a minute is
  connected anew, and after three minutes without one the watch goes back to looking. The strap page of the watch can limit it to workouts.
- **Most straps talk to one device at a time.** When the phone wants the strap and can't reach it, it asks the watch, which lets go of
  it for three minutes, and longer when asked again. A workout on the watch itself comes first.
- **Resting heart rate** is the calmest half hour without steps, of that day only.
- **Rides nobody recorded** are recognised by Google Play services on the phone, from its motion. A stop of up to ten
  minutes doesn't end one. They have a time and the heart rate of the watch, but no distance: the user can enter it.
  From ten minutes on they are treated like the walks below.
- **Unnoticed walks and runs:** ten minutes and more of moving, with stops of up to two minutes. From 140 steps
  per minute on it is a run. Half an hour after the end the phone makes a workout of it, without a route, and says so on
  its page. When the watch was worn and is out of reach, it waits up to six hours for the rest. The user can delete it,
  and it doesn't come back; or have the app ask first. When a recording of the same time arrives later, it takes over the
  workout, and what was noticed no longer counts. What was mostly recorded, for more than half of the shorter one, isn't noticed at
  all; of anything else only the part that wasn't recorded becomes a workout.
- **The heart rate of a noticed workout** is one value a minute, and each stands for its whole minute.

Before any device has counted something, the day is shown as a dash, not as zero steps.

## Stress signs

Minutes of a day in which the heart beat at least 15 beats faster than usual, for five minutes or more in a row, while its owner was
awake and still. Still means no step in the last ten minutes, no sleep, and no workout or its first half hour afterwards. Usual is the median of the days'
medians while still, over the last 14 days; with fewer than five of them nothing is said, nor with less than two hours of such minutes.

**This isn't a measure of stress.** Coffee, heat or a film do the same, and the app says so. Compared with four months of the
moments that Google's app noticed with the skin sensor of a Pixel Watch, the two agreed no more often than by chance, so they are never shown as one.
That sensor isn't open to other apps; its moments come only with an import, as a value of their own.

## The night in numbers

Breathing rate, blood oxygen, skin temperature and heart rate variability come from Health Connect or an import, one value a day: the average when there are several. Skin
temperature from Health Connect counts only with its baseline, because a difference to something unknown says nothing.

## Readiness

A number from 1 to 100 for the day, from the night before it. Every value is compared with one's own last 30 days (at least 14), as
its distance from the median in standard deviations, at most 2.5. Values of the watch are only compared with those of the watch.

**The number** begins with 61. A standard deviation of heart rate variability (its logarithm) counts 13.5, one of the resting heart rate 4.5. Without
variability it is 60 and 10. Beyond the first hour, every hour slept less than the median of 30 days costs 5, at most 20. Below 30 the advice is to take it
easy, from 65 on it is a day for something hard.

The first two weights come from 734 days of one Pixel Watch wearer: fitted to Google's own readiness on the first half, they gave the second half with a correlation of 0.94 and 5 points
off on average. How sleep counts is a decision, not a measurement: Google's number hardly moves with it.

**Unusual nights** are those with a breathing rate or skin temperature two standard deviations above the usual, together with at least one more of the five values (also resting heart
rate up, variability or oxygen down). Hard training moves only the heart, so the heart alone is no such sign.

- One night like that is **unusual**: the number stays below 30, and the advice is to take it easy. Most often the next night is ordinary again.
- Three signs at once, or a second night after one with signs from 1.5 on, count as **clearly unusual**: at most 15, and the advice is to rest.

These limits are not tested: nobody had written down how they felt. An infection moves these values, and so do alcohol, heat and a late meal, which the app can't tell apart.
So it shows the values and suggests rest, and **never names an illness**: it is no medical device.

**The user knows best.** "I don't feel well" means rest on that day and easy on the next, whatever was measured. It is kept, so that the limits can be tested one day.

## Weather and place

The temperature, wind, humidity, sky and the name of the town in the middle of a workout, or up to 90 minutes from it. It comes from an import, or from the internet when the
user switched that on (off by default). Then opening a workout with a route asks once for what is missing: Open-Meteo for the weather, with the place rounded to a tenth of a degree, and the
geocoder of Android for the name, rounded to a hundredth. The answer is kept beside the raw data.

## Google Takeout

An archive is read where it lies, part by part, because it can unpack to gigabytes. Several archives of one export are read as one. The names of the
files count, not those of the folders, which are in the language of the account. Of a file that is there twice the larger one counts. Importing twice changes nothing.

**From Google Fit** the activities (TCX), as in "Recordings". **From Google Health:**

| What | How it is taken |
|---|---|
| Workouts | One recording each, with the ID that Google gave it, from the samples of its time in the files of the day: position, heart rate, steps, ground contact, up and down. The distance is what the watch stated |
| "Structured Workout" | A run from 140 steps per minute or 2 m/s on, a walk from 50 steps, else "other" |
| Steps, metres, floors, energy, heart rate | By the minute, as source `i`. Phone and watch are never added: in each quarter of an hour the one that saw more counts |
| Sleep | The longest sleep that ended on a day, with Google's phases. Where Google only says "asleep", they are our own estimate. Times the user corrected stay |
| Weight, body fat, resting heart rate, variability, breathing, oxygen, skin temperature, body responses | As they are. A value from a device or from Health Connect at the same time stays |
| Weather and town | By the time they were noted. It rained when the chance was 50 % or more: the kind of rain is always stated |

Not taken: places as bare numbers without a name, food (without its energy), scores that Google calculated, and Fit's daily sums. What came from
Google alone is never written to Health Connect, where it would come back a second time.

## Sleep

When and how long comes from the watch, which tells asleep from awake; interruptions of up to 45 minutes belong
to the night, and count as awake. Nothing longer than 16 hours is taken for a night. The user's correction wins over everything. The phases are **our own estimate**, in steps of
five minutes: awake with movement, deep with a slow and calm heart in the first three quarters, dream with a
fast or restless one after the first part, light otherwise. Heart rate in fewer than half of the
steps gives no phases at all. Studies reach about 60 to 70 % agreement with a sleep laboratory this
way.

## Energy and food

- **What a day will probably use:** used so far, the resting energy until midnight, and the active energy that usually still comes
  after this time: the average of the last 28 days, where the same day of the week counts twice. Days without steps are left out, and
  with fewer than three nothing is said. The range leaves out a fifth of the days at both ends. It says how much one's days
  differ, not how well a watch measures energy.
- **The goal for food** is that number plus the difference the user chose, −500 to +500 kcal, and never less than the resting
  energy. Protein is 1.6 g per kilogram of weight, fat 30 % of the energy, carbohydrate the rest. Of a day that is over it is what
  the day used.
- **Food is what the user wrote down.** Energy that wasn't given is 4 kcal per gram of protein and carbohydrate and 9 per
  gram of fat. Missing nutrients are missing, not zero, and the page says how many entries lack them. No foods are looked up online.

## Running form

Only for sports on foot.

- **Cadence** is the growth of the step counter over ten seconds, both feet counted. The average of a workout is all steps by the
  moving time.
- **Step length** is speed divided by cadence. Values outside 0.2 to 2.5 m are no steps, and are left out.
- **Ground contact** and **vertical oscillation** come from the watch, when it has them. Nothing replaces them: without them there is no curve.
- **Beside your usual:** the average of the last thirty workouts of the same sport, without this one, and the range that leaves out
  a tenth at both ends. With fewer than three there is nothing to compare.

## Months and years

- **An average** of a week or month counts each workout by its size: pace by the distance, so it is all the time by all the way;
  everything else by the moving time. Values of the body count the same for each day.
- **A speed that can't be one of the sport** is left out of averages and comparisons, with its cadence and step length: some services state the
  time with all standing still. Believed are 1.4 to 7.5 m/s for a run, 0.7 to 3 for a walk, 0.3 to 3 for a hike and 2 to 20 for a ride. The
  workout itself still shows what was stated.
- **A total** (distance, climbing, time) of a week or month without a workout is zero. With workouts that nobody measured it is unknown.
  A line stays open where there is no value.
- **The highest heart rate** of a month is the highest of its workouts, not an average.
- **Beside the time before:** the last 91 or 365 days and as many days before them. It needs three values there, and a total also needs
  data that reaches back to the first of those days; else it would only look like more.

## Scores

| Score | How |
|---|---|
| Zones | 60, 70, 80 and 90 % of the maximum heart rate. The maximum is the user's. Without one it is Tanaka's formula from the age, or the highest heart rate held for 8 seconds in a workout of the last two years when that is higher |
| Energy of a workout | From heart rate (Keytel 2005) when it covers 60 % of the time, else from sport and weight |
| Training load | Banister's training impulse from the heart rate reserve |
| Fitness, fatigue | Running averages of the daily load over 42 and 7 days |
| VO2max | Steady stretches of 3 minutes on foot, after the first 10 minutes, slope up to 6 %: speed and slope (ACSM) against the heart rate reserve in use. The median of a workout, then of the last workouts, shown with a range |
| Race times | From VO2max (Daniels and Gilbert) |
| Variability | The nightly value from Health Connect. The intervals of a strap are recorded, but not used yet |

## Joining and taking apart

The user can join two workouts of the same kind within half a day, and take them apart again: every group of recordings
that don't overlap in time with the others becomes a workout of its own. A break of more than five minutes between
them is a pause, so the way in between doesn't count. A shorter one is a gap in the recording. When two parts have different barometers, only the first one gives the height.

This happens by itself only when the app made a workout that nobody started, and another one of the same sport ended
or began within ten minutes. Two workouts the user started both stay separate: a warm-up isn't the race.

**Distances.** A part with a route is measured. A part without one keeps its distance beside the recording: from the step
counter when it was only noticed, or typed in. Typing a new whole distance changes only the parts without a route. Pace and speed
use the time of the parts whose distance is known, so a strength session joined to a run doesn't slow it down.

**What the user said** about each workout (title, sport, shoes) is remembered at the join, and comes back when they are
taken apart.

## Shoes and bikes

The distance of shoes or a bike is what the user entered for the time before, plus the corrected distance of its workouts
that aren't deleted. It is added up when shown, never stored.

- A new workout gets the shoes or bike that is the default for its sport, if it was in use on that day. A sport has one
  default at most. The user can choose another one, or none, for each workout.
- Adding shoes, or changing their first day or their sports, gives them the workouts since that day that have none yet.
  Workouts of shoes that were removed have none, and stay so.
- Shoes have a usual life: running shoes 500 to 800 km, racing shoes 250 to 500 km, hiking shoes 800 to 1600 km. From
  the lower end on the app says to have a look, from the upper end on that they are past it. The ranges are what makers and
  shops commonly say, and they disagree; weight, style and ground matter more. With a limit of the user's own, the
  look begins at 80 % of it.
- A bike has no such number, because its parts wear out one by one.

## Electronic shifting

The phone listens to a Shimano Di2 during a ride ([shifting.md](shifting.md)) and writes a line whenever the gear or the charge changes.
A gear lasts until the next line. When the connection breaks, the app was cut off or the recording ends, a 0 is written, so
no time is given to a gear nobody saw. Time in each gear leaves out pauses. A shift is a change from one known gear to another;
over several cogs at once it counts as one. When two devices listened, one of them counts alone.

## Sync

Phone and watch talk over the Wearable Data Layer, which keeps everything until the other one has it. Nearby that is
Bluetooth. Otherwise Google Play services may pass the data on over Google's servers, encrypted from end to end.

- **A recording** goes from the watch to the phone as its packed file. The watch lets go of the copy in the Data
  Layer only after the phone answered that it has taken it in, and keeps its own file.
- **The day** goes to the phone at most every 15 minutes, as whole columns that replace the old ones. The times
  asleep of the last three weeks go along, and the phone looks again at every day something was new for.
- **The settings** (profile, goals, strap) go from the phone to the watch. The strap only when it changed on the phone:
  the watch may have one of its own.

Receiving anything twice changes nothing. At every start the phone also looks for what arrived while it wasn't
running. What has been taken in is cleared away, days after three days. One damaged item doesn't hold up the others.

## Backup

A ZIP file with the database, the settings and all raw files, not encrypted. Restoring replaces everything,
after the whole file has been unpacked and checked: the app's own database must be able to open it, and the
recordings its workouts need must be there. The swap happens at the next start, before anything is open, so a
crash in between leaves either the old data or the new.
