package com.iosmaps.rea

/**
 * LiveTune — the 2D/3D button's settings, held in the app (user 2026-11-30: "I wanted to flip the settings",
 * no server). Tapping the 2D/3D glass circle (MapChrome.PitchButton → MainActivity.onPitchTap → applyPitch)
 * flips the view at once using these values; nothing is fetched or polled.
 *  - pitchTiltDeg — camera tilt for "3D" (Google Maps-style tilted flat map; 2D = 0).
 *  - pitchMinZoom — "3D" also zooms in to at least this level; 0 = never change the zoom.
 *  - pitchAnimMs  — length of the tilt animation (0 = jump).
 *  - buildings3d  — Google's raised 3D building blocks on/off (false = flat footprints only, like Google Maps).
 * Each tap logs "pitch tap ..." to DiagLog (imelog/iosmaps-map). Changing a value here needs one rebuild.
 */
object LiveTune {
    var pitchTiltDeg = 45f
    var pitchMinZoom = 0f
    var pitchAnimMs = 400
    var buildings3d = false

    // Satellite chrome (user 2026-12-01 iOS screenshot): over satellite/hybrid the search bar, 2D/3D, binoculars and
    // right pill use dark glass + white glyphs; the inner search field has its own thin border in both modes.
    var darkGlassFill = 0.38f         // black body alpha of dark glass
    var darkGlyphAlpha = 0.92f        // white 2D/3D text + binoculars + map-mode icon on dark glass
    var darkPlaceholderAlpha = 0.70f  // white magnifier / "Maps" / mic / avatar on the dark search bar
    var darkFieldFill = 0.14f         // white alpha of the inner search field on the dark bar
    var fieldBorderWidth = 0.75f      // dp, inner search field border
    var fieldBorderLightAlpha = 0.08f // black border alpha on the light map
    var fieldBorderDarkAlpha = 0.30f  // white border alpha on satellite
}
