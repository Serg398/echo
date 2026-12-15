package ru.echo.radio

data class RadioChannel(val id: String, val name: String, val url: String) {
    fun normalized() = copy(name = name.trim(), url = url.trim())
}

data class ChannelSnapshot(val channels: List<RadioChannel>, val selectedId: String?) {
    val selected: RadioChannel? get() = channels.firstOrNull { it.id == selectedId } ?: channels.firstOrNull()
}
