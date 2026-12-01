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

    // Raised 3D glass (user 2026-12-01 iOS screenshot): search bar, 2D/3D, binoculars and right pill get a top sheen,
    // a soft bottom shade and a lit rim; the inner search field gets its own recessed border. One rebuild per change.
    var raisedSheenAlpha = 0.45f      // white sheen at the top edge, fading out by 55% height
    var raisedShadeAlpha = 0.05f      // black shade at the bottom edge
    var raisedRimWidth = 1.0f         // dp, lit rim
    var raisedRimTopAlpha = 0.95f     // rim brightness at the top
    var raisedRimBottomAlpha = 0.35f  // rim brightness at the bottom
    var fieldBorderWidth = 0.75f      // dp, inner search field border
    var fieldBorderTopAlpha = 0.10f   // black at the field's top edge (recessed)
    var fieldBorderBottomAlpha = 0.90f // white at the field's bottom edge (light catch)
}
