package tech.shaffersoftworks.remotescreens.server.render.theme

/** RPI wall panel dark greys, teal and blue (built-in document theme; see [Themes]). */
object Rpi {
    const val Page = 0xFF494949.toInt()
    const val Card = 0xFF333333.toInt()
    const val CardHeader = 0xFF494949.toInt()
    const val CardEdge = 0xFF000000.toInt()
    const val Header = 0xFF494949.toInt()
    const val HeaderDark = 0xFF2F2E2E.toInt()
    const val Nav = 0xFF2F2E2E.toInt()
    const val NavOn = 0xFF14E1BA.toInt()
    const val NavLine = 0xFF03DAC5.toInt()
    const val Ink = 0xFFFFFFFF.toInt()
    const val InkSoft = 0xFFCACACA.toInt()
    const val InkDim = 0xFF939393.toInt()
    const val InkFaint = 0xFF5C5C5C.toInt()
    const val InkDark = 0xFF000000.toInt()
    const val Divider = 0xFF4A4A4A.toInt()
    const val Track = 0xFF1B1B1B.toInt()
    const val Accent = 0xFF14E1BA.toInt()
    const val AccentDark = 0xFF1DA48C.toInt()
    const val AccentSoft = 0xFF03DAC5.toInt()
    const val Blue = 0xFF0986DB.toInt()
    const val Home = 0xFF14E1BA.toInt()
    const val HomeStrip = 0xFFFFFFFF.toInt()
    const val WeatherTitle = 0xFFFFBB33.toInt()
    const val Strip = 0xFF3B3B3B.toInt()
    const val Ok = 0xFF289907.toInt()
    const val Warn = 0xFFF57C00.toInt()
    const val Danger = 0xFFA21C1C.toInt()
    const val Scrim = 0xCC000000.toInt()
    const val Key = 0xFF5C5C5C.toInt()
    const val KeyOn = 0xFF14E1BA.toInt()
    const val KeyOnInk = 0xFF2F2E2E.toInt()
    const val PastelYellow = 0xFFFFC94D.toInt()
    const val PastelOrange = 0xFFFF9800.toInt()
    const val PastelRed = 0xFFFF6E6E.toInt()
    const val PastelPink = 0xFFF48FB1.toInt()
    const val PastelPurple = 0xFFB39DDB.toInt()
    const val PastelBlue = 0xFF0986DB.toInt()
    const val PastelTeal = 0xFF14E1BA.toInt()
    const val PastelGreen = 0xFF5CCB5F.toInt()
    const val PastelGrey = 0xFFCACACA.toInt()
    /** The alarm page's dark circle behind the lock and its chosen zone chip, fixed in every theme as on RPI. */
    const val AlarmCircle = 0xFF0A1518.toInt()
    const val AlarmChipOn = 0xFF10272A.toInt()
    const val White = 0xFFFFFFFF.toInt()
    const val Black = 0xFF000000.toInt()

    /** The lights page's slider, switch thumb and default icon tint (RPI's `colorNavHeader`), fixed in every theme. */
    const val LightsOn = 0xFF01EBC2.toInt()
    /** Material 3's dark `secondary` and `surfaceVariant`, which RPI's room spinner falls back to. */
    const val LightsSpinner = 0xFFCCC2DC.toInt()
    const val LightsSpinnerTrack = 0xFF49454F.toInt()

    /** RPI's `LightControlDetailCard` colours. */
    const val LightDetailCard = 0xFF1C1C1C.toInt()
    const val LightDetailSecondary = 0xFF9E9E9E.toInt()
    const val LightDetailModeBar = 0xFF2E2E2E.toInt()
    const val LightDetailTrack = 0xFF3D3530.toInt()
    const val LightDetailAccent = 0xFFFF9800.toInt()
    const val LightDetailEffect = 0xFF3A3A3A.toInt()
    val LightDetailTemperatureChip = intArrayOf(0xFFB3E5FC.toInt(), 0xFFFFF9C4.toInt(), 0xFFFFE0B2.toInt())
    /** The colour wheel mode chip: white, yellow, red, magenta, blue, cyan from the centre out. */
    val LightDetailWheelChip = intArrayOf(
        0xFFFFFFFF.toInt(),
        0xFFFFFF00.toInt(),
        0xFFFF0000.toInt(),
        0xFFFF00FF.toInt(),
        0xFF0000FF.toInt(),
        0xFF00FFFF.toInt(),
    )
    /** Hues clockwise from 3 o'clock, as RPI's HSV disc: red, yellow, green, cyan, blue, magenta, red. */
    val LightDetailWheelHues = intArrayOf(
        0xFFFF0000.toInt(),
        0xFFFFFF00.toInt(),
        0xFF00FF00.toInt(),
        0xFF00FFFF.toInt(),
        0xFF0000FF.toInt(),
        0xFFFF00FF.toInt(),
        0xFFFF0000.toInt(),
    )
    /** The disc's centre: white fading out, so saturation grows towards the edge. */
    val LightDetailWheelCentre = intArrayOf(0xFFFFFFFF.toInt(), 0x00FFFFFF)
}

