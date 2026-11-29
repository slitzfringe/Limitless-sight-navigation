# 003: Mask containment (2026-11-29)

The previous renderer could join two road branches across an unclassified median.
Diagnostic tint now preserves the gap. Simulated guidance stops where a split
starts instead of suggesting a branch. No camera, lens, or model settings changed.

On the Xiaomi 14 Civi, a synthetic fork triggered a pixel assertion against the
old APK. After installing the fix, the same instrumentation test passed: no
paint outside the mask in the checked region, diagnostic tint only beyond the
fork, and no road tint after three low-confidence frames. Debug build and lint
passed. This test drew the view into a bitmap; it did not capture live footage.
