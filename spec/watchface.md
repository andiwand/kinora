# The watch face

A package of its own in the Watch Face Format, version 2 (Wear OS 5 and later), without any code. The
canvas is 450 × 450; the horizon is at y = 265.

## Where each value comes from

| Value | From | As current as |
|---|---|---|
| Time, date, battery | The system | Now |
| Heart rate, steps, the line below them (part of the step goal **of the watch**, not of Kinora) | The system | The watch measures it |
| Weather and temperature | The system, from its own weather service | The system |
| Heart rate of a strap | The watch app, as a complication, only while a strap is on | Every few seconds, as the system allows |
| Calories, floors, the hills of the day | The watch app, as complications | About five minutes, more is not allowed |

The steps can therefore differ a little from the app, which takes the best source for each minute (see
[data.md](data.md)). Weather that isn't there leaves its place empty, and no heart rate is a dash.

## The slots

| Slot | Default source | Type | The user can change it |
|---|---|---|---|
| 0, the hills | `HillsSource` | `SMALL_IMAGE` | No |
| 1, right | `CaloriesSource` | `SHORT_TEXT` | Yes |
| 2, below | `FloorsSource` | `SHORT_TEXT` | Yes |
| 3, over the heart rate | `StrapSource` | `SHORT_TEXT` | No |

**The strap:** while one measures, a coloured field with a band lies over the heart and the value of the watch. Without a strap the source has no data and
the slot draws nothing, so the heart of the watch shows again. A value that isn't renewed vanishes after three minutes. The
face gets a new value every five seconds at most while the screen is on, else once a minute, and the same one again every two minutes. With the strap
"only for workouts" that happens during a workout.

**After an update a new slot stays empty** until the user picks the face again. Slot 3 is new since the first version.

**The button** at the bottom opens the sports in the watch app (`StartPage`). It is no slot, because an update of the
face would leave a new slot empty.

**Everything but the weather can be tapped:** the time leads to the alarms, the date to the calendar, the battery to its page,
and the rest to the watch app. The system has no target for the weather.

Without the watch app the slots stay empty, and the face still works.

**The hills** are a square picture of 450 × 450 with the horizon in its middle, so the slot starts at
y = 40. A hill is at most 0.125 of the width high (`HillsSource.HEIGHT`): 56 pixels, so that it ends below
the digits of the time. The picture for the resting watch is only the outline.

## What the picture means

- **The sky** goes with the hour: dawn from 5:00 to 8:00, day, dusk from 18:30, night from 21:30. When the weather service says that the sun is
  down, it is dawn until 10:00, dusk from 15:30 to 18:30 and night after that, so winter evenings are right too. Without weather only the hour counts.
- The sun stands where the time of the day is. In the night sky the moon takes its place.
- Rain and snow are drawn into the sky when the weather says so.
- **At rest** the picture is black, with few lit pixels: the time, the date and weather, the outline of the hills with a faint glow,
  the sun or moon where it stands, heart rate, steps and calories, and the battery in percent instead of the button. All dimmed. The
  strap is an outline then.

## Pictures

The format draws neither vector drawables nor the light weight of a variable font. The sources are SVG
files and a page for the digits in `assets/watchface/`; `render.sh` there makes the PNG files.

## Room for text

Tested with the widest values: 28,846 steps, a heart rate of 188, −12°, three digits of floors and 100 percent of
battery. Keep that when something moves.
