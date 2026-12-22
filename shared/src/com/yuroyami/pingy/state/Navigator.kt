package com.yuroyami.pingy.state

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.yuroyami.pingy.ui.Screen
import kotlinx.serialization.json.Json

/** The open screens, the last one on top. The first one always stays. */
class Navigator(screens: List<Screen> = listOf(Screen.Main)) {

    val stack: SnapshotStateList<Screen> = mutableStateListOf<Screen>().apply { addAll(screens) }

    /** A double tap opens the screen once. */
    fun open(screen: Screen) {
        if (stack.last() != screen) stack += screen
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    companion object {
        /** For `rememberSaveable`, so the open screen survives a new activity. */
        val Saver: Saver<Navigator, String> = Saver(
            save = { Json.encodeToString(it.stack.toList()) },
            restore = { Navigator(Json.decodeFromString<List<Screen>>(it)) },
        )
    }
}
