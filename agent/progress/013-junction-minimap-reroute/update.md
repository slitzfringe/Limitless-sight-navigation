# 013 T-junction guidance, minimap, fast reroute

Reported from the bike test: (1) at a T junction with a right turn in 10 m the chevrons showed both straight and right, (2) the minimap sometimes vanished and showed only the route, (3) rerouting was slow.

## T junction (`RoadOverlayView`)
- Cause: the junction opens as one wide road run, so the old "fork" logic (several runs) never fired, and the corridor widened with the road and was centred on it.
- Fix (enhanced mode, left/right turn within 45 m): rows beyond the turn point slide to the turn side (84% right, 16% left over 8 m), the corridor is never wider than the nearest rows, and guidance stops 12 m after the turn point, so the road straight ahead gets no chevrons.
- Test: `RoadOverlayTest.tJunctionGuidanceGoesOnlyToTheRoadBeingTurnedInto` (synthetic T on the phone). Not yet tried at a real junction.

## Minimap (`NavEngine`, `RoadOverlayView`)
- Vanishing cause: the route was drawn from route vertices only, and OSRM puts vertices hundreds of metres apart on straight roads. With the nearest vertex far behind, one point was left and the map hid itself (needs 2 or more points). Now the route is sliced from 20 m behind to 100 m ahead and resampled every 8 m (`RouteMath.slice`, `resample`, unit tested).
- Other roads: OpenStreetMap roads within 300 m are fetched from Overpass (excluding footpaths) and drawn grey under the route. Refreshed after moving 110 m, on its own thread so it can never delay a reroute. Hosts: `-ProadsUrl=...` build setting, plus `overpass.openstreetmap.fr` as fallback.
- Measured today: the public Overpass servers took 11 to 34 s or answered 502/504, so other roads can appear late or not at all. The route line does not depend on it. A self-hosted Overpass or a paid map API is the real fix.

## Rerouting (`RouteMath.offRouteEvidence`, `NavEngine`)
- Before: needed 35 m off the route, then waited up to 10 s between attempts. Walking that took about 25 s.
- Now: off route when the fix is further than GPS noise explains (at least 18 m, or 1.3 times the reported accuracy), or when moving at 2.5 m/s or more, heading more than 70 degrees away from the route and already more than the GPS error away. Two consecutive fixes confirm it, then the reroute starts; cooldown 4 s.
- Expected delay for a vehicle: about 2 s (two fixes at 1 Hz) plus the route request. Measured route request: 0.2 to 1.4 s. So roughly 2.5 to 3.5 s. Not measured on the road. Walking is slower because course is unreliable at low speed (distance rule only).
- Risk: a lower threshold can reroute on bad GPS. Accuracy is factored in; watch for false reroutes in urban canyons.

## Tests
JVM: `RouteMathTest` 13, `ForkMathTest` 4, `LensCheckTest` 3, all pass. Device: `RoadOverlayTest` 9 pass, including the T junction and the minimap with other roads. Build and lint pass.
