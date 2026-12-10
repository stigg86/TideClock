# Tide clock design notes

Two things live here:

- `tide-clock-simulator.html` is a single-file browser simulator of the LED wall-clock version. Open it in any browser. It has three modes: Live (real clock), Fast day (a full tide cycle in about two minutes) and Manual (slider). The tide is a demo sine wave with a 12 h 25 min period, not real port data.
- This file describes the water gradient and the clock markers, so the Android widget (in `app/`) can match the look.

## The LED build in one paragraph

A 16x16 WS2812 matrix (160 mm square) is the water. Only the 13-pixel disc inside it is lit. A 60-LED ring (about 157 mm outside, 145 mm inside) goes around it and works as an analogue clock: one pixel for the minute, one for the hour. Water level follows the tide. The simulator is drawn to scale.

## Water gradient

The gradient is **depth-based**: the pixel at the water surface is the lightest, and the colour deepens over the first ~3 pixel rows below the surface, then stays at the deep colour all the way to the bottom.

| Position | RGB | Hex |
|---|---|---|
| Surface (0) | 110, 225, 255 | `#6EE1FF` |
| Deep (3.2 rows below the surface and beyond) | 8, 60, 150 | `#083C96` |

- In the simulator the fade length is 3.2 pixel rows out of a 13.2-row disc, so about **24% of the face height**. Use that fraction, not a fixed pixel count, so it scales with the widget size.
- Colour is a straight linear blend between the two values, per channel.
- The surface line ripples: two sine waves along x, amplitude about 0.28 and 0.18 of a pixel row, drifting slowly. Skip the ripple if reduced motion is on.
- Empty (unlit) pixels inside the disc are `#161E28` at 90% opacity. Lit pixels glow (soft shadow of their own colour).

Tide level maps straight to fill height: 0% is an empty disc, 100% is a full disc.

### Android equivalent

The widget already draws a vertical `LinearGradient` for the water (`#0096c8` to `#003060`, from the surface to the bottom of the face). To match the LED look, change it to the two values above and add a second stop so the colour settles after about 24% of the face height, for example stops at `0.0` and `0.24`, then clamp.

## Ring (clock) colours

| Item | RGB | Hex |
|---|---|---|
| Hour pixel | 255, 170, 40 | `#FFAA28` |
| Minute pixel | 210, 250, 255 | `#D2FAFF` |
| Hour and minute on the same pixel | 255, 255, 255 | `#FFFFFF` |
| Five-minute marks | 120, 135, 150 | `#788796` |
| Unlit ring pixel | 34, 44, 56 | `#222C38` |

- Hour pixel = `(hour % 12) * 5`, so the hour hand moves in 12 steps. Minute pixel = the minute (0 to 59).
- The hour and minute pixels are drawn about 15% larger than the others and glow.

## Notes

- The existing widget's tide level comes from tideturtle.com. The simulator's wave is only for design, so nothing in it needs porting.
- Hardware plan so far: Pico 2 W with headers, the 16x16 matrix, the 60-LED ring, a 5V 4A supply, in an acrylic case.
