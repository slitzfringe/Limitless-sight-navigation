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
