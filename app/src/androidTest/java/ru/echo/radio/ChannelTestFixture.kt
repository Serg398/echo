package ru.echo.radio

import android.content.Context
import java.util.UUID

/** Restore the user's exact channel snapshot after a playback test. */
internal class ChannelTestFixture(context: Context) {
    private val preferences = context.getSharedPreferences("radio", Context.MODE_PRIVATE)
    private val original = preferences.getString(ChannelStore.DATA_KEY, null)
    private val id = "test-${UUID.randomUUID()}"
    private val store = ChannelStore(context)

    fun configure(url: String): RadioChannel = RadioChannel(id, "Тестовый канал", "100.000", url).also {
        store.save(it)
        store.select(it.id)
    }

    fun restore() {
        preferences.edit().apply {
            if (original == null) remove(ChannelStore.DATA_KEY) else putString(ChannelStore.DATA_KEY, original)
        }.commit()
    }
}
