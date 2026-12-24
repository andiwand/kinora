# Data

What Kinora stores, and how data from several devices becomes one. This is the model; the file format
is still open (see PLAN.md).

## Three layers

1. **Raw:** what a device measured, exactly as it arrived. Never changed.
2. **Edits:** what the user decided: a title, another sport, a cut, a corrected split. Stored beside
   the raw data, with a time.
3. **Derived:** everything calculated from the first two: the corrected track, the merged day, pace,
   zones, VO2max. A cache: it can be deleted and calculated again. It carries the version of the
   method.

## Sources

Every raw value belongs to a **source**: one sensor on one device, for example the heart rate of the
watch, or the Verity Sense connected to the phone. The same Verity Sense is one source, whichever
device received it or if it recorded by itself.

## Recordings

A **recording** is what one device captured in one workout. It has an ID made on that device, a sport,
a start, an end, and streams of samples (position, heart rate, steps, pressure, motion).

A **workout** is what the user sees. It has one or more recordings. When the phone and the watch both
recorded the same run, that is one workout with two recordings.

- Recordings belong together when they overlap for most of the shorter one and their sports don't
  contradict each other. The user can split and join them.
- Importing or syncing the same recording twice changes nothing: the ID decides.

## Time

- Samples carry the time since the start of the recording from a clock that never jumps, plus one
  anchor in UTC. The time zone is stored with the recording.
- The clocks of two devices differ. Before streams are combined, the difference is estimated from what
  both saw, for example cadence or heart rate.

## Combining

- **Streams are chosen, not averaged.** For each stream and stretch of time the best source wins: for
  heart rate a chest strap or armband before the watch. A gap is filled from the next source. The user can
  choose differently.
- **Positions are the exception.** Two GPS tracks have independent errors, so they may be fused,
  weighted by their accuracy.
- **Counts are never added across devices.** Phone and watch count the same steps. For each stretch
  of time one source counts.
- **A gap is a gap.** Distance over a short loss of GPS may be estimated and is marked so. Heart rate
  is never invented.

## Distance

The raw length of a track is the sum of the great-circle distances between its points, on a sphere
with a radius of 6 371 008.8 m. GPS noise makes it too long, above all when standing still, so the
distance shown to the user comes from the corrected track.
