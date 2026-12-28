package io.github.surechigai.ui.format

import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.os.ConfigurationCompat
import io.github.surechigai.R
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Absolute date-time formatting (spec 9). Times are stored in UTC epoch seconds and converted to
 * the device time zone only here. Patterns come from the platform's locale data, e.g.
 * `10月7日(水) 14:32` in Japanese or `Wed, Oct 7, 2:32 PM` in English. Relative expressions
 * such as "3 hours ago" are deliberately not used.
 */
class DateTimeFormats(private val locale: Locale, private val is24Hour: Boolean) {

    private val timeSkeleton = if (is24Hour) "Hm" else "hm"
    private val sameYearPattern = DateFormat.getBestDateTimePattern(locale, "MMMdEEE$timeSkeleton")
    private val otherYearPattern = DateFormat.getBestDateTimePattern(locale, "yMMMdEEE$timeSkeleton")

    fun dateTime(epochSeconds: Long): String {
        val millis = epochSeconds * 1000
        val zone = TimeZone.getDefault()
        val now = Calendar.getInstance(zone)
        val then = Calendar.getInstance(zone).apply { timeInMillis = millis }
        val pattern = if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR)) sameYearPattern else otherYearPattern
        return format(pattern, millis, zone)
    }

    private fun format(pattern: String, millis: Long, zone: TimeZone): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            android.icu.text.SimpleDateFormat(pattern, locale).apply {
                timeZone = android.icu.util.TimeZone.getTimeZone(zone.id)
            }.format(Date(millis))
        } else {
            try {
                java.text.SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(Date(millis))
            } catch (_: IllegalArgumentException) {
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, locale)
                    .apply { timeZone = zone }.format(Date(millis))
            }
        }

    companion object {
        fun from(context: Context): DateTimeFormats {
            val locale = ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault()
            return DateTimeFormats(locale, DateFormat.is24HourFormat(context))
        }
    }
}

@Composable
fun rememberDateTimeFormats(): DateTimeFormats {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(configuration) { DateTimeFormats.from(context) }
}

/** "N minutes/hours/days after posting" for the spread section. */
fun Resources.elapsedAfterPosting(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return when {
        s < 60 -> getString(R.string.duration_under_minute)
        s < 3600 -> (s / 60).toInt().let { getQuantityString(R.plurals.duration_minutes, it, it) }
        s < 48 * 3600 -> (s / 3600).toInt().let { getQuantityString(R.plurals.duration_hours, it, it) }
        else -> (s / 86400).toInt().let { getQuantityString(R.plurals.duration_days, it, it) }
    }
}
