package com.yuroyami.pingy.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.ui.Screen
import com.yuroyami.pingy.ui.adam.LocalViewmodel
import com.yuroyami.pingy.ui.theme.PingyTheme
import pingy.shared.generated.resources.Res

/**
 * A legal document, read out of the app's own resources.
 *
 * Every one of these used to open a browser at the project's default branch,
 * which fails exactly when this app is most likely to be open: on a captive
 * portal or a connection that is not working. It also showed the policy for
 * code newer than the installed build.
 */
@Composable
fun DocumentScreenUI(doc: Screen.Document) {
    val viewmodel = LocalViewmodel.current
    val s = strings
    val colors = PingyTheme.colors
    val type = PingyTheme.type

    val body by produceState(initialValue = null as String?, doc.path) {
        value = runCatching { Res.readBytes(doc.path).decodeToString() }
            .getOrElse { "" }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.cockpit)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        IconButton(
            onClick = {
                if (viewmodel.backstack.size > 1) {
                    viewmodel.backstack.removeAt(viewmodel.backstack.lastIndex)
                }
            },
            modifier = Modifier.padding(bottom = 4.dp),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.back, tint = colors.label)
        }

        Text(
            text = doc.title,
            color = colors.title,
            style = type.title,
            modifier = Modifier.padding(bottom = 14.dp),
        )

        val text = body
        if (text == null) {
            Text(s.loading, color = colors.label, style = type.body)
            return@Column
        }
        if (text.isEmpty()) {
            Text(s.storeUnreadable, color = colors.faultText, style = type.body)
            return@Column
        }

        // Wrapped rather than scrolled sideways. These documents mix
        // hard-wrapped licence text with long markdown lines, and reading a
        // policy by dragging it left and right is worse than a ragged margin.
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            SelectionContainer {
                Text(
                    text = text,
                    color = colors.text,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}
