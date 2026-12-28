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
| Last night's sleep | The watch app | Half an hour, and with every bundle of data |
| Phone and Wi-Fi | The watch app: whether the phone is near, only reachable over the internet, or away, and whether there is a Wi-Fi | When Bluetooth or a Wi-Fi comes; a lost one within five minutes |
| The next alarm, or the floors | The watch app: the alarm that rings first, of the watch or the phone | When an alarm changes |
| Sunrise, sunset, the phase of the moon and when it is up | The watch app, calculated from the date and the place (`Heaven.kt`) | An hour |

The steps can therefore differ a little from the app, which takes the best source for each minute (see
[data.md](data.md)). Weather that isn't there leaves its place empty, and no heart rate is a dash.

## The slots

| Slot | Default source | Type | The user can change it |
|---|---|---|---|
| 1, right | `CaloriesSource` | `SHORT_TEXT` | Yes |
| 3, over the heart rate | `StrapSource` | `SHORT_TEXT` | No |
| 4, the whole picture | `SunSource` | `RANGED_VALUE` | No |
| 5, below on the right | `AlarmSource` | `SHORT_TEXT` | No |
| 6, above the weather | `LinkSource` | `RANGED_VALUE` | No |
| 7, below on the left | `SleepSource` | `SHORT_TEXT` | Yes |

**The order of the slots in the file must never change, and a new one goes last.** The watch remembers the source of a slot by its place in the file, not by its
number. With another order every value would stand in the wrong place after an update.

**The strap:** while one measures, a coloured field with a band lies over the heart and the value of the watch. Without a strap the source has no data and
the slot draws nothing, so the heart of the watch shows again. A value that isn't renewed vanishes after three minutes. The
face gets a new value every five seconds at most while the screen is on, else once a minute, and the same one again every two minutes. With the strap
"only for workouts" that happens during a workout.

**After an update** a new slot gets its source by itself, as tried on an emulator. If one stays empty, picking the face again helps.

**While the watch is locked** it gives the face none of our values, but numbers that mean nothing: a range from 0 to 100, for example. So slots 4 and 6 only draw when
their range is one of ours. The sky then comes from the weather of the watch, which knows whether it is day now and in an hour, and the moon from the format itself.

**Phone and Wi-Fi** is one number: 0 no phone, 1 only over the internet, 2 near, plus 4 with a Wi-Fi, in a range up to 8.

**The alarm** is shown when it rings within 24 hours, else the floors stand there. The phone sends its next alarm to the watch whenever it changes.

**The button** at the bottom opens the sports in the watch app (`StartPage`). It is no slot, because an update of the
face would leave a new slot empty.

**Everything can be tapped:** the time and the alarm lead to the alarms, the date to the calendar, the battery to its page, and the rest to the watch app. The
format has no target for the weather, so `WeatherPage` in the watch app looks for the weather app and opens it. The tap on the heart stands after slot 3,
which would keep it to itself.

Without the watch app the slots stay empty, and the face still works.

**Everything stands on the middle axis or the same distance left and right of it:** three values at x = 105, 225 and 345; sleep and alarm with their icons outside
and their text inside; phone, Wi-Fi and battery centred at the top, and below them one
centred line with the weather, the temperature and the date. The weather is a picture inside the text, so it moves with its width.

## What the user can choose

Hold the face, then edit. It is one face with settings and not several faces, so the slots, their sources and the taps exist once.

| Setting | Choices |
|---|---|
| `place` | 0 the lake, 1 the beach, 2 the coast with the lighthouse, 3 Geneva, 4 Vienna |
| `winter` | 0 as the weather, 1 always, 2 never. It is about the ground: snow falls when the weather says so. The beach has none |
| `motion` | 0 ships and birds move, 1 everything stands still |

**The numbers of the choices must never change,** because the watch remembers them.

- **Snow lies** while the weather says snow. What fell yesterday isn't known.
- **The lake is frozen** when it is below 0 °C now and the highest temperature of the day isn't above it. The sea doesn't freeze.
- **Clouds** come with clouds, rain and snow everywhere but at the lake, and high waves at the coast and the beach with wind, heavy rain and storms.
- **Lights are pictures of their own** (`*_lights`), on from dusk to dawn: the tower, the camp fire, the windows of the towns. In the picture of the night they would shine
  through the one of the day.
