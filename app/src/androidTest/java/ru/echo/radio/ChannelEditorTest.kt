package ru.echo.radio

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChannelEditorTest {
    @Test fun editorHasOnlyNameAndUrlAndRestoresBothDraftFields() {
        fun fields(view: View): List<EditText> = when (view) {
            is EditText -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { fields(view.getChildAt(it)) }
            else -> emptyList()
        }
        ActivityScenario.launch(ChannelsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val dialog = activity.showChannelEditor()
                assertEquals(2, fields(dialog.window!!.decorView).size)
                dialog.findViewById<EditText>(R.id.channel_name_input).setText("Мой канал")
                dialog.findViewById<EditText>(R.id.channel_url_input).setText("https://radio.example/live")
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                val dialog = activity.showChannelEditor()
                assertEquals(2, fields(dialog.window!!.decorView).size)
                assertEquals("Мой канал", dialog.findViewById<EditText>(R.id.channel_name_input).text.toString())
                assertEquals("https://radio.example/live", dialog.findViewById<EditText>(R.id.channel_url_input).text.toString())
                dialog.dismiss()
            }
        }
    }
}
