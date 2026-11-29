# 006 Hardening and unit tests (no phone needed)

Date: 2026-11-29.

## What changed
- `RouteMath` (new): geometry (distance, bearing, relative bearing, projection onto the route), coordinate checks, query cleaning and the HTTPS host allowlist. `NavEngine` now calls it instead of keeping its own copies.
- `NavEngine`: only two HTTPS hosts are contacted, redirects are off, replies must be HTTP 200 and at most 4 MB, search and route coordinates are range-checked, routes over 20,000 points are rejected, and the typed destination is no longer logged. Fields shared across threads are volatile and the reroute flag is only changed on the main thread.
- Manifest: cleartext off, network security config, data extraction rules excluding all app data from backup and transfer.
- Build: Java 17 source and target (removes the obsolete-option warnings), R8 for release with keep rules for the QNN and LiteRT libraries, lint set to fail the build on errors.
- `RouteMathTest`: 8 JVM tests (run with `gradle testDebugUnitTest`), all pass.
- `SECURITY.md`, `.editorconfig` added.

## Verified
- `testDebugUnitTest`, `assembleDebug`, `lintDebug` and `assembleRelease` all succeed.
- Secret scan of tracked files found no keys.

## Not verified
- The R8-shrunk release APK was signed with the debug key but not installed: the phone was unplugged. Check that QNN still loads in a release build (`ffnet_loaded backend=qnn`) on the next device session.
