# Issue: road segmentation runs at about 1 FPS

## Symptom
On the Xiaomi 14 Civi (SM8635, Snapdragon 8s Gen 3), FFNet-78S-LowRes W8A8 takes 660-1050 ms per frame, about 0.9-1.3 FPS. The target is at least 10 FPS (under 100 ms).

## Measured breakdown (average per frame)
| Stage | ms |
|---|---|
| Capture | 2-5 |
| Preprocess | 40-65 |
| Inference | 660-1050 |
| Post-process | 11-15 |
| Overlay update | 0-10 |

Inference is about 90% of the frame time.

## Root cause found
The backend reported as "NNAPI" was not using an accelerator.
- Logcat shows "Created TensorFlow Lite delegate for NNAPI" followed by an XNNPACK CPU delegate replacing 146 of 154 nodes. The model ran on the CPU.
- `dumpsys neuralnetworks` reports no `neuralnetworks` service, so there is no NNAPI driver exposing the Hexagon NPU or Adreno GPU to apps.
- CPU with 1, 2 and 4 threads and "NNAPI" all gave about the same speed.

So the app never used the NPU or GPU, and the 1.4 FPS figure was the CPU speed of this model.

## Solutions tried and results
| Step | Result |
|---|---|
| Confirm NNAPI findings with logs | Confirmed (above) |
| LiteRT GPU delegate | All 154 nodes on the GPU, inference 125-180 ms, 4-5 FPS |
| Qualcomm QNN HTP delegate (Hexagon V73) | Inference 15 ms, live loop 15-29 FPS |
| Faster preprocessing and post-processing | Prep 40-65 ms down to 1-5 ms, post 11-15 ms down to 1-4 ms |
| Smaller INT8 model | Not needed |

## Status: resolved
The default backend is `auto` (QNN, then GPU, then CPU). Details are in `agent/progress/005-accelerator-trials/`.
