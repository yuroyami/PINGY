package com.yuroyami.pingy.ui.cockpit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.ui.theme.PingyTheme

/**
 * The states the cockpit can be in when it is not showing panels.
 *
 * Four situations look identical if you only draw an empty screen: a first
 * run, a cockpit the user emptied on purpose, a store that could not be read,
 * and the moment before the store has been read at all. Each gets its own
 * screen here, so a problem never passes for an empty list.
 */

@Composable
internal fun CockpitLoading() {
    CenteredState(
        title = strings.loading,
        body = null,
        leading = { CircularProgressIndicator(color = PingyTheme.colors.brand, strokeWidth = 2.dp, modifier = Modifier.size(22.dp)) },
    )
}

@Composable
internal fun CockpitFirstRun() {
    val s = strings
    CenteredState(title = s.firstRunTitle, body = s.firstRunBody)
}

@Composable
internal fun CockpitEmpty() {
    val s = strings
    CenteredState(title = s.emptyTitle, body = s.emptyBody)
}

@Composable
internal fun CockpitLoadFailed() {
    val s = strings
    // Deliberately says nothing was changed: the store is left untouched on a
    // failed read, and a person needs to know their data is still there.
    CenteredState(title = s.storeUnreadable, body = null, danger = true)
}

@Composable
private fun CenteredState(
    title: String,
    body: String?,
    danger: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
) {
    val colors = PingyTheme.colors
    val spoken = if (body != null) "$title. $body" else title
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Polite
            },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        leading?.let {
            it()
            androidx.compose.foundation.layout.Spacer(Modifier.size(16.dp))
        }
        Text(
            text = title,
            color = if (danger) colors.faultText else colors.text,
            style = PingyTheme.type.heading,
            textAlign = TextAlign.Center,
        )
        if (body != null) {
            Text(
                text = body,
                color = colors.label,
                style = PingyTheme.type.body,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}
