# Thoughts: what we can improve (research notes, 2026-11-29)

Scope: where Limitless Sight stands, what the market and research are doing now, and what we can adopt or try next.
Facts from the web are marked with a source number [n] (list at the end). Ideas and guesses are marked **Idea** or **Guess**, so they are not mistaken for researched facts.

## 1. Where we are today

- Real road segmentation (FFNet-78S-LowRes W8A8) runs on the Hexagon NPU through the QNN HTP delegate. Inference is about 13-15 ms and the live loop runs at 15-29 FPS on the Xiaomi 14 Civi.
- The corridor is a flat, center-biased shape clipped to the road mask. It has no perspective, lane or kerb knowledge.
- Navigation is real now (OSM search and routing, GPS progress, compass bend of the arrows, top pointer, speed, minimap) but only tested for short, on-foot, stationary or hand-carry use.
- Not measured yet: mask accuracy on Bengaluru roads, compass and GPS error, battery and heat, and arrow-to-route alignment at junctions.

The honest gap: the road is found well enough, but the arrows are still a flat overlay in screen space. The market leaders anchor arrows to real road geometry and to the correct lane.

## 2. What the market is doing

### 2.1 Cars (AR head-up displays)
- Mercedes S-Class puts navigation arrows virtually over the correct lane, with a virtual image about 10 m ahead [1]. VW ID.7 uses a near layer for basic data and a far layer for lane-level navigation [1]. Cadillac VISTIQ (2026) highlights approaching vehicles or pedestrians and places arrows in the forward scene [1].
- Mercedes MBUX anchors cues to real landmarks instead of abstract map symbols, and BMW iDrive 9 labels other vehicles with following distance on highways [2].
- Digital headlights can project guidance lines and warning symbols onto the road itself [1].
- Lesson for us: the winning pattern is lane-anchored arrows plus a few high-value hazard marks, not lots of graphics. Our "pattern covers the road" idea needs to stay light so it does not hide the road.

### 2.2 Smart glasses (the target form factor)
- Display glasses on sale now: Meta Ray-Ban Display (600x600 colour lens, 12 MP camera, directions for walking, cycling and transit), Even G2 (text-focused, navigation), RayNeo X3 Pro (full-colour 640x480, about 30 degrees, 3,500 nits average, Snapdragon AR1) [3][4].
- RayNeo X3 Pro is described as the only consumer product that shows colour arrows that appear to sit on the ground and turn with the route [3].
- Even explicitly advises against using its Navigate feature while driving or riding a motorcycle [4]. This is a legal and liability signal for us.
- Google announced Gemini glasses (audio and display types) for fall 2026, with navigation as a core use case on Google Maps [3]. XREAL Aura runs Android XR on a tethered puck [4].
- All current smart-glasses navigation runs on the phone (GPS, maps, routing) and the glasses only display and play audio [3]. This matches our plan: phone does the work, glasses show it.
- Android XR now has a Jetpack Projected library and the Jetpack Compose Glimmer UI toolkit. A phone app can project an activity to connected display glasses and react to whether the glasses are worn [5].
- Lesson for us: our phone-as-glass POC maps directly onto the "projected activity" model. We can later add a second, very small glasses UI (arrow, distance, speed) without rewriting the engine.

### 2.3 Motorcycle helmets
- Helmets with HUDs, cameras and rear-view feeds exist: Forcite MK1S (HUD, 60 fps camera, crash alerts, about $1,099), CrossHelmet X1 (360 degree rear view, Android Auto and CarPlay, $1,500+) [6]. Radar-based rider aids are being added [6].
- Lesson for us: there is room in India for a much cheaper "your phone is the brain" product. Nobody in the results is doing camera-anchored road arrows for riders in unstructured Indian traffic. This is our gap, but also our risk (see section 6).

