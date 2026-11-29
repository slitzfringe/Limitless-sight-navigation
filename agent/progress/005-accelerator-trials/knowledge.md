# Knowledge: 005 accelerator trials

## Context
Inference was the bottleneck (about 90% of frame time). The "NNAPI" backend was thought to be an accelerator.

## What we learned
- Logcat showed the NNAPI delegate created but XNNPACK handling 146 of 154 nodes, and `dumpsys neuralnetworks` had no service. NNAPI therefore gave only CPU speed.
- The LiteRT GPU delegate takes all 154 nodes and gives 125-180 ms, a 5x gain with no vendor libraries.
- The QNN HTP delegate from Maven works on this SM8635 with the bundled V73 libraries, with `ADSP_LIBRARY_PATH` set and native libraries extracted. 15 ms per frame.

## Tried and rejected
- CPU thread tuning: no gain.
- GPU sustained-speed option: no clear change over the default.
- Hand-written JNI and libyuv (from an outside suggestion): not needed.

## Chosen
- `auto` backend order QNN, GPU, CPU, so the app still runs on phones without a usable HTP.

## Gotchas
- `uiautomator dump` sometimes fails with a null root; the bench script retries.
- The diagnostics file can lose lines if it is deleted while the app runs; the bench script reads logcat instead.
- Screenshots are scaled, so tap coordinates must come from the uiautomator bounds.

## Open
- Accuracy for Bengaluru roads, corridor geometry and route intent are unchanged and are the next real limits.
