package com.duc1607.resolutionchanger

object DefaultResolutions {
    val p26 = listOf(
        Resolution(1440, 1440, "1:1 (System default)"),
        Resolution(1440, 1920, "3:4 Portrait"),
        Resolution(1440, 2560, "9:16 Portrait"),
        Resolution(1440, 2880, "1:2 Portrait"),
    )

    val q25 = listOf(
        Resolution(720, 720, "1:1 (System default)"),
        Resolution(720, 772, "A bit taller than square"),
        Resolution(720, 960, "3:4 Portrait"),
        Resolution(720, 1280, "9:16 Portrait"),
        Resolution(720, 1440, "1:2 Portrait"),
    )

    fun forDevice(device: String) = if (device == "Q25") q25 else p26

    /** Ticked until the user chooses: square and 3:4. */
    val defaultKeys = setOf("1440x1440", "1440x1920", "720x720", "720x960")
}