### 2.4 Visual positioning (VPS)
- Google's ARCore Geospatial API matches what the camera sees against a Street View-derived 3D model to get position and heading that is far better than GPS alone, and it can attach content to any area covered by Street View [7].
- Lesson for us: GPS plus compass will drift in Bengaluru's flyover and tall-building areas. VPS could fix heading and lateral position, at the cost of Google API terms and network use. Needs a coverage and licence check before any use.

### 2.5 India-specific segmentation and datasets
- IDD (India Driving Dataset) and newer models target unstructured Indian roads: IndiSegNet (real-time, beats baselines on IDD in mIoU and F1) [8], IndiVNet (70.48% mIoU at 14 FPS on unstructured scenes) [9].
- TwinLiteNet+ is a lightweight multi-task model for drivable area and lane segmentation [10].
- IIT Madras ASL published an open Chennai camera dataset (CC BY 4.0) and a BEV transformer for lane-free traffic with two-wheelers, autos, buses and pedestrians [11].
- Lesson for us: our Cityscapes-trained FFNet was built for European roads. Indian footpaths, dust, potholes, cows and parked bikes are out of distribution. Fine-tuning on IDD, or swapping to an IDD-trained light model, is the most direct accuracy upgrade.

### 2.6 On-device AI speed (our hardware)
- The new LiteRT Qualcomm AI Engine Direct (QNN) Accelerator replaces the old TFLite QNN delegate, claims up to 100x vs CPU and 10x vs GPU, and fully delegates 64 of 72 test models to the NPU. It also runs small vision-language models (FastVLM) with 0.12 s time to first token on a flagship Snapdragon [12].
- Qualcomm AI Hub offers 175+ pre-optimised models and remote profiling on real Snapdragon devices [13].
- Lesson for us: we used the older delegate route and it works (15 ms). Moving to the new LiteRT QNN Accelerator could simplify the build and open the door to bigger models (depth, VLM) in the same frame budget. The Civi's chip is the 8s Gen 3 (HTP V73), so benchmark there, not on published flagship numbers.

### 2.7 Depth and hazard sensing
- Depth Anything V2 Small (24.8M params, Apache 2.0) gives relative depth; Metric3D v2, UniDepth and Depth Pro give metric depth from one image; YOLO26 depth models predict metres [14]. Base and Large Depth Anything V2 are non-commercial (CC-BY-NC) [14].
- Lesson for us: a small depth model on the NPU could give us a ground plane and distance cues without extra hardware. Guess: relative depth is enough for "how far is the object in my corridor".

### 2.8 Maps and routing for India
- Google Maps Platform lists India pricing with free monthly call tiers per SKU [15]. We currently use free OSM services (Nominatim and the OSM routing server), which are meant for light testing only.
- Lesson for us: for anything beyond personal testing, move to a paid or self-hosted router (OSRM or Valhalla with an India extract) and a proper geocoder. Check Google Navigation SDK terms before relying on it for a wearable or camera overlay.

## 3. Ideas to adapt, ranked by value for effort

### A. Quick wins (days)
1. **Persistence and smoothing.** Smooth the mask and corridor over 3-5 frames and track the corridor with a Kalman filter so arrows do not flicker. Cheap and visible.
2. **Perspective chevrons.** Draw chevrons as trapezoids that shrink with distance along the corridor, with spacing from a simple ground-plane model (camera height and pitch from the gravity sensor). Looks like Forza-style road paint instead of flat icons.
3. **Left-side-of-road bias.** Because India drives on the left, shift the corridor toward the left third of the road when a divider or opposing traffic is detected. The prompt already asked for this.
4. **Route-intent logic.** Before a left turn, slide the arrows toward the left lane at a safe distance; before a U-turn, show a curved hold-and-wait pattern. Use the existing next-turn distance from the router.
5. **Heading fusion.** Blend the compass with GPS course when moving above walking speed. Show a "calibrate compass" hint when the sensor accuracy is low.
6. **Record then score.** We already record clips. Build a small scorer for road IoU, footpath leakage and ego-lane containment on hand-labelled frames. Without this we are guessing.

