# Workouts and training plans as text

Workouts to follow and whole training plans are plain text, so that a person, a program or a language model can write
them, and anybody can read them. The code is `android/core/…/Plan.kt`, and its tests are examples.

## A workout

One line: a title, the sport in brackets unless it is a run, a bar, and the steps with commas between them.

```
Intervals | 2 km warm-up, 5 x (800 m @ 4:40-4:50, 2 min jog), 1 km cool-down
Long ride (ride) | 2 h @ 25-28 km/h
Core (strength)
```

- **A step** is an amount, a word or two if you like, and a target behind an `@`.
- **Amount:** `800 m`, `5 km`, `90 s`, `1:30 min`, `10 min`, `1 h 30 min`, or `open` for a step that lasts until the lap button.
- An amount of metres may be written `10,000 m` or `10.000 m`. Otherwise a comma between two digits is a decimal comma.
- One step holds one amount. `6 x 400 m with 90 s rest` is an error and not a guess: write `6 x (400 m, 90 s rest)`.
- **Words:** `warm-up`, `cool-down`, and `rest`, `jog` or `walk` for a rest. Anything else is shown as it is, for example `uphill`.
- **Target:** a pace per kilometre (`4:40-4:50`, or `4:45` for five seconds to both sides), a heart rate (`140-150 bpm`), a heart
  rate zone from 1 to 5 (`zone 2`, `zone 2-3`; see "Scores" in [data.md](data.md)) or a speed (`25-28 km/h`).
- **Repeats:** `5 x (…)`, or `8 x 200 m` for a single step. No repeats inside repeats.
- **Sports:** `run`, `walk`, `hike`, `ride`, `strength`, `other`. A run whose own title ends like that gets `(run)` behind it.

## A plan

```
# 10 km in 50 minutes
Three runs a week. Easy days are easy: you should be able to talk.

## Week 1: Base
Tue: Intervals | 2 km warm-up, 5 x (800 m @ 4:40-4:50, 2 min jog), 1 km cool-down
Thu: Easy run | 6 km @ zone 2
Sun: Long run | 12 km @ zone 2

## Week 2
Tue: Tempo | 10 min warm-up, 20 min @ 5:00-5:10, 10 min cool-down
```

- The first line that begins with `#` is the title. Without one the plan is called "Plan". What stands before the first week is a note.
- Every week begins with `## Week`. Weeks follow one another without gaps, and begin on Monday.
- Every line in a week is a day (`Mon` or `Monday`), a colon and a workout. Rest days may be left out, or be `Mon: Rest`. A day can
  have several lines.
- What stands before the title and behind a closing code fence doesn't matter, and neither does a last sentence without numbers, list marks or bold letters,
  because chat programs add them.
- A line that can't be read is an error with its number. A plan with errors isn't taken in at all, so nobody follows half of one.

## For a language model

Give it this, with your own words in the first line:

> Write me a running plan for 10 km in under 50 minutes in 8 weeks, three runs a week. I run 20 km a week now, and 5 km in 25:30.
> Answer only with the plan, in this format: the title after `# `, one line of advice, then for each week `## Week 1` and one
> line for each workout like `Tue: Intervals | 2 km warm-up, 5 x (800 m @ 4:40-4:50, 2 min jog), 1 km cool-down` or
> `Sun: Long run | 12 km @ zone 2`. A step is an amount (m, km, s, min, h), a word like warm-up, rest or cool-down, and after an @
> a pace per kilometre, "zone 1" to "zone 5" or a range like "140-150 bpm". No repeats inside repeats, no tables, nothing else.

## Following a workout

- On the phone, intervals can be put together right before the start, from a few numbers (`Intervals.kt`). They become the same steps as
  a line of text. The last ones of each sport are remembered as text, and are only among one's own workouts, also on the watch, once they are saved.
- **On the watch** the same numbers can be set, without the phone. It remembers the last ones of each sport itself and sends them nowhere; the workout carries
  its steps along when it is recorded. The flag on the start page leads there and to everything one can follow, for all sports.
- A saved workout opens as numbers again when these can say all of it, otherwise as text.
- **Each step begins with a lap.** The recording keeps the workout in a line of its own (`w`), and the laps say which step it is. So a recording that was cut off
  goes on in the right step, and afterwards each step has its time, distance and pace beside what was wanted.
- A step begins exactly where the one before had to end, so small delays don't add up. The lap button goes to the next step.
- After the last step the recording just goes on.
- **Cues** come at the start of a step, five seconds before its end, and when one is beside the target: for ten seconds without a break, and not in
  the first 25 seconds of a step (90 for the heart, which needs longer to follow). The same is said again after a minute, and once when one is back.
- **By vibration:** one long beat for a step, two for a rest, three short ones before the end; four quick beats for "faster", one very long
  one for "slower". **By voice** the same in words, over whatever plays the music, which gets quieter meanwhile.
- On the watch, the processor stays awake for a workout with steps. That costs battery, and is not measured yet.

## Following a plan

- One plan is followed at a time. The others are kept.
- The watch gets the title and steps of every day, and needs no phone for them.
- At the start there is what is planned for today, then the other days of this week, then one's own workouts.
- A day is done when there is a workout of the same sport on it. What is left over counts for a day up to two days away, because runs
  get moved. Whether the steps were kept doesn't matter.

## Plans the app makes

They need a distance, a number of weeks, the days of the week and what one runs now.

- The kilometres of a week grow by a tenth at most, unless the shortest runs of 3 km already add up to more. Who runs little gets
  shorter hard runs, or none: they are at most four tenths of a week. Every fourth week is a lighter one with 70 %, and the last one before the goal has half.
- One long run, one hard run a week from three runs on (intervals and tempo in turn), and the others easy. For endurance, every
  second hard run is an easy one, and the goal has no pace. The long run is a third of the week, up to
  half of it with two runs, and grows to a little more than the goal, 30 km at most.
- Easy means zone 2. The paces of the hard runs come from VO2max (Daniels and Gilbert): intervals at 97 % of it, tempo at 86 %. Without
  a value for it they are zone 5 and zone 4.
- They are common rules of thumb, not advice of a trainer who knows you, and no plan knows about an illness or a sore knee.
