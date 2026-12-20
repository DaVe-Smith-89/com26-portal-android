package app.thedoctor.portal.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thedoctor.portal.BuildConfig
import app.thedoctor.portal.R
import app.thedoctor.portal.data.Look
import app.thedoctor.portal.data.ThemeChoice
import app.thedoctor.portal.model.Kind

/*
 * Material 3 Expressive, always in the organisation's colour (no wallpaper colours). The colour
 * roles come from Palettes.kt; type, shapes and the event inks are here.
 */

private val Geist = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold),
    Font(R.font.geist_extrabold, FontWeight.ExtraBold),
)

/**
 * The Expressive type scale in Geist: big, bold headlines over a quiet body. It grows with the
 * phone's text size, but headlines stop at 1.3 times and the rest at 1.8, so pages stay usable.
 */
@Immutable
class TypeScale(private val fontScale: Float) {
    val display = style(FontWeight.Bold, 40f, 44f, -1.2f, limit = 1.3f)
    val headlineLarge = style(FontWeight.Bold, 30f, 36f, -0.6f, limit = 1.3f)
    val headline = style(FontWeight.Bold, 26f, 32f, -0.4f, limit = 1.3f)
    val titleLarge = style(FontWeight.Normal, 22f, 28f)
    val title = style(FontWeight.SemiBold, 17f, 23f)
    val titleSmall = style(FontWeight.SemiBold, 15.5f, 21f)
    val bodyLarge = style(FontWeight.Normal, 16f, 24f)
    val body = style(FontWeight.Normal, 14f, 20f)
    val bodySmall = style(FontWeight.Normal, 13f, 18f)
    val label = style(FontWeight.SemiBold, 14f, 20f)
    val labelMedium = style(FontWeight.SemiBold, 12.5f, 16f)
    val labelSmall = style(FontWeight.SemiBold, 11.5f, 16f)

    /** Times down the left of lists. */
    val time = style(FontWeight.ExtraBold, 17f, 21f).tabular()

    /** In the navigation bar, where there's hardly any room to grow. */
    val tab = style(FontWeight.SemiBold, 14.5f, 20f, limit = 1.15f)
    val badge = style(FontWeight.SemiBold, 10.5f, 13f, limit = 1.15f)

    private fun style(weight: FontWeight, size: Float, line: Float, spacing: Float = 0f, limit: Float = 1.8f): TextStyle {
        val fit = if (fontScale > limit) limit / fontScale else 1f
        return TextStyle(
            fontFamily = Geist,
            fontWeight = weight,
            fontSize = (size * fit).sp,
            lineHeight = (line * fit).sp,
            letterSpacing = (spacing * fit).sp,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        )
    }
}

/** Figures that are all equally wide, so times and counts line up. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/** The width of a column that is `normal` wide for text in this style at the usual size, and grows with the text. */
@Composable
@ReadOnlyComposable
fun TextStyle.column(normal: Dp, usualSize: Float): Dp = normal * (with(LocalDensity.current) { fontSize.toDp() } / usualSize.dp).coerceAtLeast(1f)

/** Struck through, for what was cancelled or moved. */
fun TextStyle.struckIf(off: Boolean): TextStyle = if (off) copy(textDecoration = TextDecoration.LineThrough) else this

/** Event kinds keep the website's muted printing inks, tuned for each theme. */
@Immutable
class Inks(private val lecture: Color, private val lab: Color, private val assessment: Color) {
    fun of(kind: Kind): Color = when (kind) {
        Kind.Lecture -> lecture
        Kind.Lab -> lab
        Kind.Assessment -> assessment
    }
}

internal val LightInks = Inks(lecture = Color(0xFF2B4C7E), lab = Color(0xFF3B6B4F), assessment = Color(0xFF8A5A2B))
internal val DarkInks = Inks(lecture = Color(0xFF9DB4D6), lab = Color(0xFF9CC3A8), assessment = Color(0xFFD9A877))

object Corner {
    /** The big cards at the top of a page. */
    val hero = RoundedCornerShape(32.dp)
    val notice = RoundedCornerShape(28.dp)
    val card = RoundedCornerShape(20.dp)
    val field = RoundedCornerShape(16.dp)
    val pill = RoundedCornerShape(50)
}

private val LocalType = staticCompositionLocalOf { TypeScale(1f) }
private val LocalInks = staticCompositionLocalOf { LightInks }

val type: TypeScale
    @Composable @ReadOnlyComposable get() = LocalType.current

val colors: ColorScheme
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme

val inks: Inks
    @Composable @ReadOnlyComposable get() = LocalInks.current

@Composable
@ReadOnlyComposable
fun Look.isDark(): Boolean = when (theme) {
    ThemeChoice.Phone -> isSystemInDarkTheme()
    ThemeChoice.Light -> false
    ThemeChoice.Dark -> true
}

@Composable
fun PortalTheme(look: Look, dark: Boolean = look.isDark(), content: @Composable () -> Unit) {
    val scheme = remember(look.accent, dark) { (paletteOf(look.accent) ?: paletteOf(BuildConfig.ACCENT) ?: paletteOf("navy")!!).scheme(dark) }
    val fontScale = LocalDensity.current.fontScale
    val type = remember(fontScale) { TypeScale(fontScale) }
    MaterialExpressiveTheme(colorScheme = scheme, typography = remember(type) { type.forMaterial() }) {
        CompositionLocalProvider(LocalType provides type, LocalInks provides if (dark) DarkInks else LightInks, content = content)
    }
}

/** The same faces for Material's own parts: buttons, dialogs and text fields. */
private fun TypeScale.forMaterial() = Typography().run {
    copy(
        headlineSmall = this@forMaterial.headline,
        titleLarge = this@forMaterial.titleLarge,
        titleMedium = title,
        titleSmall = this@forMaterial.titleSmall,
        bodyLarge = this@forMaterial.bodyLarge,
        bodyMedium = body,
        bodySmall = this@forMaterial.bodySmall,
        labelLarge = label,
        labelMedium = this@forMaterial.labelMedium,
        labelSmall = this@forMaterial.labelSmall,
    )
}
