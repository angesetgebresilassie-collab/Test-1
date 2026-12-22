package com.test1.player

import android.content.Context
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches Google Sans from Google Fonts at runtime (first launch), caches the .ttf files in the
 * app's private storage, and builds a FontFamily from them. Later launches load from disk, so the
 * font works offline. If nothing can be fetched and nothing is cached, the app keeps the system font.
 */
object AppFont {
    // Tried in order. "Google Sans Flex" is the family published on Google Fonts.
    private val families = listOf("Google Sans Flex", "Google Sans")
    private val weights = listOf(400, 500, 600, 700)

    // An old Android user agent makes the Google Fonts CSS API return plain .ttf links
    // (modern agents get .woff2, which Android can't load).
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; U; Android 4.0; en-us) AppleWebKit/534.30 (KHTML, like Gecko) Version/4.0 Mobile Safari/534.30"

    suspend fun load(context: Context): FontFamily? = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "fonts").apply { mkdirs() }
        for (name in families) {
            val slug = name.replace(' ', '_')
            val fonts = weights.mapNotNull { weight ->
                val file = File(dir, "${slug}_$weight.ttf")
                if (!file.exists() || file.length() == 0L) {
                    runCatching { download(name, weight, file) }
                }
                if (file.exists() && file.length() > 0L) Font(file, FontWeight(weight)) else null
            }
            if (fonts.isNotEmpty()) return@withContext FontFamily(fonts)
        }
        null
    }

    private fun download(family: String, weight: Int, target: File) {
        val css = httpGet(
            "https://fonts.googleapis.com/css2?family=${family.replace(' ', '+')}:wght@$weight"
        ).toString(Charsets.UTF_8)
        val fontUrl = Regex("url\\((https:[^)]+)\\)").find(css)?.groupValues?.get(1)
            ?: error("No font url for $family $weight")
        val bytes = httpGet(fontUrl)
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) tmp.delete()
    }

    private fun httpGet(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Expressive Material 3 type scale: bolder display & headline hierarchy with tighter tracking,
 * cleaner mid-weights for editorial cards, and crisp uppercase-ready labels.
 */
fun expressiveTypography(family: FontFamily?): Typography {
    val base = Typography()
    val f = family ?: FontFamily.Default
    return base.copy(
        displayLarge = base.displayLarge.copy(
            fontFamily = f,
            fontSize = androidx.compose.ui.unit.TextUnit(42f, androidx.compose.ui.unit.TextUnitType.Sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(46f, androidx.compose.ui.unit.TextUnitType.Sp),
            fontWeight = FontWeight.Black,
            letterSpacing = androidx.compose.ui.unit.TextUnit(-1.4f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
        displayMedium = base.displayMedium.copy(
            fontFamily = f,
            fontSize = androidx.compose.ui.unit.TextUnit(36f, androidx.compose.ui.unit.TextUnitType.Sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(40f, androidx.compose.ui.unit.TextUnitType.Sp),
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(-1.1f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
        displaySmall = base.displaySmall.copy(
            fontFamily = f,
            fontSize = androidx.compose.ui.unit.TextUnit(30f, androidx.compose.ui.unit.TextUnitType.Sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(34f, androidx.compose.ui.unit.TextUnitType.Sp),
            fontWeight = FontWeight.Bold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(-0.8f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
        headlineLarge = base.headlineLarge.copy(
            fontFamily = f,
            fontSize = androidx.compose.ui.unit.TextUnit(32f, androidx.compose.ui.unit.TextUnitType.Sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(36f, androidx.compose.ui.unit.TextUnitType.Sp),
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(-0.9f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
        headlineMedium = base.headlineMedium.copy(
            fontFamily = f,
            fontSize = androidx.compose.ui.unit.TextUnit(26f, androidx.compose.ui.unit.TextUnitType.Sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(31f, androidx.compose.ui.unit.TextUnitType.Sp),
            fontWeight = FontWeight.Bold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(-0.6f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
        headlineSmall = base.headlineSmall.copy(
            fontFamily = f,
            fontSize = androidx.compose.ui.unit.TextUnit(23f, androidx.compose.ui.unit.TextUnitType.Sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(28f, androidx.compose.ui.unit.TextUnitType.Sp),
            fontWeight = FontWeight.Bold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(-0.4f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
        titleLarge = base.titleLarge.copy(
            fontFamily = f,
            fontSize = androidx.compose.ui.unit.TextUnit(20f, androidx.compose.ui.unit.TextUnitType.Sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(26f, androidx.compose.ui.unit.TextUnitType.Sp),
            fontWeight = FontWeight.Bold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(-0.3f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
        titleMedium = base.titleMedium.copy(
            fontFamily = f,
            fontSize = androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp),
            fontWeight = FontWeight.SemiBold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(-0.1f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
        titleSmall = base.titleSmall.copy(
            fontFamily = f,
            fontSize = androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp),
            lineHeight = androidx.compose.ui.unit.TextUnit(20f, androidx.compose.ui.unit.TextUnitType.Sp),
            fontWeight = FontWeight.SemiBold,
        ),
        bodyLarge = base.bodyLarge.copy(fontFamily = f),
        bodyMedium = base.bodyMedium.copy(fontFamily = f),
        bodySmall = base.bodySmall.copy(fontFamily = f),
        labelLarge = base.labelLarge.copy(
            fontFamily = f,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(0.1f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
        labelMedium = base.labelMedium.copy(
            fontFamily = f,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(0.35f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
        labelSmall = base.labelSmall.copy(
            fontFamily = f,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(0.6f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
    )
}

/** Same Material 3 type scale, with every style switched to [family]. */
fun Typography.withFontFamily(family: FontFamily) = copy(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)
