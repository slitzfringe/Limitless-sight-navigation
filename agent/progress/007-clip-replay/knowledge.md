# 007 Knowledge

- `ClipReplayTest` is the repeatable way to compare perception changes on real footage without walking outside. Run it before and after any change to the model, thresholds or mask filters and compare `summary.txt`.
- Clip frames are the exact model input (1024x512), so replay results equal what the live app saw.
- Recorded footage and replay outputs live in `recordings/`, which is git-ignored because it contains faces, number plates and exact locations.
- Rough Indian road surfaces and dark shadows are the dominant failure mode of FFNet-78S-LowRes; use hole filling or retraining, not lower thresholds, to fix them.
