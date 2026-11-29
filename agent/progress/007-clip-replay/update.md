# 007 Clip replay on real Bengaluru walking footage

Date: 2026-11-29. Two clips recorded on foot with the in-app Record button (Camera 3, QNN backend), near Sakamma Layout / B Narayanapura, dusk into night.

| Clip | Length | Frames | Notes |
|---|---|---|---|
| `20261129_174315` | 49 s | 94 | Short, stationary-ish start |
| `20261129_175510` | 13 min | 1509 | Walk toward the destination, turned back midway |

Frames stay on the laptop in `recordings/` (git-ignored, personal data) and on the phone.

## How to replay
```
adb shell am instrument -w -e class app.limitlesssight.poc.ClipReplayTest -e clip <clip folder> app.limitlesssight.poc.test/androidx.test.runner.AndroidJUnitRunner
adb pull /sdcard/Android/data/app.limitlesssight.poc/files/replay recordings\replay
```
The test runs the real model and overlay on each saved frame (optionally `-e every 3`) and writes `metrics.csv`, `summary.txt` and overlay images of the 8 most unstable and the first 8 hidden frames. No labels are needed.

## Results (no ground truth yet; these measure stability, not accuracy)
| Clip | Road visible | Mean road fraction | Churn median / p95 | Visible transitions | Longest hidden run | Replay FPS |
|---|---|---|---|---|---|---|
| 174315 | 98.9% | 0.39 | 0.073 / 0.221 | 1 | 1 frame | 24.5 |
| 175510 | 99.7% | 0.42 | 0.078 / 0.249 | 3 | 4 frames (about 2 s) | 18.6 |

Churn is the share of mask cells that change between frames 0.5 s apart while walking, so a median near 7-8% is mostly real motion.

## What the flagged frames show
- **Rough, patched or muddy road is labelled non-road.** Dirt, repair patches, wet dark asphalt and construction debris leave large holes or whole missing areas in the mask. This caused the hidden run around frames 458-461.
- **Shadows and a dark foreground** (own shadow on pale road) cut the mask to a few specks; the overlay hides, which is the safe behaviour.
- **Close auto-rickshaw or vehicle** at the edge removes a large part of the road, as expected.
- **Light road, parked cars and scooters** are handled well; the mask stops at car sides.
- The model was trained on European Cityscapes streets, so Indian road surfaces are the main weakness.

## Experiment: fill enclosed holes in the road mask (rejected)
Tried filling non-road patches fully enclosed by road (not touching the frame edge), limited to 150 or 400 grid cells, on the long walk clip (every 2nd frame, 755 frames). The visible metrics were identical:

| Hole limit | Road visible | Mean confidence | Visible transitions | Longest hidden run | Mean cells filled per frame |
|---|---|---|---|---|---|
| off | 99.9% | 0.970 | 1 | 1 | 0 |
| 150 | 99.9% | 0.970 | 1 | 1 | 17 |
| 400 | 99.9% | 0.970 | 1 | 1 | 23 |

The filter touches under 0.5% of road cells. The images show it fills potholes and small dirt patches inside the road, while the large pale or dirt areas the model calls non-road are open to the frame edge and are not filled. It would also paint over small objects in the lane, which conflicts with the rule that guidance must not cover obstacles (`RoadOverlayTest` keeps small holes unpainted). Decision: not adopted and the experiment code was removed; the real fix is a model that knows Indian road surfaces.

## Decisions and next steps
1. Fine-tune or swap to an IDD-trained model; use these frames (after hand-labelling about 60) as a held-out Bengaluru set.
2. Do not spend more time on mask filters for dirt and patch surfaces (see the experiment above).
3. Record more scenes in good daylight, rain and in traffic; `todo.md` lists them.
4. Walking clips now also save `track.csv` (GPS every 2 s), so each frame can be matched to a place.

## Also verified on the device today
- The R8-shrunk release APK (signed with the debug key for the test) loads QNN: `ffnet_loaded backend=QNN-HTP`, infer 13 ms, 16.7 FPS live. The release build is safe for the NPU path.
- `uiautomator dump` fails with "could not get idle state" while the camera preview runs, so `tools\Run-LiveBench.ps1` may not find its button; tap by coordinates (screen 1236x2750) as a fallback.