/** Warm light greys and white cards with dark ink. */
object Light {
    const val Page = 0xFFEDEBE7.toInt()
    const val Card = 0xFFFFFFFF.toInt()
    const val CardHeader = 0xFFF2F1EE.toInt()
    const val CardEdge = 0xFFD6D4CF.toInt()
    const val Header = 0xFFFFFFFF.toInt()
    const val HeaderDark = 0xFFE3E1DC.toInt()
    const val Nav = 0xFFFFFFFF.toInt()
    const val NavOn = 0xFF0F9E84.toInt()
    const val NavLine = 0xFF0F9E84.toInt()
    const val Ink = 0xFF1D1D1F.toInt()
    const val InkSoft = 0xFF4A4A50.toInt()
    const val InkDim = 0xFF75757A.toInt()
    const val InkFaint = 0xFFB5B5B8.toInt()
    const val InkDark = 0xFFFFFFFF.toInt()
    const val Divider = 0xFFDDDBD6.toInt()
    const val Track = 0xFFE4E2DD.toInt()
    const val Accent = 0xFF0F9E84.toInt()
    const val AccentDark = 0xFF0B7F6A.toInt()
    const val AccentSoft = 0xFF12A891.toInt()
    const val Blue = 0xFF0A6FC2.toInt()
    const val Home = 0xFF0F9E84.toInt()
    const val HomeStrip = 0xFF1D1D1F.toInt()
    const val WeatherTitle = 0xFFC77700.toInt()
    const val Strip = 0xFFE9E7E2.toInt()
    const val Ok = 0xFF2E8B0F.toInt()
    const val Warn = 0xFFD96A00.toInt()
    const val Danger = 0xFFB3261E.toInt()
    const val Scrim = 0x99000000.toInt()
    const val Key = 0xFFE6E4DF.toInt()
    const val KeyOn = 0xFF0F9E84.toInt()
    const val KeyOnInk = 0xFF1D1D1F.toInt()
    const val PastelYellow = 0xFFE0A800.toInt()
    const val PastelOrange = 0xFFF08000.toInt()
    const val PastelRed = 0xFFE5484D.toInt()
    const val PastelPink = 0xFFD9578A.toInt()
    const val PastelPurple = 0xFF8E6CC9.toInt()
    const val PastelBlue = 0xFF0A6FC2.toInt()
    const val PastelTeal = 0xFF0F9E84.toInt()
    const val PastelGreen = 0xFF3BA33F.toInt()
    const val PastelGrey = 0xFF8A8A8F.toInt()
}

/** True black surfaces so an OLED panel lights only what is drawn. */
object Oled {
    const val Page = 0xFF000000.toInt()
    const val Card = 0xFF0E0E0E.toInt()
    const val CardHeader = 0xFF1A1A1A.toInt()
    const val CardEdge = 0xFF000000.toInt()
    const val Header = 0xFF000000.toInt()
    const val HeaderDark = 0xFF000000.toInt()
    const val Nav = 0xFF000000.toInt()
    const val Divider = 0xFF262626.toInt()
    const val Track = 0xFF141414.toInt()
    const val Strip = 0xFF121212.toInt()
    const val Key = 0xFF262626.toInt()
    const val InkFaint = 0xFF4A4A4A.toInt()
}

