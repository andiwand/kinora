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
| Calories | The watch app, as a complication | About five minutes, more is not allowed |
| The next alarm, or the floors | The watch app: the alarm that rings first, of the watch or the phone | When an alarm changes |
| Sunrise, sunset and the phase of the moon | The watch app, calculated from the date and the place (`Heaven.kt`) | An hour |

The steps can therefore differ a little from the app, which takes the best source for each minute (see
[data.md](data.md)). Weather that isn't there leaves its place empty, and no heart rate is a dash.

## The slots

| Slot | Default source | Type | The user can change it |
|---|---|---|---|
| 1, right | `CaloriesSource` | `SHORT_TEXT` | Yes |
| 3, over the heart rate | `StrapSource` | `SHORT_TEXT` | No |
| 4, the whole picture | `SunSource` | `RANGED_VALUE` | No |
| 5, below on the right | `AlarmSource` | `SHORT_TEXT` | No |

**The strap:** while one measures, a coloured field with a band lies over the heart and the value of the watch. Without a strap the source has no data and
the slot draws nothing, so the heart of the watch shows again. A value that isn't renewed vanishes after three minutes. The
face gets a new value every five seconds at most while the screen is on, else once a minute, and the same one again every two minutes. With the strap
"only for workouts" that happens during a workout.

**After an update a new slot stays empty** until the user picks the face again. Slots 3 to 5 are new since the first version. A slot the user can change keeps
its old source over an update, even with another number; that is why slot 5 is fixed.

**The alarm** is shown when it rings within 24 hours, else the floors stand there. The phone sends its next alarm to the watch whenever it changes.

**The button** at the bottom opens the sports in the watch app (`StartPage`). It is no slot, because an update of the
face would leave a new slot empty.

**Everything can be tapped:** the time and the alarm lead to the alarms, the date to the calendar, the battery to its page, and the rest to the watch app. The
format has no target for the weather, so `WeatherPage` in the watch app looks for the weather app and opens it. The tap on the heart stands after slot 3,
which would keep it to itself.

Without the watch app the slots stay empty, and the face still works.

**Everything stands on the middle axis or the same distance left and right of it:** three values at x = 105, 225 and 345; battery and alarm with their icons outside
and their text inside.

## What the picture means

- **The sun** goes from left to right between the real sunrise and sunset, and is highest in the middle of the day. Behind clouds, rain and snow it is pale.
- **The moon** goes the same way from sunset to sunrise, in one of eight phases as seen from the north. When the real moon rises isn't shown.
- **The sky and the land** fade into each other: morning and evening colours within 1.3 hours of sunrise and sunset, day between them, else night.
- **The place** is known to a tenth of a degree, from the last position the phone or the watch has. Nothing switches a receiver on for it. Without a place,
  or without the watch app, the sun shines from 6:00 to 18:00.
- Rain and snow are drawn into the sky when the weather says so.
- **At rest** the picture is black, with few lit pixels: everything stands where it was, dimmed, without the button and the goal. Of the land only the
  ridge is left. The strap is an outline then.

## Pictures

The format draws neither vector drawables nor the light weight of a variable font. The sources are SVG
files and a page for the digits in `assets/watchface/`; `render.sh` there makes the PNG files.

## Room for text

Tested with the widest values: 28,846 steps, a heart rate of 188, −12°, four digits of floors, an alarm at 12:45 and 100 percent of
battery. Keep that when something moves.
