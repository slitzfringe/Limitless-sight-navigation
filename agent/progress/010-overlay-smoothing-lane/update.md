# 010 Smoothing, ground-plane chevrons, left-lane lean, directed map-matching

Date: 2026-11-30. Code complete; **not yet run on the phone** (it was unplugged). Unit tests (10) pass on the JVM; the app, androidTest APK and lint build.

## What changed
- `RoadOverlayView.setEnhanced(true)` (on in the app, off by default so the old pixel tests keep their meaning):
  - **Frame smoothing:** per-cell score `0.5*previous + 0.5*raw`, a cell turns on at 0.65 and off below 0.35, so a one-frame flicker is ignored and a lasting change follows within about 2 frames. Corridor centre per row is also eased (0.35 per frame). `churn()` reports the share of grid cells that changed on the last update.
  - **Left-lane lean:** corridor centre sits at 40% of road width from the left edge (left-hand traffic). Within 80 m of a left turn it slides to 28%; within 60 m of a right turn or U-turn it eases back to the middle (50%).
  - **Ground-plane chevrons:** chevrons are placed at real distances ahead (2.5-28 m, every 3 m, scrolling away), drawn as shrinking trapezoids from a camera height of 1.4 m, a 75 degree vertical field of view and the phone pitch (from the gravity sensor, camera up = negative gravity pitch), fading with distance and still bending toward the route. They stay clipped to the corridor.
- `RouteMath.projectDirected` and `limitAdvance`, used by `NavEngine.progress`: when moving above 1 m/s with a GPS course, route segments pointing against the travel direction cost 25 m extra (hairpins, flyovers, parallel roads); progress along the route cannot advance faster than about 2x speed (minimum 3 m/s) plus 15 m per fix.
- Tests: `RouteMathTest` +2 (directed branch choice, advance limit); `RoadOverlayTest` +2 (enhanced chevrons and lane lean stay inside the mask, smoothing ignores a one-frame hole but follows a lasting one) - not yet run on the device.
- `ClipReplayTest` takes `-e enhanced 1`; its churn column is now the grid churn after smoothing, so raw and enhanced runs are comparable (`_raw` / `_enh` output folders).

## To verify on the phone
1. `adb shell am instrument -w -e class app.limitlesssight.poc.RoadOverlayTest ...` (all 4 tests).
2. Replay the long clip with `-e enhanced 0` and `-e enhanced 1` and compare churn_median / churn_p95 and visible transitions.
3. Look at the live overlay while pointing at a road: chevrons should sit on the ground and shrink with distance; check the horizon sits right when the phone tilts (flip the sign of the pitch in `MainActivity.pushGuidance` if the chevrons move the wrong way).
4. Outdoor walk with navigation on to check the lean before a turn and progress at a junction.
