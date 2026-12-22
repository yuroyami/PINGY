package com.yuroyami.pingy.ui

import androidx.compose.runtime.Composable

/**
 * Whether the platform has been asked to reduce motion.
 *
 * Read live: the value used to be captured once, so turning the setting on
 * while the app was open changed nothing until it was killed and reopened.
 */
@Composable
expect fun platformReduceMotion(): Boolean
