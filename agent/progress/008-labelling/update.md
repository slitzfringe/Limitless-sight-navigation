# 008 Bengaluru labelling set and scorer

Date: 2026-11-29.

## What exists
- `recordings/labeling/` (git-ignored): 69 frames chosen from the two recorded walks (59 from the 13-minute clip spread evenly plus the flagged hard frames, 10 from the short clip), the current model's mask for each (`premask/`), `manifest.json` and an empty `labels/`.
- `tools/labeler/index.html`: browser labeller that starts from the model mask. Tested with a fake folder (open, paint, save writes `labels/NAME.png`). See `tools/labeler/README.md`.
- `ExportMasksTest` (androidTest): writes the model mask for chosen frames as PNGs; used to make the pre-masks.
- `LabelScoreTest` (androidTest) and `tools/Score-Labels.ps1`: score the live model on saved labels (mean and pooled IoU, precision, recall, leakage of predicted road into non-road). Self-test with labels equal to the model mask gave IoU 1.000.

## Baseline score (current FFNet-78S-LowRes on QNN, 69 labelled frames)
Measured with `.\tools\Score-Offline.ps1` (the saved model masks against your labels; no phone needed, same numbers as `Score-Labels.ps1`).

| Metric | Value |
|---|---|
| Mean IoU per frame | 0.826 |
| Pooled IoU | 0.807 |
| Precision | 0.903 (9.7% of predicted road is not road) |
| Recall | 0.883 |
| Frames with IoU below 0.7 | 9 of 69 |

Long clip (59 frames) mean IoU 0.831, short clip (10 frames) 0.796. Caveat: labels started from the model's mask, so corrections that were not made inflate the score a little; treat 0.81 as an upper bound.

### Two distinct failure modes
1. **Footpaths painted as road** (false road): the pale pavement beside the road, on one or both sides, is labelled road. Worst: `a_frame_1174` (6,379 cells), `a_frame_0364`, `a_frame_0028`, `a_frame_0168`, `a_frame_0755`. This is the leakage the product must avoid, and it is the larger safety issue.
2. **Large dirt, muddy or wide pale road missed** (missed road): `a_frame_1450` (own shadow on pale road, IoU 0.04), `b_frame_0038` (IoU 0.04), `a_frame_0458`, `a_frame_0014`, `a_frame_0001`. These hide the overlay, which is the safe direction.

## Next (needs the user)
1. Decide how to improve footpath leakage: an IDD-trained model that has a separate footpath class is the cleanest fix (needs a GPU), or add a footpath class to the labels and train a small head.
2. Hold out every 4th labelled frame for testing before any fine-tuning; compare any candidate with `Score-Offline.ps1` on the same held-out set.

## Notes
- Labels are 512x256; scoring compares at the model's 256x128 grid.
- Masks only separate road from not-road for now. Footpath leakage is the share of predicted road that is not road in the label.
