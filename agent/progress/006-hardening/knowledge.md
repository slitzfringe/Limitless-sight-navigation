# 006 Knowledge

- Pure logic that does not need Android goes in classes without Android imports (see `RouteMath`) so it can be tested on the JVM with `gradle testDebugUnitTest`.
- The R8 keep rules in `app/proguard-rules.pro` exist because the QNN and LiteRT delegates are loaded through JNI and reflection. If release builds lose NPU speed, check these rules first.
- Network access is limited to hosts listed in `NavEngine.ALLOWED_HOSTS`; add a host there and in `RouteMathTest` when switching routing services.
- Do not log destinations, coordinates or clip locations. Clip notes keep exact locations on purpose, in app-private storage only.
