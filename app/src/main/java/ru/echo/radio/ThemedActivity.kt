package ru.echo.radio

import android.app.Activity
import android.content.Context
import android.content.res.Configuration

/** An app preference, independent of the phone's system appearance. */
abstract class ThemedActivity : Activity() {
    private var amoled = false

    override fun attachBaseContext(newBase: Context) {
        amoled = newBase.getSharedPreferences("radio", MODE_PRIVATE).getBoolean("amoled_theme", false)
        val configuration = Configuration(newBase.resources.configuration)
        configuration.uiMode = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            if (amoled) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        super.attachBaseContext(newBase.createConfigurationContext(configuration))
    }

    override fun onResume() {
        super.onResume()
        if (amoled != getSharedPreferences("radio", MODE_PRIVATE).getBoolean("amoled_theme", false)) recreate()
    }
}
