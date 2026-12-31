# Electronic shifting

Kinora reads the gear and the battery of a Shimano Di2 with wireless shifters over Bluetooth, without Shimano's app, an account or
the network. The code is `Di2` in `android/core/` (the messages) and `Shifter.kt` in `android/shared/` (the connection).

**It only listens.** Apart from switching notifications on it writes nothing. Settings, D-Fly channels and firmware stay with Shimano's app.

**Not tested with a real bike yet.** What the messages mean was learned from the notes of
[garmin-edge-di2](https://github.com/vanderkley/garmin-edge-di2/blob/main/docs/PROTOCOL.md), measured on an RD-M8250 with a single chainring.
This is our own implementation; none of its code is used.

The bike is asleep until a button is pressed. The rear derailleur then advertises the service `18FF`. No pairing and no passkey are needed for
what is below. Shimano's IDs end in `-5348-494d-414e-4f5f424c4500`, which spells "SHIMANO_BLE".

| What | Service | Characteristic |
|---|---|---|
| Gear | `18EF` | `2AC1`, notifies on every shift |
| Battery | `180F`, the standard one | `2A19`, percent |

A message about the gear has 17 bytes. Shorter ones say something else and are ignored.

| Byte | Meaning |
|---|---|
| 3 | Chainring, `FF` with a single one. **A guess** |
| 4 | Number of chainrings, `FF` with a single one. **A guess** |
| 5 | Cog, 1 is the largest |
| 6 | Number of cogs |

A chainring that makes no sense (more than three, or a higher number than there are) is taken as unknown.

A power meter of Shimano advertises `18FF` too, but has no `18EF`. Kinora then says that it doesn't tell its gear.

## To find out on the real bike

- Do bytes 3 and 4 hold the chainring, and which number is the large one?
- Is the gear known before the first shift? Kinora reads `2AC1` once when that is allowed.
- Can the phone and a bike computer be connected at the same time?
