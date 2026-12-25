package io.github.mbaliga.fylz.ui.theme

import org.json.JSONException
import org.json.JSONObject

/**
 * A theme made outside the app: the colour file that Fotoz and Runout read too, so one file works
 * in all of them. The format is documented at https://asystemofcells.dev/themes/.
 *
 * ```
 * { "version": 1, "name": "Pond", "colors": {
 *     "light": { "primary": "#2F6B4F", "secondary": …, "tertiary": …, "background": …, "surface": …,
 *                "surfaceVariant": …, "onBackground": …, "onSurface": … },
 *     "dark":  { the same eight } } }
 * ```
 *
 * No Android or Compose types here, so all of it is tested on a plain JVM.
 */
data class ThemeFile(val name: String, val light: ThemeColors, val dark: ThemeColors) {

    /** True when the file's own text is hard to read on its own grounds, in either half. */
    val hardToRead: Boolean
        get() = listOf(light, dark).any {
            contrast(it.onBackground, it.background) < READABLE || contrast(it.onSurface, it.surface) < READABLE
        }

    sealed interface Result {
        data class Valid(val theme: ThemeFile) : Result
        /** [reason] names the field that is wrong, so the person can fix that one. */
        data class Invalid(val reason: String) : Result
    }

    companion object {
        const val VERSION = 1

        /** Far more than eight colours twice need; anything larger is not a theme. */
        const val MAX_BYTES = 64 * 1024

        /** WCAG AA for body text. */
        const val READABLE = 4.5

        fun parse(raw: String): Result = try {
            Result.Valid(read(raw))
        } catch (e: Refused) {
            Result.Invalid(e.message.orEmpty())
        } catch (_: JSONException) {
            Result.Invalid("This isn't a theme file. It should be JSON.")
        }

        /** The theme in [raw], or null: for a stored value, where there is nobody to tell why. */
        fun parseOrNull(raw: String?): ThemeFile? = raw?.takeIf { it.isNotBlank() }?.let { (parse(it) as? Result.Valid)?.theme }

        private class Refused(message: String) : Exception(message)

        private val HEX = Regex("#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})")

        private fun read(raw: String): ThemeFile {
            val root = JSONObject(raw)
            if (!root.has("version")) throw Refused("\"version\" is missing.")
            val version = root.optInt("version", -1)
            if (version != VERSION) throw Refused("This file is version ${root.opt("version")}. This app reads version $VERSION.")
            val name = (root.opt("name") as? String)?.trim().orEmpty()
            if (name.isEmpty()) throw Refused("\"name\" is missing.")
            val colors = root.optJSONObject("colors") ?: throw Refused("\"colors\" is missing.")
            return ThemeFile(name.take(80), half(colors, "light"), half(colors, "dark"))
        }

        private fun half(colors: JSONObject, half: String): ThemeColors {
            val o = colors.optJSONObject(half) ?: throw Refused("\"colors.$half\" is missing.")
            fun color(key: String): Int {
                val value = o.opt(key) ?: throw Refused("\"colors.$half.$key\" is missing.")
                if (value !is String || !HEX.matches(value)) throw Refused("\"colors.$half.$key\" is \"$value\". Write it as #RRGGBB.")
                val digits = value.drop(1)
                return if (digits.length == 6) digits.toInt(16) or OPAQUE else digits.toLong(16).toInt()
            }
            return ThemeColors(
                primary = color("primary"),
                secondary = color("secondary"),
                tertiary = color("tertiary"),
                // What everything else is drawn on can't be see-through.
                background = color("background") or OPAQUE,
                surface = color("surface") or OPAQUE,
                surfaceVariant = color("surfaceVariant") or OPAQUE,
                onBackground = color("onBackground"),
                onSurface = color("onSurface"),
            )
        }
    }
}

/** One half of a [ThemeFile]: its eight colours, as ARGB. */
data class ThemeColors(
    val primary: Int,
    val secondary: Int,
    val tertiary: Int,
    val background: Int,
    val surface: Int,
    val surfaceVariant: Int,
    val onBackground: Int,
    val onSurface: Int,
)

private const val OPAQUE = 0xFF shl 24

/** [amount] of [top] over [bottom], both taken as opaque. */
fun mix(bottom: Int, top: Int, amount: Float): Int {
    fun channel(shift: Int): Int {
        val b = bottom ushr shift and 0xFF
        val t = top ushr shift and 0xFF
        return (b + (t - b) * amount + 0.5f).toInt().coerceIn(0, 255)
    }
    return OPAQUE or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/** Relative luminance as WCAG defines it, 0 for black to 1 for white. */
fun luminance(color: Int): Double {
    fun linear(shift: Int): Double {
        val c = (color ushr shift and 0xFF) / 255.0
        return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
}

fun contrast(a: Int, b: Int): Double {
    val la = luminance(a)
    val lb = luminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

/** Near-black or white, whichever reads better on [fill]. */
fun inkOn(fill: Int): Int {
    val dark = 0xFF111114.toInt()
    val white = 0xFFFFFFFF.toInt()
    return if (contrast(dark, fill) >= contrast(white, fill)) dark else white
}
