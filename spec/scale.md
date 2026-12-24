# RENPHO scales

RENPHO's scales reach Google Health only through RENPHO's cloud. Kinora reads them directly over Bluetooth,
without their app, an account or the network. The code is `Renpho` in `android/core/` (the messages) and
`Scale` in `android/phone/` (the connection).

The scale is only awake while somebody stands on it, so the phone searches until it appears. **Not tested with
a real scale yet.** Which of the three protocols a scale speaks depends on its model.
The one we have is an ES-CS20M, going by its product page; the project below was made for the same model.

What the messages mean was learned from [renpho-escs20m](https://github.com/ronnnnnnnnnnnnn/renpho-escs20m) (MIT
licence). This is our own implementation.

All services have 16-bit IDs on the Bluetooth base UUID. The last byte of a connected message is the sum of all
bytes before it.

## 1. Broadcast only

No connection. Company ID `0xFFFF` in the advertisement, data starting with `AA BB`:

| Bytes | Meaning |
|---|---|
| 15 | Bit 0: the weight is final |
| 17–18 | Weight in 0.01 kg, low byte first |

## 2. The QN family

Notifies on `FFF1`, listens on `FFF2`; other models use `FFE1` and `FFE2`, and `FFE3` (`FFE4` for the time).
Numbers have the high byte first.

| Starts with | Meaning | We answer |
|---|---|---|
| `10 0B` | Weight in 0.01 kg at 3–4, final when byte 5 is 1 | |
| `10 0E`, `10 0F` | Weight at 5–6, state at 4 (2 is the end), body fat in 0.1 % at 11–12 | |
| `12` | Which unit? | `13 09 …`: kilograms |
| `14` | What time is it? | `20 08 …`: seconds since 2000 in China's time zone, low byte first |
| `21` | Who are you? | `A0 0D …`: a guest, with sex, age and height when they are known, so that the scale can work out body fat |

As a guest nothing about the person is stored on the scale.

## 3. The `55 AA` family

Notifies on `2A10`. Bytes 3–4 are the length of the content, then:

| Byte 2 | Meaning |
|---|---|
| `14` | Weight in 0.01 kg at 6–9, final when the low half of byte 5 is 1 |
| `18` | The result: weight at 8–11, body fat in 0.1 % at 16–17 |