### B. Medium (weeks)
7. **IDD-trained segmentation.** Fine-tune or swap to a model trained on IDD (IndiSegNet-style, TwinLiteNet+, or FFNet fine-tuned on IDD) and re-quantise W8A8 for the NPU. Compare on our own recorded Bengaluru clips.
8. **Multi-task head.** Road, footpath, lane marking, divider and "do not enter" zones in one pass (TwinLiteNet+ style). Makes the "stay on the road, not the footpath" rule real.
9. **Small object detector on the same NPU frame budget.** YOLO-class detector for people, two-wheelers, autos, buses, dogs and cows. Use it to cut the corridor when something is inside it and to raise a warning mark.
10. **Traffic light state.** Detect lights, classify colour and arrow type, and recolour the arrows (red, amber, green). Needs lane-to-signal association to avoid acting on the wrong light; start with warnings only, never "go".
11. **Monocular depth.** Run a small depth model every few frames to measure the free distance ahead and to place hazards in metres.
12. **Pothole and speed-breaker marks.** Detect potholes or speed breakers and place a small mark at the right depth. India-relevant; needs a labelled Bengaluru set.
13. **Better routing.** Self-hosted routing on an India extract with a two-wheeler profile, turn-by-turn lane hints and live re-route. Remove public-demo-server dependence.
14. **Map-matching.** Snap GPS to the route with a hidden Markov model so progress does not jump at flyovers and parallel roads. This is the "which of the three parallel roads" problem from the original brief.

### C. Bigger bets (months)
15. **Visual positioning.** Use VPS (ARCore Geospatial or an OSS alternative built on Mapillary-style imagery) for lane-level position and heading [7]. Biggest win for the "multiple roads moving the same direction" case.
16. **Fork and flyover understanding.** Detect branch structure in the mask (we already stop at forks) and pick the branch whose bearing matches the route, then draw a short, curved arrow into it. Combine with VPS and map-matching.
17. **Crowd-sourced learning.** With consent, upload only segmentation masks and an anonymous location tile to find where the model fails (construction, new flyovers). Build the Bengaluru training set from rider data.
18. **Glasses output.** Add a projected-display build for Android XR display glasses with a minimal Glimmer UI (arrow, distance, speed, hazard icon) [5]. Keep the heavy camera and model work on the phone.
19. **Audio cues with spatial sound.** Short directional beeps or "left lane" tones as backup when the display is washed out by sun. Low cost, helps accessibility too.
20. **Vision-language assist.** Use a small on-device VLM for rare scenes ("is this road closed?"), never in the control loop, only as an advisory. **Guess:** useful for diagnostics and dataset labelling long before it is safe for guidance [12].

### D. Product thinking
21. **Driver-state aware display.** Dim or hide arrows when speed is high and the road is unclear, so the overlay never competes with the real road. Confidence-gating already exists; extend it to speed.
22. **Beginner-friendly "ghost car".** Show a faint ghost vehicle ahead that drives the planned line, like racing games (the Forza idea). **Idea**, and easy to prototype from the route and corridor.
23. **Day, dusk and night modes.** Check segmentation in rain, glare, dusk and night. Add exposure control and a night-trained head, because most Indian commutes include low light.
24. **Open dataset and community.** Release a labelled Bengaluru road set under an open licence to attract contributors, like the IIT Madras dataset [11].

## 4. Suggested experiment order

1. Score what we have: build the scorer and measure road IoU and footpath leakage on 20 recorded Bengaluru scenes (see `todo.md`). Decision point: fine-tune, swap model, or filter.
2. Add smoothing and perspective chevrons (A1, A2) to improve the look quickly.
3. Try one IDD-trained candidate model on the NPU (B7). Keep it only if IoU improves and latency stays under about 30 ms.
4. Add the object detector (B9) and cut the corridor around obstacles.
5. Add map-matching and left-lane intent (A3, A4, B14).
6. Prototype traffic-light recolouring in warning-only mode (B10).
7. Evaluate VPS coverage in Bengaluru with a small test (C15) before committing.

