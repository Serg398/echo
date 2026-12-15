package ru.echo.radio

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/** One atomic snapshot keeps the channel list and selection consistent across screens and service. */
class ChannelStore(context: Context,
    private val preferences: SharedPreferences = context.applicationContext.getSharedPreferences("radio", Context.MODE_PRIVATE)) {
    private val legacyChannelName = context.getString(R.string.channel_placeholder)
    private var cached: Pair<String, ChannelSnapshot>? = null

    val snapshot: ChannelSnapshot get() = synchronized(preferences) {
        val stored = preferences.getString(DATA_KEY, null)
        if (stored != null) {
            cached?.let { if (it.first == stored) return@synchronized it.second }
            try { return@synchronized decode(stored).also { cached = stored to it } }
            catch (error: Exception) {
                Log.e("EchoChannels", "Cannot read saved channels", error)
                // Retain the original payload before recovering the legacy configuration.
                preferences.edit().putString("channels_recovery", stored).apply()
            }
        }
        // Only migrate an explicitly saved legacy URL; fresh installs have no channels.
        val url = preferences.getString("stream_url", null).orEmpty().trim()
        val channel = RadioChannel("legacy-default", legacyChannelName, url)
        val migrated = if (url.isBlank()) ChannelSnapshot(emptyList(), null)
            else ChannelSnapshot(listOf(channel), channel.id)
        write(migrated)
        migrated
    }

    fun save(channel: RadioChannel) = synchronized(preferences) {
        val value = channel.normalized()
        require(value.id.isNotBlank() && value.name.isNotBlank())
        require(StreamPlayback.validUrl(value.url))
        val current = snapshot
        val existing = current.channels.any { it.id == value.id }
        val updated = if (existing) current.channels.map { if (it.id == value.id) value else it }
            else current.channels + value
        write(ChannelSnapshot(updated, if (existing) current.selectedId else value.id))
    }

    fun select(id: String) = synchronized(preferences) {
        val current = snapshot
        require(current.channels.any { it.id == id })
        if (current.selected?.id != id) write(current.copy(selectedId = id))
    }

    fun delete(id: String) = synchronized(preferences) {
        val current = snapshot
        val remaining = current.channels.filterNot { it.id == id }
        val selected = if (current.selected?.id == id) remaining.firstOrNull()?.id else current.selectedId
        write(ChannelSnapshot(remaining, selected))
    }

    fun observe(observer: (ChannelSnapshot) -> Unit): () -> Unit {
        val initial = snapshot // Migrate before registering, so the initial callback is delivered once.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == DATA_KEY) observer(snapshot)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        observer(initial)
        return { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private fun write(value: ChannelSnapshot) {
        val array = JSONArray()
        value.channels.forEach { channel ->
            array.put(JSONObject().put("id", channel.id).put("name", channel.name)
                .put("url", channel.url))
        }
        val json = JSONObject().put("channels", array).put("selectedId", value.selectedId ?: JSONObject.NULL)
        preferences.edit().putString(DATA_KEY, json.toString()).apply()
    }

    private fun decode(raw: String): ChannelSnapshot {
        val json = JSONObject(raw)
        val array = json.getJSONArray("channels")
        val channels = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            RadioChannel(item.getString("id"), item.getString("name"), item.getString("url"))
        }
        require(channels.map { it.id }.distinct().size == channels.size)
        return ChannelSnapshot(channels, if (json.isNull("selectedId")) null else json.getString("selectedId"))
    }

    companion object { const val DATA_KEY = "channels_v1" }
}
