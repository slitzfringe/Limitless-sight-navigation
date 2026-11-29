# Security notes (bench POC)

Limitless Sight is a stationary and on-foot bench tool. It handles camera frames, GPS position and typed destinations, so these controls apply.

## Controls in place

| Area | Control | Where |
|---|---|---|
| Network | HTTPS only; cleartext disabled; user-installed CAs not trusted | `res/xml/network_security_config.xml`, manifest |
| Network | Only two hosts are ever contacted (`nominatim.openstreetmap.org`, `routing.openstreetmap.de`); redirects are not followed; non-200 replies and responses over 4 MB are rejected | `NavEngine.get`, `RouteMath.isAllowedUrl` |
| Input | Destination text is trimmed, stripped of control characters and capped at 120 characters before use | `RouteMath.sanitizeQuery` |
| Input | Search and route coordinates are range-checked; routes over 20,000 points are rejected | `RouteMath.validCoordinate`, `NavEngine.fetchRoute` |
| Privacy | The typed destination and coordinates are not written to logs or diagnostics | `NavEngine` messages |
| Privacy | Backup and device transfer are disabled for all app data, including clips and location notes | manifest, `res/xml/data_extraction_rules.xml` |
| Privacy | Clips are saved in app-private external storage; only the user can copy them off over USB | `ClipRecorder` |
| Permissions | Camera and location are requested at the point of use; location only for navigation and clip notes | `MainActivity` |
| Build | Release builds are shrunk by R8 and are not debuggable; signing keys are never committed | `app/build.gradle` |
| Tests | JVM unit tests cover geometry, input cleaning and the host allowlist | `RouteMathTest` |

## Known gaps

- Public OpenStreetMap demo servers are used for search and routing. They are for light testing, give no service guarantee and see the user's rough position and destination. Replace with a self-hosted or paid service before any wider use.
- Clip notes contain exact coordinates and an address. Treat the folder as personal data; blur faces and number plates before sharing clips.
- Model and QNN libraries come from public Maven artifacts; pin and verify checksums before release.
- No certificate pinning. Add it if the services move to our own domain.
- The release build has been compiled but not yet run on a device.
- Navigation is not safety certified. Never use it while riding or driving.

## Reporting

Open a private issue or contact the maintainer directly; do not post details publicly.
