# 011 Compass learning and swappable endpoints

- **Compass:** `NavEngine` now learns the compass error from the GPS course while moving (speed above 1.2 m/s). The first sample sets the offset; later samples nudge it with gain 0.2 and are ignored when the camera is more than 50 degrees from the course (user looking aside). `RouteMath.learnCompassOffset` is unit tested (11 tests pass).
- **Endpoints:** search and routing URLs come from `BuildConfig`, set with `-PsearchUrl=... -ProuteUrl=...` (https only; allowed hosts are derived from them). Defaults are still the public OSM demo servers.
- **Not verified outdoors:** the learned offset needs a real walk.
- **Not done:** traffic-light colour, obstacle warnings, fork branch choice, MainActivity split. They need data, licence checks or outdoor clips first.