/** Black and white with saturated accents, for reading across a room. */
object Contrast {
    const val Page = 0xFF000000.toInt()
    const val Card = 0xFF000000.toInt()
    const val CardHeader = 0xFF1F1F1F.toInt()
    const val CardEdge = 0xFFFFFFFF.toInt()
    const val Header = 0xFF000000.toInt()
    const val HeaderDark = 0xFF000000.toInt()
    const val Nav = 0xFF000000.toInt()
    const val NavOn = 0xFF005FCC.toInt()
    const val NavLine = 0xFFFFFFFF.toInt()
    const val Ink = 0xFFFFFFFF.toInt()
    const val InkSoft = 0xFFFFFFFF.toInt()
    const val InkDim = 0xFFE0E0E0.toInt()
    const val InkFaint = 0xFF9E9E9E.toInt()
    const val Divider = 0xFFFFFFFF.toInt()
    const val Track = 0xFF333333.toInt()
    const val Accent = 0xFF00FFD0.toInt()
    const val AccentDark = 0xFF00C8A4.toInt()
    const val AccentSoft = 0xFF00FFD0.toInt()
    const val Blue = 0xFF4DB2FF.toInt()
    const val Home = 0xFF00FFD0.toInt()
    const val Ok = 0xFF4CFF4C.toInt()
    const val Warn = 0xFFFF9F1A.toInt()
    const val Danger = 0xFFFF4D4D.toInt()
    const val Key = 0xFF3A3A3A.toInt()
    const val KeyOn = 0xFFFFE600.toInt()
    const val KeyOnInk = 0xFF000000.toInt()
    const val PastelYellow = 0xFFFFE600.toInt()
    const val PastelOrange = 0xFFFF9F1A.toInt()
    const val PastelRed = 0xFFFF4D4D.toInt()
    const val PastelPink = 0xFFFF66B3.toInt()
    const val PastelPurple = 0xFFC599FF.toInt()
    const val PastelBlue = 0xFF4DB2FF.toInt()
    const val PastelTeal = 0xFF00FFD0.toInt()
    const val PastelGreen = 0xFF4CFF4C.toInt()
    const val PastelGrey = 0xFFFFFFFF.toInt()
}

/** Near-black page, dark rounded panels with a thin edge, and teal; the first theme with a [PanelStyle]. */
object Slate {
    const val Page = 0xFF0F1316.toInt()
    const val Card = 0xFF181C1F.toInt()
    const val CardHeader = 0xFF252B30.toInt()
    const val CardEdge = 0xFF2C3338.toInt()
    const val Header = 0xFF0F1316.toInt()
    const val HeaderDark = 0xFF181C1F.toInt()
    const val Nav = 0xFF0F1316.toInt()
    const val NavOn = 0xFF077C6A.toInt()
    const val NavLine = 0xFF2C3338.toInt()
    const val Ink = 0xFFF1F4F5.toInt()
    const val InkSoft = 0xFFA4ADB3.toInt()
    const val InkDim = 0xFF818B92.toInt()
    const val InkFaint = 0xFF545E65.toInt()
    const val InkDark = 0xFF0F1316.toInt()
    const val Divider = 0xFF2C3338.toInt()
    const val Track = 0xFF0B0E10.toInt()
    const val Accent = 0xFF14C4A8.toInt()
    const val AccentDark = 0xFF077C6A.toInt()
    const val AccentSoft = 0xFF5AD8C3.toInt()
    const val Blue = 0xFF3D8FE0.toInt()
    const val Home = 0xFF12211F.toInt()
    const val HomeStrip = 0xFFF1F4F5.toInt()
    const val WeatherTitle = 0xFFFFC46B.toInt()
    const val Strip = 0xFF1F2428.toInt()
    const val Ok = 0xFF2E9E4F.toInt()
    const val Warn = 0xFFF59E42.toInt()
    const val Danger = 0xFFD04545.toInt()
    const val Scrim = 0xCC05080A.toInt()
    const val Key = 0xFF252B30.toInt()
    const val KeyOn = 0xFF14C4A8.toInt()
    const val KeyOnInk = 0xFF06201B.toInt()
    const val PastelYellow = 0xFFFFCB5C.toInt()
    const val PastelOrange = 0xFFFFA24C.toInt()
    const val PastelRed = 0xFFFF7B7B.toInt()
    const val PastelPink = 0xFFF493B8.toInt()
    const val PastelPurple = 0xFFB6A4F0.toInt()
    const val PastelBlue = 0xFF5AA9F2.toInt()
    const val PastelTeal = 0xFF14C4A8.toInt()
    const val PastelGreen = 0xFF62CF7A.toInt()
    const val PastelGrey = 0xFFA4ADB3.toInt()
}

