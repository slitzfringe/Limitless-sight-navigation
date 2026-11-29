# Road labeller

Corrects the model's road mask on recorded frames. Works in any browser, including the VS Code browser.

1. Start the small local server (this computer only): `.\tools\Serve-Labeler.ps1`. Leave it running. It serves `recordings/labeling` and the page at <http://localhost:8765/>.
2. Open <http://localhost:8765/>. The first unlabelled frame appears with the model's road guess shaded blue.
3. Fix each frame: paint road, erase non-road, or use the fill tools. Press **S** to save, then the arrow keys to move on. Moving to another frame saves a changed one automatically. Labels are written to `recordings/labeling/labels/NAME.png` (512x256, white = road).
4. Score the model on your labels: `.\tools\Score-Labels.ps1` (phone connected). It prints mean IoU, precision, recall and leakage and writes `scores/scores.csv`.

If you open `index.html` straight from disk in Chrome or Edge instead, the page falls back to a folder picker and saves into the folder you choose.

What counts as road: the surface vehicles drive on in front of you, including dirt, patches, potholes, speed breakers and road markings. Not road: footpath, kerb, drain, parked vehicles, people, poles, buildings, sky, vegetation and anything where you cannot see the surface.

Start with the frames marked `a_frame_0458`, `a_frame_1174`, `a_frame_1346`, `a_frame_1450` (the flagged hard ones), then the rest in order. About 60 frames is enough for a first score.

The frames hold faces, number plates and exact locations, so `recordings/` is git-ignored. Do not share it without blurring.
