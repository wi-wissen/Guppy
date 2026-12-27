package io.github.wi_wissen.goldfish.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min

/** The border of Android itself between phones and tablets. */
@Composable
fun isPhone(): Boolean = LocalWindowInfo.current.containerDpSize.let { min(it.width, it.height) < 600.dp }

/** A phone held sideways: every line counts. */
@Composable
fun isLow(): Boolean = LocalWindowInfo.current.containerDpSize.height < 480.dp
