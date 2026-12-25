# Store pictures

What Google Play shows of Kinora. Everything is made-up data of an invented person.

| Pictures | From | In the repository |
|---|---|---|
| Phone, seven scenes in a drawn phone | `capture.py phone`, then storeframe with `frames/kinora.json` | No: `screenshots.yml` takes them for every release |
| Watch app, five scenes, raw | `capture.py watch`. Google Play wants them square, without a frame or added text | No, the same |
| Watch face, three times of day | By hand, see below | Yes |
| Feature graphics and icons | `graphics/render.sh` | Yes |

The headlines and their order are in `frames/kinora.json`. All of it ends in
`android/fastlane/metadata/`, from where fastlane uploads it.

```sh
python3 -m venv .venv && .venv/bin/pip install -r scripts/requirements-dev.txt
(cd android && ./gradlew :phone:assembleDebug :wear:assembleDebug)
ANDROID_SERIAL=emulator-5554 scripts/screenshots/capture.py phone raw/phone/en-US
ANDROID_SERIAL=emulator-5556 scripts/screenshots/capture.py watch raw/watch/en-US
.venv/bin/python -m storeframe frame screenshots/frames/kinora.json --platform android \
  --captured raw/phone --out framed --locale en-US
scripts/screenshots/store.py --phone framed --watch raw/watch --stage
```

The script removes Kinora from the emulator first and sets its clock. It refuses a real device.

**The watch face** takes steps, heart rate and weather from the watch, and an emulator has none. For
its pictures the values were written into a temporary copy of `watchface.xml` (`[STEP_COUNT]`,
`[HEART_RATE]`, `[WEATHER.…]`, the connection to the phone), built, and taken at 10:24, 16:05 and 21:47.
Give the emulator a place with `cmd location providers`, else there is no dusk, and uninstall the face first if sleep or calories stay
empty. Take them again when the face changes, and run `graphics/render.sh` afterwards.
