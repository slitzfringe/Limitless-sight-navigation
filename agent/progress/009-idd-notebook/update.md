# 009 IDD license check and Colab fine-tuning notebook

Date: 2026-11-29.

## License check (IDD)
- The official IDD pages (https://idd.insaan.iiit.ac.in/ and the dataset details page) describe the data (10,003 segmentation images from Hyderabad, Bangalore and outskirts) but did **not** show licence text to me. The terms are shown at registration and download, which I could not read.
- A third-party project that uses IDD states it is under a non-commercial research licence ("academic / personal / research use only") and that a model fine-tuned on it is a derivative and also research-only. This is a secondary source, not the owner.
- Working rule until we read the actual terms ourselves: treat IDD, and any model trained on it, as **non-commercial research only**. Fine for this POC and for benchmarking. Not for a product, an app-store release or a paid pilot.
- Before any commercial plan: read the terms at registration, and ask the IDD authors (IIIT Hyderabad / Intel) for written permission, or retrain on data we own (our Bengaluru recordings plus a commercially licensed set).
- Other licences already noted: FFNet and the Qualcomm QNN libraries fall under the Qualcomm AI Hub terms; SegFormer (NVIDIA) is also non-commercial, so it is not a way around this.

## Notebook
`tools/training/Finetune_FFNet_IDD.ipynb` (open in Google Colab, T4 GPU). It fine-tunes the same pretrained FFNet-78S-LowRes on IDD with road = level3 ids 0 and 2, trains only on a road-versus-rest loss so the 19-class output layout stays the same, and evaluates on our 69 hand-labelled frames (never trained on) with the app's own decision rule. It prints the baseline first; that should be near 0.826, which proves the pipeline matches the app. It exports a W8A8 TFLite through Qualcomm AI Hub only if it beats the baseline.

Not run: written without GPU access and without checking current `qai_hub_models` / AI Hub API names. Cells marked CHECK may need small fixes.

## Next
Run the notebook, bring back `ffnet_idd_w8a8.tflite`, score it with `tools\Score-Labels.ps1` and the on-device speed test, and switch only if it wins.
