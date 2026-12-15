package ru.echo.radio

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ChannelStoreTest {
    @Test fun readsPreviouslySavedChannelsAndDropsRetiredFieldOnNextSave() = withStore { store, preferences, context ->
        preferences.edit().putString(ChannelStore.DATA_KEY,
            """{"channels":[{"id":"saved","name":"Канал","frequency":"145.500","url":"https://radio.example/live"}],"selectedId":"saved"}""").commit()
        val channel = store.snapshot.selected!!
        assertEquals("saved", channel.id)
        assertEquals("https://radio.example/live", channel.url)
        store.save(channel.copy(name = "Новое имя"))
        val restored = ChannelStore(context, preferences).snapshot
        assertEquals("saved", restored.selectedId)
        assertEquals("Новое имя", restored.selected?.name)
        assertFalse(preferences.getString(ChannelStore.DATA_KEY, "")!!.contains("frequency"))
    }
    private fun withStore(test: (ChannelStore, android.content.SharedPreferences, Context) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "channels-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try { test(ChannelStore(context, preferences), preferences, context) }
        finally { context.deleteSharedPreferences(name) }
    }

    @Test fun freshInstallHasNoChannelsAndStaysEmptyAfterRestart() = withStore { store, preferences, context ->
        assertTrue(store.snapshot.channels.isEmpty())
        assertNull(store.snapshot.selected)
        assertNull(store.snapshot.selectedId)
        assertTrue(ChannelStore(context, preferences).snapshot.channels.isEmpty())
    }

    @Test fun migratesExistingUrlOnceWithoutOverwritingNewChannelData() = withStore { store, preferences, context ->
        preferences.edit().putString("stream_url", "https://old.example/live").commit()
        val migrated = store.snapshot.selected!!
        assertEquals("https://old.example/live", migrated.url)
        assertEquals(context.getString(R.string.channel_placeholder), migrated.name)
        preferences.edit().putString("stream_url", "https://ignored.example/live").commit()
        assertEquals(migrated, ChannelStore(context, preferences).snapshot.selected)
    }

    @Test fun persistsSelectionEditingAndDeletionIncludingLastChannel() = withStore { store, preferences, context ->
        preferences.edit().putString("stream_url", "").commit()
        assertNull(store.snapshot.selected)
        val first = RadioChannel("first", " Первый ", "https://one.example/live")
        val second = RadioChannel("second", "Второй", "https://two.example/live")
        store.save(first); store.save(second)
        assertEquals("second", store.snapshot.selected?.id)
        store.select("first")
        store.save(first.copy(name = "Север"))
        assertEquals("Север", ChannelStore(context, preferences).snapshot.selected?.name)
        assertEquals(2, store.snapshot.channels.size)
        store.delete("first")
        assertEquals(second, store.snapshot.selected)
        store.delete("second")
        assertTrue(store.snapshot.channels.isEmpty())
        assertNull(ChannelStore(context, preferences).snapshot.selected)
    }

    @Test fun invalidChannelCannotReplaceSavedConfiguration() = withStore { store, preferences, _ ->
        store.save(RadioChannel("custom", "Канал", "https://custom.example/live"))
        val channel = store.snapshot.selected!!
        val saved = preferences.getString(ChannelStore.DATA_KEY, null)
        for (invalid in listOf(channel.copy(name = " "), channel.copy(url = "ftp://invalid.example"))) {
            try { store.save(invalid); fail("Invalid channel was accepted") } catch (_: IllegalArgumentException) { }
            assertEquals(saved, preferences.getString(ChannelStore.DATA_KEY, null))
        }
    }

    @Test fun observersSeeAtomicListAndSelectionAndCanUnsubscribe() = withStore { store, preferences, _ ->
        preferences.edit().putString("stream_url", "").commit()
        val states = mutableListOf<ChannelSnapshot>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val stop = store.observe { states.add(it) }
            store.save(RadioChannel("one", "Один", "https://one.example/live"))
            store.save(RadioChannel("two", "Два", "https://two.example/live"))
            store.select("one"); store.delete("one")
            assertTrue(states.all { state -> state.selectedId == null || state.channels.any { it.id == state.selectedId } })
            assertEquals("two", states.last().selected?.id)
            stop()
            val count = states.size
            store.delete("two")
            assertEquals(count, states.size)
        }
    }
}
