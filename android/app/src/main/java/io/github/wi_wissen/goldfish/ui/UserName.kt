package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

/**
 * For the name of an account. Without autocorrection alone Google's keyboard still makes "Mia" of "mia" when Enter is
 * pressed, seen on Android 16, and the sign-in fails. For the address of a mail no keyboard does that, and it has the @
 * that some names need.
 */
internal val UserName = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
