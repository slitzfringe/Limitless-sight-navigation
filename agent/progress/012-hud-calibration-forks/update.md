# 012 HUD mode, calibration, fork branch choice, MainActivity split

## What changed
- **HUD tab:** HUD mode hides the camera picture (texture alpha 0) and the road tint and model chip; only chevrons, instruction pill, speed and minimap are drawn. Four sliders (shift left/right, shift up/down, tilt, zoom) register the overlay to a see-through display. Values persist in `SharedPreferences` (`ViewCalibration`). The registration is applied only in HUD mode; the normal phone-screen mode is unchanged.
- **Auto-align:** `ForkMath.vanishingPoint` fits a line to each road edge (rows with a single run), and the overlay takes the median vanishing-point column over 20 model updates, then shifts the overlay so it sits on the grid centre. It needs a straight, clear road and gives up after 150 updates.
- **Fork branch choice (first version):** when a row has several road runs and navigation is active, `ForkMath.chooseRun` follows the run nearest the route bearing (`targetColumn`, 80 degree horizontal FOV), instead of stopping the corridor. Without a route the old behaviour stays (stop at a sustained split). It uses the 15 m lookahead bearing, so the choice only becomes reliable close to the fork; tuning needs a recorded real fork.
- **MainActivity split (877 to 766 lines):** `LensCheck` (pure, JVM tested), `LensResult`, `LensOptions`, `LiveStats`, `HudController`, `DisplayControls`. No behaviour change. Recording and navigation flows remain in the activity.

## Evidence
- JVM tests: `ForkMathTest` 4, `LensCheckTest` 3, `RouteMathTest` 11, all pass. Build and lint pass.
- Device (`RoadOverlayTest`, 7 tests incl. fork side, auto-align on a synthetic trapezoid, HUD tint) pass on the phone.
- Replay of the long walk (`ClipReplayTest`, enhanced, every 3rd frame, 503 frames): vanishing point found in 426 frames, median column 82.1 (grid centre 80), 10th to 90th percentile 55 to 129. The median sits near the centre as expected for a forward-facing walk, but single frames are noisy, so the 20-frame median and a straight road are required.
- Phone screenshot after the refactor: Setup tab renders correctly, camera 3 selected by default.

## Not verified
- Tapping the HUD tab and the sliders on the phone (adb input injection was refused this session, so the new tab was not exercised by hand).
- Behaviour on a real fork, and registration on a real see-through display.
- A mojibake bug from an editing slip (non-ASCII characters in `MainActivity`) was found in a screenshot and repaired before commit.
