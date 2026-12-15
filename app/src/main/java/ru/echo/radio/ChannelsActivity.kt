package ru.echo.radio

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.UUID

class ChannelsActivity : ThemedActivity() {
    private val channels by lazy { ChannelStore(this) }
    private var editor: AlertDialog? = null
    private var editingId: String? = null
    private var fields: List<EditText>? = null
    private var deleteConfirmation: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_channels)
        findViewById<View>(R.id.back_button).setOnClickListener { finish() }
        findViewById<View>(R.id.add_channel_button).setOnClickListener { showChannelEditor() }
        val padding = (16 * resources.displayMetrics.density).toInt()
        findViewById<View>(R.id.channels_root).setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            view.setPadding(insets.systemWindowInsetLeft, padding + insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, padding + insets.systemWindowInsetBottom)
            insets
        }
        renderChannels()
        if (savedInstanceState?.getBoolean("editor_open") == true) {
            showChannelEditor(savedInstanceState.getString("editing_id"), listOf(
                savedInstanceState.getString("draft_name").orEmpty(),
                savedInstanceState.getString("draft_frequency").orEmpty(),
                savedInstanceState.getString("draft_url").orEmpty()))
        }
    }

    private fun renderChannels() {
        RadioWidget.updateAll(this)
        TranscriptWidget.updateAll(this)
        val state = channels.snapshot
        findViewById<View>(R.id.channels_empty).visibility = if (state.channels.isEmpty()) View.VISIBLE else View.GONE
        val list = findViewById<LinearLayout>(R.id.channels_list)
        list.removeAllViews()
        state.channels.forEach { channel ->
            val row = layoutInflater.inflate(R.layout.channel_row, list, false)
            row.findViewById<TextView>(R.id.channel_row_name).text = channel.name
            row.findViewById<TextView>(R.id.channel_row_frequency).text = channel.frequency
            row.isSelected = state.selected?.id == channel.id
            row.findViewById<View>(R.id.channel_selected).visibility = if (row.isSelected) View.VISIBLE else View.INVISIBLE
            row.findViewById<TextView>(R.id.channel_row_frequency)
                .setTextColor(getColor(if (row.isSelected) R.color.amber else R.color.muted))
            row.setOnClickListener { channels.select(channel.id); renderChannels() }
            row.findViewById<View>(R.id.edit_channel_button).apply {
                contentDescription = getString(R.string.edit_named_channel, channel.name)
                setOnClickListener { showChannelEditor(channel.id) }
            }
            list.addView(row)
        }
    }

    internal fun showChannelEditor(id: String? = null, draft: List<String>? = null): AlertDialog {
        editor?.takeIf { it.isShowing }?.let { return it }
        editingId = id
        val channel = channels.snapshot.channels.firstOrNull { it.id == id }
        val content = layoutInflater.inflate(R.layout.dialog_channel, null)
        val inputs = listOf(R.id.channel_name_input, R.id.channel_frequency_input, R.id.channel_url_input)
            .map { content.findViewById<EditText>(it) }
        val values = draft ?: listOf(channel?.name.orEmpty(), channel?.frequency.orEmpty(), channel?.url.orEmpty())
        inputs.forEachIndexed { index, input -> input.setText(values[index]) }
        fields = inputs
        val builder = AlertDialog.Builder(this).setTitle(if (channel == null) R.string.add_channel else R.string.edit_channel)
            .setView(content).setPositiveButton(R.string.save, null).setNegativeButton(android.R.string.cancel, null)
        if (channel != null) builder.setNeutralButton(R.string.delete_channel, null)
        val dialog = builder.create()
        editor = dialog
        dialog.setOnDismissListener { if (editor === dialog) { editor = null; fields = null; editingId = null } }
        dialog.show()
        run {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = RadioChannel(id ?: UUID.randomUUID().toString(), inputs[0].text.toString(),
                    inputs[1].text.toString(), inputs[2].text.toString()).normalized()
                val invalid = when {
                    value.name.isBlank() -> 0 to R.string.channel_name_required
                    !RadioChannel.validFrequency(value.frequency) -> 1 to R.string.channel_frequency_invalid
                    !StreamPlayback.validUrl(value.url) -> 2 to R.string.invalid_url
                    else -> null
                }
                if (invalid != null) {
                    inputs[invalid.first].error = getString(invalid.second)
                    inputs[invalid.first].requestFocus()
                } else {
                    channels.save(value)
                    renderChannels()
                    dialog.dismiss()
                }
            }
            if (channel != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                deleteConfirmation = AlertDialog.Builder(this).setTitle(R.string.delete_channel)
                    .setMessage(getString(R.string.delete_channel_confirmation, channel.name))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.delete_channel) { _, _ ->
                        channels.delete(channel.id); renderChannels(); dialog.dismiss()
                    }.show()
            }
            inputs[2].setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) { dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); true }
                else false
            }
        }
        dialog.window?.apply {
            setBackgroundDrawableResource(R.drawable.channel_dialog_background)
            val metrics = resources.displayMetrics
            setLayout(minOf((metrics.widthPixels - 48 * metrics.density).toInt(),
                (400 * metrics.density).toInt()), android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)
            .forEach { button -> dialog.getButton(button)?.apply {
                isAllCaps = false
                setTextColor(getColor(R.color.amber))
            } }
        return dialog
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("editor_open", editor?.isShowing == true)
        outState.putString("editing_id", editingId)
        fields?.let { outState.putString("draft_name", it[0].text.toString())
            outState.putString("draft_frequency", it[1].text.toString()); outState.putString("draft_url", it[2].text.toString()) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() { deleteConfirmation?.dismiss(); editor?.dismiss(); super.onDestroy() }
}
