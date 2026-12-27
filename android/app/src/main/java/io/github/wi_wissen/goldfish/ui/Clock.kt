package io.github.wi_wissen.goldfish.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** The time as the tablet shows it, now or [inMs] from now. */
fun clockTime(context: Context, inMs: Long = 0): String =
    DateFormat.getTimeFormat(context).format(Date(System.currentTimeMillis() + inMs))

/** "Montag, 28. Dezember" */
fun longDate(time: Long = System.currentTimeMillis()): String {
    val locale = Locale.getDefault()
    return DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), time).toString()
}

fun dateAndTime(context: Context, time: Long): String =
    DateFormat.getMediumDateFormat(context).format(Date(time)) + ", " + DateFormat.getTimeFormat(context).format(Date(time))

/** Time and date, for as long as somebody looks. */
@Composable
fun rememberNow(): Pair<String, String> {
    val context = LocalContext.current
    fun now() = clockTime(context) to longDate()
    val shown by produceState(now()) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
            value = now()
        }
    }
    return shown
}