## 5. Metrics to track for every experiment

- Road IoU, footpath leakage, ego-corridor containment (percent of corridor pixels inside the true road).
- Frame time per stage and total FPS; phone temperature and battery drain over 10 minutes.
- Arrow flicker (frames where the corridor appears or disappears per minute).
- Heading error (compass vs known direction) and route snap errors at junctions.
- For hazards: precision and recall on labelled clips, plus false warnings per minute.

## 6. Risks and rules

- **Safety and law.** Competing glasses vendors tell users not to use navigation while driving or riding [4]. Our app must stay a bench and on-foot test until a closed-road, supervised programme and legal review exist. Never present arrows as the only source of truth.
- **Distraction.** More overlay is not better. Keep the pattern sparse and hide it when unsure.
- **Licences.** Some models and datasets are non-commercial (for example Depth Anything V2 Base and Large [14]). The QNN libraries fall under the Qualcomm AI Hub licence. Public OSM demo servers are for light use only. Google Maps terms must be checked before using Google data with a camera overlay.
- **Privacy.** Recording frames outside private storage, or uploading them, needs explicit consent and face and plate blurring.
- **Compass reliability.** Magnetic noise near metal, bikes and car dashboards is high. Plan for GPS-course fallback and VPS.

## 7. Open questions for the team

- Is the target a rider helmet, a car dashboard phone, or the glasses first? Each needs a different mount, field of view and safety case.
- Which lens do we standardise on (the ultra-wide at about 99 degrees is good for context but distorts edges)? Do we need lens-distortion correction before the ground-plane maths?
- Do we want to stay fully on-device (privacy, latency) or allow optional cloud help (VPS, routing)?

## Sources

[1] AR Car Displays in 2026: Navigation, Warnings and Driver Safety - https://new-businesseurope.com/road-projection/
[2] Augmented Reality for Automotive (metavert.io) - https://metavert.io/industry/augmented-reality-for-automotive
[3] Smart Glasses for Navigation in 2026 - https://www.visiblecompute.com/blog/smart-glasses-for-navigation-2026/
[4] Best smart glasses with a display in 2026 - https://www.framesandfeatures.com/best/with-display/
[5] Android Developers: Display glasses with Jetpack Compose Glimmer; What's New in Android XR - https://developer.android.com/agents/skills/xr/display-glasses-with-jetpack-compose-glimmer/skill and https://android-developers.googleblog.com/2026/06/what-is-new-android-xr.html
[6] Smart Helmets 2025 (ReiseMoto) - https://www.reisemoto.com/blogs/stories/smart-helmets-2025-safety-tech-for-modern-riders
[7] ARCore Geospatial API (Google for Developers) - https://developers.google.com/ar/develop/geospatial
[8] IndiSegNet (ScienceDirect) - https://www.sciencedirect.com/science/article/pii/S2667305326000049
[9] IndiVNet (Scientific Reports) - https://www.nature.com/articles/s41598-025-32305-2
[10] TwinLiteNet+ (ScienceDirect) - https://www.sciencedirect.com/science/article/pii/S0045790625006378
[11] IIT Madras Autonomous Systems Lab, Autonomous Driving and ADAS - https://asl-iitm.github.io/auto_drive/
[12] Unlocking Peak Performance on Qualcomm NPU with LiteRT (Google Developers Blog) - https://developers.googleblog.com/en/unlocking-peak-performance-on-qualcomm-npu-with-litert/
[13] Qualcomm Snapdragon / AI Hub overview (lablab.build) - https://lablab.build/tech/qualcomm/qualcomm-snapdragon
[14] Monocular Depth Estimation Models Compared (Ultralytics) - https://www.ultralytics.com/blog/best-depth-estimation-models
[15] Google Maps Platform designed for India (pricing) - https://mapsplatform.google.com/intl/en_in/pricing/

Note: the search results were short snippets from the pages above, not full articles. Product claims (for example "only consumer product with ground-anchored arrows") come from those pages and should be checked before we repeat them outside the team.
