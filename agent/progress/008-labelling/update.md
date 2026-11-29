# 008 Bengaluru labelling set and scorer

Date: 2026-11-29.

## What exists
- `recordings/labeling/` (git-ignored): 69 frames chosen from the two recorded walks (59 from the 13-minute clip spread evenly plus the flagged hard frames, 10 from the short clip), the current model's mask for each (`premask/`), `manifest.json` and an empty `labels/`.
- `tools/labeler/index.html`: browser labeller that starts from the model mask. Tested with a fake folder (open, paint, save writes `labels/NAME.png`). See `tools/labeler/README.md`.
- `ExportMasksTest` (androidTest): writes the model mask for chosen frames as PNGs; used to make the pre-masks.
- `LabelScoreTest` (androidTest) and `tools/Score-Labels.ps1`: score the live model on saved labels (mean and pooled IoU, precision, recall, leakage of predicted road into non-road). Self-test with labels equal to the model mask gave IoU 1.000.

## Next (needs the user)
1. Label the frames (about 60 for a first score); start with the flagged hard ones.
2. Run `.\tools\Score-Labels.ps1` for the baseline number.
3. Use the same labels to compare an IDD-trained candidate model before switching.

## Notes
- Labels are 512x256; scoring compares at the model's 256x128 grid.
- Masks only separate road from not-road for now. Footpath leakage is the share of predicted road that is not road in the label.

## Baseline result (current FFNet-78S-LowRes W8A8 on QNN, 69 hand-corrected frames)
frames=69 mean_iou=0.826 pooled_iou=0.807 precision=0.903 recall=0.883 leakage_of_predicted=0.097; median frame IoU 0.868.
Mostly good frames (IoU 1.0 on the best) with a long tail of failures. Worst: a_frame_1450 (0.035, own shadow on pale road), b_frame_0038 (0.037), a_frame_0458 (0.285, patched dirt road), a_frame_0014 (0.54), a_frame_0001 (0.60), a_frame_1174 (0.65, leaks into non-road). Misses are mostly missed road (recall) on rough or shadowed surfaces; leakage is lower (about 10% of predicted road). Per-frame numbers: `recordings/labeling/scores/scores.csv`.
Caveat: labels started from the model's own mask, which may bias the labeller toward its output, so true accuracy could be a little lower.
