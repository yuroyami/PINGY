package com.yuroyami.pingy.state

import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.PanelLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** The real file, in a folder of its own. */
class DataStoreSettingsTest {

    private fun storeTest(body: suspend CockpitScope.(StoreFolder, DataStoreSettings) -> Unit) = cockpitTest {
        withStoreFolder { folder -> body(folder, DataStoreSettings(dispatcher) { folder.path }) }
    }

    @Test
    fun what_is_written_is_read_back_by_the_next_launch() = storeTest { folder, store ->
        val settings = CockpitSettings(
            panels = listOf(
                PanelSettings("example.com", 250, 64, 300, 2.5f, 9_000, 0.3f, GraphStyle.PINGLETTES, paused = true),
                PanelSettings("1.1.1.1"),
            ),
            graphStyle = GraphStyle.PINGLETTES,
            layout = PanelLayout.PAGER,
            reduceMotion = true,
        )
        assertEquals(ReadResult.Empty, store.read())
        assertTrue(store.write(settings))
        // Moving the file closes it, and a copy under the old name is a new launch.
        val kept = assertIs<SetAsideResult.Kept>(store.setAside())
        StoreFolder.files.copy(folder.path / kept.fileName, folder.file)
        assertEquals(ReadResult.Loaded(settings, skipped = 0), DataStoreSettings(dispatcher) { folder.path }.read())
    }

    @Test
    fun an_unreadable_file_stays_as_it_is_and_reads_again_once_it_is_repaired() = storeTest { folder, store ->
        folder.writeText("this is not a preferences file")
        val before = folder.bytes()
        assertIs<ReadResult.Failed>(store.read())
        assertIs<ReadResult.Failed>(store.read())
        assertEquals(before, folder.bytes())

        StoreFolder.files.delete(folder.file)
        folder.writePreferences(dispatcher, KEY_PANELS to """[{"ip":"1.1.1.1"}]""")
        assertEquals(saved("1.1.1.1"), store.read())
    }

    @Test
    fun damaged_bytes_that_pass_as_an_empty_file_are_not_a_first_run() = storeTest { folder, store ->
        // A valid message with one unknown field. DataStore reads it without an error.
        val damaged = "\u0010\u0001"
        folder.writeText(damaged)
        assertIs<ReadResult.Failed>(store.read())
        assertEquals(damaged, folder.bytes().utf8())
    }

    @Test
    fun a_file_set_aside_keeps_every_byte_and_never_replaces_an_older_one() = storeTest { folder, store ->
        assertEquals(SetAsideResult.NoFile, store.setAside())
        for ((text, name) in listOf("first" to "$STORE_FILE_NAME.bak", "second" to "$STORE_FILE_NAME.bak1")) {
            folder.writeText(text)
            assertIs<ReadResult.Failed>(store.read())
            assertEquals(SetAsideResult.Kept(name), store.setAside())
            assertEquals(text, folder.bytes(name).utf8())
            assertEquals(ReadResult.Empty, store.read(), "the app should start over")
        }
        assertEquals("first", folder.bytes("$STORE_FILE_NAME.bak").utf8())
        assertTrue(store.write(CockpitSettings()))
    }

    @Test
    fun a_copy_leaves_the_file_in_place() = storeTest { folder, store ->
        assertTrue(store.keepCopy(), "with no file there is nothing to lose")
        assertTrue(store.write(CockpitSettings(listOf(PanelSettings("1.1.1.1")))))
        val before = folder.bytes()
        assertTrue(store.keepCopy())
        assertEquals(before, folder.bytes())
        assertEquals(before, folder.bytes("$STORE_FILE_NAME.bak"))
    }

    @Test
    fun a_write_that_cannot_reach_the_folder_reports_it() = cockpitTest {
        withStoreFolder { folder ->
            // A file where the folder should be.
            val store = DataStoreSettings(dispatcher) { folder.file }
            folder.writeText("in the way")
            assertEquals(false, store.write(CockpitSettings()))
        }
    }

    @Test
    fun a_write_that_began_on_a_blocked_main_thread_does_not_hold_up_the_next_one() = storeTest { _, store ->
        val main = BlockableMain()
        val first = CoroutineScope(main).launch { store.write(CockpitSettings()) }
        main.block()
        val second = process.async { store.write(CockpitSettings(layout = PanelLayout.GRID)) }
        settle()
        val landed = second.isCompleted
        main.unblock()
        settle()
        first.cancel()
        assertTrue(landed, "the second write waits for the main thread")
    }
}
