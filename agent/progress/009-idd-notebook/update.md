# 009 IDD license check and Colab fine-tuning notebook

Date: 2026-11-29.

## License check (IDD) - confirmed from the actual agreement (pasted by the user, 2026-11-29)
The IDD Research Use License says:
- Free for non-commercial use: academic research, teaching, publications or personal experimentation.
- Must cite IDD (the website or its preferred paper) in any work that uses it.
- The dataset and modified versions must not be distributed. Derivative works that are abstract representations, such as trained models, may be distributed, as long as they do not let anyone recover the data.
- Commercial use of the dataset **or any derivative work** is not permitted, including selling it or using it to gain commercially.
- No identifying people, vehicles or organisations (faces, number plates). Paper figures must not show faces or plates.
- All other rights are reserved by the IDD team.

What this means for us:
- Training on IDD for this POC and for benchmarking is allowed. A model trained on it counts as a derivative work, so it is **not allowed in a commercial product, paid pilot or monetised release**. Sharing the trained `.tflite` for research is allowed; sharing IDD images or our IDD-derived data is not (the notebook only reads them from the user's Drive).
- Keep the IDD-trained model out of the git repository and out of any store build; keep a clear label on it (`research-only, IDD`).
- If we go commercial, ask the IDD team for written permission, or train on data we own (our Bengaluru recordings, once labelled and blurred) plus commercially licensed data.
- Cite IDD in any write-up.
- Our recordings contain faces and plates; blur them before sharing any frames.
## Notebook
`tools/training/Finetune_FFNet_IDD.ipynb` (open in Google Colab, T4 GPU). It fine-tunes the same pretrained FFNet-78S-LowRes on IDD with road = level3 ids 0 and 2, trains only on a road-versus-rest loss so the 19-class output layout stays the same, and evaluates on our 69 hand-labelled frames (never trained on) with the app's own decision rule. It prints the baseline first; that should be near 0.826, which proves the pipeline matches the app. It exports a W8A8 TFLite through Qualcomm AI Hub only if it beats the baseline.

Not run: written without GPU access and without checking current `qai_hub_models` / AI Hub API names. Cells marked CHECK may need small fixes.

## Next
Run the notebook, bring back `ffnet_idd_w8a8.tflite`, score it with `tools\Score-Labels.ps1` and the on-device speed test, and switch only if it wins.
