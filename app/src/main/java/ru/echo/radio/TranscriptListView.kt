package ru.echo.radio

import android.content.Context
import android.text.format.DateFormat
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Bounded history, newest first. Only new rows are inflated; older rows keep their selection. */
class TranscriptListView(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private val rows = mutableMapOf<Long, View>()
    private var rendered: List<TranscriptionEngine.Message>? = null
    init { orientation = VERTICAL }

    fun submit(messages: List<TranscriptionEngine.Message>) {
        if (messages === rendered) return
        rendered = messages
        val ids = messages.map { it.id }.toSet()
        rows.keys.toList().filter { it !in ids }.forEach { removeView(rows.remove(it)) }
        messages.asReversed().forEachIndexed { index, message ->
            val row = rows.getOrPut(message.id) {
                LayoutInflater.from(context).inflate(R.layout.transcript_message, this, false).apply {
                    findViewById<TextView>(R.id.message_text).text = message.text
                    findViewById<TextView>(R.id.message_time).text = DateFormat.format("HH:mm:ss", message.timeMillis)
                }
            }
            if (row.parent == null) addView(row, index)
            row.isSelected = index == 0
        }
    }
}