/** [Slate] in warm browns with amber, whose fills take dark ink. */
object SlateAmber {
    const val Page = 0xFF14110D.toInt()
    const val Card = 0xFF1E1A15.toInt()
    const val CardHeader = 0xFF2F2820.toInt()
    const val CardEdge = 0xFF3A3228.toInt()
    const val Header = 0xFF14110D.toInt()
    const val HeaderDark = 0xFF1E1A15.toInt()
    const val Nav = 0xFF14110D.toInt()
    const val NavOn = 0xFF8F5D14.toInt()
    const val NavLine = 0xFF3A3228.toInt()
    const val Ink = 0xFFF8F3EA.toInt()
    const val InkSoft = 0xFFB8AB98.toInt()
    const val InkDim = 0xFF958975.toInt()
    const val InkFaint = 0xFF665C4E.toInt()
    const val InkDark = 0xFF14110D.toInt()
    const val Divider = 0xFF3A3228.toInt()
    const val Track = 0xFF0D0B08.toInt()
    const val Accent = 0xFFFFB547.toInt()
    const val AccentDark = 0xFF8F5D14.toInt()
    const val AccentSoft = 0xFFFFD08A.toInt()
    const val Blue = 0xFF4C9BE6.toInt()
    const val Home = 0xFF1F1911.toInt()
    const val HomeStrip = 0xFFF8F3EA.toInt()
    const val WeatherTitle = 0xFFFFC46B.toInt()
    const val Strip = 0xFF262019.toInt()
    const val Ok = 0xFF3FA35A.toInt()
    const val Warn = 0xFFF58A42.toInt()
    const val Danger = 0xFFD9534A.toInt()
    const val Scrim = 0xCC080603.toInt()
    const val Key = 0xFF2F2820.toInt()
    const val KeyOn = 0xFFFFB547.toInt()
    const val KeyOnInk = 0xFF231703.toInt()
    const val PastelYellow = 0xFFFFCB5C.toInt()
    const val PastelOrange = 0xFFFFA24C.toInt()
    const val PastelRed = 0xFFFF7F73.toInt()
    const val PastelPink = 0xFFF299B0.toInt()
    const val PastelPurple = 0xFFC3A8EE.toInt()
    const val PastelBlue = 0xFF6FB0EE.toInt()
    const val PastelTeal = 0xFF4CCDB4.toInt()
    const val PastelGreen = 0xFF86CC72.toInt()
    const val PastelGrey = 0xFFB8AB98.toInt()
}

/** [Slate] in deep blues with indigo. */
object SlateIndigo {
    const val Page = 0xFF0E101A.toInt()
    const val Card = 0xFF171A28.toInt()
    const val CardHeader = 0xFF24293D.toInt()
    const val CardEdge = 0xFF2D334A.toInt()
    const val Header = 0xFF0E101A.toInt()
    const val HeaderDark = 0xFF171A28.toInt()
    const val Nav = 0xFF0E101A.toInt()
    const val NavOn = 0xFF4A5FE0.toInt()
    const val NavLine = 0xFF2D334A.toInt()
    const val Ink = 0xFFF1F3FC.toInt()
    const val InkSoft = 0xFFA3AAC6.toInt()
    const val InkDim = 0xFF828AA8.toInt()
    const val InkFaint = 0xFF555C79.toInt()
    const val InkDark = 0xFF0E101A.toInt()
    const val Divider = 0xFF2D334A.toInt()
    const val Track = 0xFF0A0C14.toInt()
    const val Accent = 0xFF8FA2FF.toInt()
    const val AccentDark = 0xFF4A5FE0.toInt()
    const val AccentSoft = 0xFFB9C5FF.toInt()
    const val Blue = 0xFF4F97F0.toInt()
    const val Home = 0xFF131831.toInt()
    const val HomeStrip = 0xFFF1F3FC.toInt()
    const val WeatherTitle = 0xFFFFC46B.toInt()
    const val Strip = 0xFF1D2133.toInt()
    const val Ok = 0xFF35A05C.toInt()
    const val Warn = 0xFFF59E42.toInt()
    const val Danger = 0xFFD9505F.toInt()
    const val Scrim = 0xCC05060C.toInt()
    const val Key = 0xFF24293D.toInt()
    const val KeyOn = 0xFF8FA2FF.toInt()
    const val KeyOnInk = 0xFF0B1033.toInt()
    const val PastelYellow = 0xFFFFCB5C.toInt()
    const val PastelOrange = 0xFFFFA562.toInt()
    const val PastelRed = 0xFFFF7F8A.toInt()
    const val PastelPink = 0xFFF496C4.toInt()
    const val PastelPurple = 0xFFBBA2FF.toInt()
    const val PastelBlue = 0xFF6AAEFF.toInt()
    const val PastelTeal = 0xFF45CFC4.toInt()
    const val PastelGreen = 0xFF6ED08A.toInt()
    const val PastelGrey = 0xFFA3AAC6.toInt()
}

