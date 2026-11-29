# 008 Knowledge

- The labeller needs no server: the browser's File System Access API (Chrome/Edge) reads and writes the `recordings/labeling` folder directly.
- Always start labelling from the model's mask (`premask/`); correcting is several times faster than drawing from scratch.
- Keep scoring on the same label set when comparing models, so numbers are comparable. Do not train on the labelled frames you score on; split them first (for example every 4th frame held out) before any fine-tuning.
