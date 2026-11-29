# Knowledge: 004 live profiling

## Context
Perception was at about 1.4 FPS and its cost split was unknown. The overlay also looked misaligned on the live preview.

## Tried
- Timing every stage: inference dominates (660-750 ms of ~800).
- Removing the 1 s throttle: no change, because inference was already slower than 1 s per frame.
- CPU with 1, 2 and 4 threads against NNAPI: no consistent winner, all about 1 FPS.
- Sampling the whole TextureView: it included black letterbox bars, which produced false road cells outside the picture. Cropping to the content rect fixed this.
- Corridor carry-over across ambiguous rows: rejected, because it painted into the first rows of a real fork. Ambiguous rows now stay blank and only scanning continues.

## Chosen
- Keep FFNet-78S-LowRes with NNAPI-first and CPU fallback for now.
- Squash the 4:3 frame to the model's 2:1 input rather than cropping it, so the full field of view is kept.
- Intersect the corridor with the road path to keep guidance inside the mask.

## Open
- Speed needs a QNN/NPU path or a smaller model.
- The corridor has no perspective, lane or kerb knowledge and no route intent.
