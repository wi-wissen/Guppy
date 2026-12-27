package io.github.wi_wissen.goldfish.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

/** Runs a click that takes a while, for as long as the page is shown. */
@Composable
fun rememberAction(): (suspend () -> Unit) -> Unit {
    val scope = rememberCoroutineScope()
    return remember(scope) { { action -> scope.launch { action() } } }
}