/** [Slate] by day: white panels on a cool grey, with fills deep enough for white ink. */
object SlateLight {
    const val Page = 0xFFE6EBEC.toInt()
    const val Card = 0xFFFFFFFF.toInt()
    const val CardHeader = 0xFFEAEFF0.toInt()
    const val CardEdge = 0xFFD3DBDD.toInt()
    const val Header = 0xFFE6EBEC.toInt()
    const val HeaderDark = 0xFFFFFFFF.toInt()
    const val Nav = 0xFFE6EBEC.toInt()
    const val NavOn = 0xFFBFE5DD.toInt()
    const val NavLine = 0xFFD3DBDD.toInt()
    const val Ink = 0xFF14201F.toInt()
    const val InkSoft = 0xFF526163.toInt()
    const val InkDim = 0xFF6B797B.toInt()
    const val InkFaint = 0xFFA3AFB1.toInt()
    const val InkDark = 0xFFFFFFFF.toInt()
    const val Divider = 0xFFD3DBDD.toInt()
    const val Track = 0xFFD9E1E2.toInt()
    const val Accent = 0xFF04705F.toInt()
    const val AccentDark = 0xFF2F9583.toInt()
    const val AccentSoft = 0xFF3FA592.toInt()
    const val Blue = 0xFF0A67B5.toInt()
    const val Home = 0xFFFFFFFF.toInt()
    const val HomeStrip = 0xFF14201F.toInt()
    const val WeatherTitle = 0xFF9A5B00.toInt()
    const val Strip = 0xFFDCE4E5.toInt()
    const val Ok = 0xFF2B7F3F.toInt()
    const val Warn = 0xFFB45309.toInt()
    const val Danger = 0xFFB3261E.toInt()
    const val Scrim = 0x990A1211.toInt()
    const val Key = 0xFFEAEFF0.toInt()
    const val KeyOn = 0xFF07826F.toInt()
    const val KeyOnInk = 0xFFFFFFFF.toInt()
    const val PastelYellow = 0xFF9A6B00.toInt()
    const val PastelOrange = 0xFFB85A00.toInt()
    const val PastelRed = 0xFFC93A3F.toInt()
    const val PastelPink = 0xFFBC3F72.toInt()
    const val PastelPurple = 0xFF7450B8.toInt()
    const val PastelBlue = 0xFF0A67B5.toInt()
    const val PastelTeal = 0xFF07826F.toInt()
    const val PastelGreen = 0xFF2B7F3F.toInt()
    const val PastelGrey = 0xFF667276.toInt()
}

private const val ACCENT_DARK_KEEP = 0.72f
private const val ACCENT_SOFT_WHITE = 0.35f
private const val COLOR_CHANNEL_MAX = 255
private const val COLOR_CHANNEL_MASK = 0xFF
private const val COLOR_ALPHA_SHIFT = 24
private const val COLOR_RED_SHIFT = 16
private const val COLOR_GREEN_SHIFT = 8

/** The same hue 28% of the way to black: [Role.STRIP] and [Role.ACCENT_DARK] under a tile's own colour. */
internal fun darkenAccent(argb: Int): Int = mixChannel(argb = argb, toward = 0, amount = 1f - ACCENT_DARK_KEEP)

/** The same hue 35% of the way to white: [Role.ACCENT_SOFT] and an off tile's header line under its own colour. */
internal fun softenAccent(argb: Int): Int = mixChannel(
    argb = argb,
    toward = COLOR_CHANNEL_MAX,
    amount = ACCENT_SOFT_WHITE,
)

private fun mixChannel(argb: Int, toward: Int, amount: Float): Int {
    fun mix(channel: Int): Int = (channel + (toward - channel) * amount).toInt().coerceIn(0, COLOR_CHANNEL_MAX)

    val alpha = argb ushr COLOR_ALPHA_SHIFT
    val red = mix((argb shr COLOR_RED_SHIFT) and COLOR_CHANNEL_MASK)
    val green = mix((argb shr COLOR_GREEN_SHIFT) and COLOR_CHANNEL_MASK)
    val blue = mix(argb and COLOR_CHANNEL_MASK)

    return (alpha shl COLOR_ALPHA_SHIFT) or (red shl COLOR_RED_SHIFT) or (green shl COLOR_GREEN_SHIFT) or blue
}
