package com.digiflash.app.engine

/**
 * Tunable parameters for the DigiFlash direct-flash digicam pipeline.
 * All scalar sliders live in [0f, 1f].
 */
data class FlashParams(
    val flashPop: Float = 0.72f,
    val bgFalloff: Float = 0.70f,
    val warmth: Float = 0.68f,
    val contrast: Float = 0.72f,
    val vignette: Float = 0.65f,
    val grain: Float = 0.22f,
    val dateStamp: Boolean = false,
    val redWash: Float = 0.0f,
) {
    fun clamped(): FlashParams = copy(
        flashPop = flashPop.coerceIn(0f, 1f),
        bgFalloff = bgFalloff.coerceIn(0f, 1f),
        warmth = warmth.coerceIn(0f, 1f),
        contrast = contrast.coerceIn(0f, 1f),
        vignette = vignette.coerceIn(0f, 1f),
        grain = grain.coerceIn(0f, 1f),
        redWash = redWash.coerceIn(0f, 1f),
    )
}

enum class FlashPreset(
    val label: String,
    val subtitle: String,
    val params: FlashParams,
) {
    G7X_FLASH(
        label = "G7X Flash",
        subtitle = "Warm bronzed direct flash",
        params = FlashParams(
            flashPop = 0.72f,
            bgFalloff = 0.70f,
            warmth = 0.68f,
            contrast = 0.72f,
            vignette = 0.65f,
            grain = 0.22f,
            dateStamp = false,
            redWash = 0.0f,
        ),
    ),
    NIGHT_OUT(
        label = "Night Out",
        subtitle = "Harsh flash & crushed blacks",
        params = FlashParams(
            flashPop = 0.88f,
            bgFalloff = 0.88f,
            warmth = 0.58f,
            contrast = 0.86f,
            vignette = 0.84f,
            grain = 0.30f,
            dateStamp = false,
            redWash = 0.0f,
        ),
    ),
    WARM_2008(
        label = "Warm 2008",
        subtitle = "Vintage CCD amber & grit",
        params = FlashParams(
            flashPop = 0.55f,
            bgFalloff = 0.52f,
            warmth = 0.88f,
            contrast = 0.54f,
            vignette = 0.58f,
            grain = 0.45f,
            dateStamp = true,
            redWash = 0.0f,
        ),
    ),
    CRISP_FLASH(
        label = "Crisp Flash",
        subtitle = "Neutral punchy direct light",
        params = FlashParams(
            flashPop = 0.80f,
            bgFalloff = 0.68f,
            warmth = 0.28f,
            contrast = 0.80f,
            vignette = 0.55f,
            grain = 0.14f,
            dateStamp = false,
            redWash = 0.0f,
        ),
    ),
    RED_LIGHT(
        label = "Red Light",
        subtitle = "Moody red-amber flash wash",
        params = FlashParams(
            flashPop = 0.68f,
            bgFalloff = 0.78f,
            warmth = 0.75f,
            contrast = 0.76f,
            vignette = 0.78f,
            grain = 0.28f,
            dateStamp = false,
            redWash = 0.55f,
        ),
    ),
}
