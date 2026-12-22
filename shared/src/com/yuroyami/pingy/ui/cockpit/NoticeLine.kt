package com.yuroyami.pingy.ui.cockpit

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.state.Notice
import com.yuroyami.pingy.ui.theme.PingyDimens
import com.yuroyami.pingy.ui.theme.PingyTheme
import kotlinx.coroutines.delay

/** How long a notice stays. One with an action stays longer, because the user has to read it and reach it. */
private const val NOTICE_MS = 6_000L
private const val ACTION_NOTICE_MS = 15_000L

private val NoticeLineHeight = 16.sp

/**
 * One status line under the command strip.
 *
 * Its height is the same with no notice, with two lines of text and with a button, so the panels never move.
 */
@Composable
internal fun NoticeLine(notice: Notice?, onDismiss: (id: Long) -> Unit) {
    val s = strings
    val motion = PingyTheme.motion
    val lineSpace = with(LocalDensity.current) { (NoticeLineHeight * 2).toDp() }.coerceAtLeast(PingyDimens.touchTarget)
    LaunchedEffect(notice?.id) {
        if (notice == null) return@LaunchedEffect
        delay(if (notice.action != null) ACTION_NOTICE_MS else NOTICE_MS)
        onDismiss(notice.id)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(lineSpace)
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                if (notice != null) contentDescription = notice.text(s)
            },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = notice,
            transitionSpec = { motion.swap(fadeIn(tween(160)) togetherWith fadeOut(tween(160))) },
        ) { shown ->
            if (shown != null) NoticeContent(shown, onDismiss)
        }
    }
}

@Composable
private fun NoticeContent(notice: Notice, onDismiss: (id: Long) -> Unit) {
    val s = strings
    val colors = PingyTheme.colors
    val type = PingyTheme.type
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = notice.text(s),
            color = colors.notice,
            letterSpacing = 0.3.sp,
            style = type.small.copy(lineHeight = NoticeLineHeight),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            // A long host gives way to the action beside it.
            modifier = Modifier.weight(1f, fill = false),
        )
        notice.action?.let { action ->
            Text(
                text = action.label(s),
                color = colors.brand,
                style = type.small,
                maxLines = 1,
                modifier = Modifier
                    .padding(start = 14.dp)
                    .clickable(role = Role.Button) {
                        action.run()
                        onDismiss(notice.id)
                    }
                    .heightIn(min = PingyDimens.touchTarget)
                    .wrapContentHeight()
                    .padding(horizontal = 12.dp),
            )
        }
    }
}