- **In Vienna** the water is only the Danube Canal, and the numbers stand on the park at its near bank. So the sun and the moon have no glitter there, which would lie on the lawn.
- **What moves** is drawn as a picture of its own (`m_*`), and its place is calculated from the second of the day, twelve pictures a second. It moves only while the screen is on.
  At rest and while the watch is locked nothing moves.
- **The jet, the wheel and the camp fire** are 24 pictures each, twelve a second (`m_jet_*_01` and so on; the first has no number and is also the one that stands still). The water
  flows in a round of two seconds, and a drop falls for three rounds. The wheel turns from one cabin to the next in that time, once round in half a minute, so its cabins can hang upright.
  The fire flickers in a round of two seconds. They start when the face appears and again with each minute: a face that was just chosen misses the first start, and would stand still until the screen was off once.

- **The light of the tower** goes round in twelve seconds: to the left, towards us, where the lamp flashes, to the right, and away. It is one picture, made narrow and mirrored by the cosine of
  the time. By day the turning light and the burning fire are taken out by a condition, so they cost nothing.
- **On the beach** we stand on the sand and look out to sea: sand from the bottom up to the edge of the waves, then the sea. The numbers stand on the sand, so it gets dark towards us. The horizon is at 238
  there and not at 265, so the sun comes out of the sea about half an hour after sunrise. The palms, the parasol and the chair are a picture of their own (`beach_front_*`), in front of the foam that runs to and fro.

## What the picture means

- **The sun** goes from left to right between the real sunrise and sunset, and is highest in the middle of the day. In the far north it can set after midnight. Behind clouds, rain and snow it is pale.
- **The moon** goes the same way when the real one is up, by day too, but paler then. It trails the sun by its phase: a crescent sets soon after the sun, a full moon
  rises when the sun goes down, and around the new moon the nights have none. Its times are usually within half an hour, at worst an hour, two in the far north. It has thirty
  phases with its seas as seen from the north, and is turned to the left when it rises and to the right when it sets. By day the thinnest moons aren't drawn.
- **One number for two things:** slot 4 has only one value to give. Its place between sunrise and sunset, times 120, is the phase in whole steps, and the rest of a step is for how long
  the moon is up: 0 never, 1 always. `SunSource` writes it, and `watchface.xml` reads it.
- **While the watch is locked** the moon has the eight phases of the format, on a day of twelve hours.
- **The light in the hut** of the lake is on from dusk to dawn, and a few birds fly by day.
- **The sky and the land** fade into each other: morning and evening colours within 1.3 hours of sunrise and sunset, day between them, else night.
- **The place** is known to a tenth of a degree, from the last position the phone or the watch has; the newer one counts. Nothing switches a receiver on for it. Without a place
  the sun shines from 6:00 to 18:00.
- **The apps** draw the same lake. `assets/watchface/draw.py` holds the outlines and writes both the pictures and `Land.kt`; run `spotlessApply` after it. The colours stand there and in
  `Shore.kt`: change both together.
- **The lake stands still in the apps:** the water starts at the same height on every page, 0.72 of the width on the phone and 0.44 on the watch, and what is to be read lies on the
  water. Where buttons or lists must lie over it, on the watch, it is fainter and stays where it is.
- Rain and snow are drawn into the sky when the weather says so.
- **At rest** the picture is black, with few lit pixels: everything stands where it was, dimmed, without the button and the goal. Of the land only the
  ridge is left. The strap is an outline then.

## Pictures

The format draws neither vector drawables nor the light weight of a variable font. The sources are in
`assets/watchface/`: SVG files, those of the lake and the moon written by `draw.py`, and a page for the digits. `render.sh` runs `draw.py` and makes the PNG files.
The pictures of the jet, the wheel and the fire are drawn into `frames/`, which is not in the repository.

## Room for text

Tested with the widest values: 28,846 steps, a heart rate of 188, −12°, four digits of floors, an alarm at 12:45 and 100 percent of
battery. Keep that when something moves.
