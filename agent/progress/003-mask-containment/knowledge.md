# 003: Why keep mask gaps?

Flood-fill connectivity in two dimensions does not imply a continuous road
span in every row. The previous row envelope and its stroked outline painted
pixels outside the mask. Clamping the chevron center alone also leaves its
wings unconstrained. Instead, cache paths of actual row runs per mask update
and clip the whole chevron to the candidate path.

The conservative stop at the first missing or split row can suppress a valid
road after a single noisy pixel. This is deliberate for a bench prototype:
there is no route or calibrated geometry to justify choosing a branch. It
does not protect against a model that labels the entire median as road.

With a dedicated test device, run `gradle :app:connectedDebugAndroidTest`.
For an existing bench installation, build `:app:assembleDebug` and
`:app:assembleDebugAndroidTest`, install both APKs with `adb install -r`, then
run `adb shell am instrument -w app.limitlesssight.poc.test/androidx.test.runner.AndroidJUnitRunner`.
No camera or navigation provider is required for the synthetic test.
