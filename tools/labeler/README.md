# Road labeller

A single-page tool for correcting the model's road mask on recorded frames. No install and no server. Use Chrome or Edge.

1. Open `tools/labeler/index.html` in the browser.
2. Click **Open labeling folder** and choose `recordings/labeling` (it holds `images/`, `premask/`, `manifest.json` and an empty `labels/`). Allow read and write access when asked.
3. Fix each frame: paint road, erase non-road, or use the fill tools. The blue shading starts from the current model. Press **S** to save, then the arrow keys to move on. Moving to another frame saves a changed one automatically.
4. Labels are saved as `labels/NAME.png` (512x256, white = road).
5. Score the model on your labels: `.\tools\Score-Labels.ps1` (phone connected). It prints mean IoU, precision, recall and leakage and writes `scores/scores.csv`.

What counts as road: the surface vehicles drive on in front of you, including dirt, patches, potholes, speed breakers and road markings. Not road: footpath, kerb, drain, parked vehicles, people, poles, buildings, sky, vegetation and anything where you cannot see the surface.

Start with the frames marked `a_frame_0458`, `a_frame_1174`, `a_frame_1346`, `a_frame_1450` (the flagged hard ones), then the rest in order. About 60 frames is enough for a first score.

The frames hold faces, number plates and exact locations, so `recordings/` is git-ignored. Do not share it without blurring.
