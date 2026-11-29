# 005 Accelerator trials

Date: 2026-11-29. Xiaomi 14 Civi (SM8635, Snapdragon 8s Gen 3), Camera 3, stationary street scene.

## Result
Inference dropped from about 700-1000 ms to about 15 ms by moving FFNet-78S-LowRes W8A8 to the Hexagon NPU through the Qualcomm QNN HTP delegate. The live loop now runs at about 15-29 FPS, above the 10 FPS target.

| Backend | Inference ms | Live FPS | Notes |
|---|---|---|---|
| NNAPI (as shipped) | 660-1050 | 0.9-1.3 | Not an accelerator: logcat shows XNNPACK on the CPU took 146 of 154 nodes, and the device has no NNAPI service |
| CPU, 1/2/4 threads | 720-1280 | 0.7-1.1 | Thread count makes no real difference |
| LiteRT GPU delegate | 125-180 | 4-5 | All 154 nodes on the Adreno GPU |
| QNN HTP (V73) | 15 | 15-29 | Chosen |

Stage times with QNN: capture 2-6 ms, prep 1-4 ms, inference 15 ms, post 1-2 ms, overlay update 2-5 ms.

## Changes
- `FfnetRoadSegmenter` takes a backend: `auto` (QNN, then GPU, then CPU), `qnn`, `gpu`, `nnapi`, `cpu`. The app reads the intent extras `backend` and `threads`; default is `auto`. The backend actually used is logged in `ffnet_loaded`.
- Maven dependencies: `litert-gpu`, `qnn-tflite-delegate` and `qnn-runtime` (2.27.0). The runtime AAR already contains the HTP V73 stub and skel libraries.
- Manifest declares `libcdsprpc.so` (not required). Gradle stores native libraries uncompressed so the skel libraries exist as files. `ADSP_LIBRARY_PATH` points at the native library directory before the delegate is created.
- Preprocessing now fills a byte array and copies it once, and the model sample is taken at the model's 1024x512 so no upscaling is needed. Post-processing reads the output in bulk. Prep fell from 40-65 ms to 1-5 ms, post from 11-15 ms to 1-4 ms.
- `tools/Run-LiveBench.ps1 -Backend ... -Seconds ... -Screenshot ...` reads timings from logcat.

## Not adopted from the outside suggestions
- Manual copying of QAIRT libraries, hand-written JNI and the C++ delegate creation: the public Maven AARs and Java API did the same job.
- libyuv: preprocessing is already only a few milliseconds, so native code is not worth adding.

## Caveats
- The mask was checked by eye on the street scene; no accuracy metric has been run.
- The APK is about 79 MB because of the QNN libraries; the Qualcomm AI Hub Model License applies, so review it before distributing the app.
- The first load takes a few seconds (graph preparation).
- Bench only; no use on a road.
