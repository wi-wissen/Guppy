package io.github.wi_wissen.goldfish.ui

import android.content.Context
import android.text.format.DateFormat
import java.util.Date
import java.util.Locale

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
