# Electronic shifting

Kinora reads the gear and the battery of a Shimano Di2 with wireless shifters over Bluetooth, without Shimano's app, an account or
the network. The code is `Di2` in `android/core/` (the messages) and `Shifter.kt` in `android/shared/` (the connection).

**It only listens.** Apart from switching notifications on it writes nothing. Settings, D-Fly channels and firmware stay with Shimano's app.

**Measured** on an RD-R7150 with ST-R7170 shifters and two chainrings on 2026-12-31, by listening from a computer. The app itself has not
been on a ride yet. What the messages mean was first learned from the notes of
[garmin-edge-di2](https://github.com/vanderkley/garmin-edge-di2/blob/main/docs/PROTOCOL.md), measured on an RD-M8250 with a single chainring.
This is our own implementation; none of its code is used.

The bike is asleep until a button is pressed. The rear derailleur then advertises the service `18FF`. No pairing and no passkey are needed for
what is below. Shimano's IDs end in `-5348-494d-414e-4f5f424c4500`, which spells "SHIMANO_BLE".

| What | Service | Characteristic |
|---|---|---|
| Gear | `18EF` | `2AC1`, notifies on every shift |
| Coin cells of the shifters | `18EF` | `2AC1`, after connecting |
| Battery | `180F`, the standard one | `2A19`, percent |

A message about the gear has 17 bytes. It comes about four times a second, also before the first shift.

| Byte | Meaning |
|---|---|
| 3 | Chainring, 1 is the small one, `FF` with a single one |
| 4 | Number of chainrings, `FF` with a single one |
| 5 | Cog, 1 is the largest |
| 6 | Number of cogs |

A chainring that makes no sense (more than three, or a higher number than there are) is taken as unknown.

That 1 is the small chainring was measured by [siboehm/karoo](https://github.com/siboehm/karoo/blob/main/docs/shimano-di2.md) on an RD-R8150.
On our bike both numbers were seen, but not compared with the chain.

## The coin cells of the shifters

A message of 6 bytes that begins with `06`, up to three times after connecting. Ours is `06 12 11 00 00 0F`: right and left, both high.

| Byte | Meaning |
|---|---|
| 1 to 4 | One slot each. Upper half: the kind of switch, 0 is an empty slot, 1 a road shifter. Lower half: 1 left, 2 right |
| 5 | Two bits for each slot, the first slot lowest: 0 unknown, 1 low, 2 medium, 3 high |

The same layout is in [Ki2](https://github.com/valterc/ki2), which reads it over ANT. Shimano's app showed both cells green at the same time.
Medium and low were never seen, and how many percent they mean is unknown.

**It doesn't always come.** In six minutes of listening it was missing, and after Shimano's app had been connected it came every time. Why is
unknown. Without it Kinora says nothing about the cells.

Messages that begin with `01` and `04` are ignored.

A power meter of Shimano advertises `18FF` too, but has no `18EF`. Kinora then says that it doesn't tell its gear.

## To find out on the real bike

- Does the message about the coin cells keep coming after some days without Shimano's app?
- What does it say when a cell is low?
- Can the phone and a bike computer be connected at the same time?
