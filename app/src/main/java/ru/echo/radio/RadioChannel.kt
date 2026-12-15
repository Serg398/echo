package ru.echo.radio

import java.math.BigDecimal

data class RadioChannel(val id: String, val name: String, val frequency: String, val url: String) {
    fun normalized() = copy(name = name.trim(), frequency = frequency.trim().replace(',', '.'), url = url.trim())

    companion object {
        fun validFrequency(value: String): Boolean {
            val number = value.trim().replace(',', '.')
            return number.matches(Regex("[0-9]+(?:\\.[0-9]+)?")) &&
                runCatching { BigDecimal(number).signum() > 0 }.getOrDefault(false)
        }
    }
}

data class ChannelSnapshot(val channels: List<RadioChannel>, val selectedId: String?) {
    val selected: RadioChannel? get() = channels.firstOrNull { it.id == selectedId } ?: channels.firstOrNull()
}
