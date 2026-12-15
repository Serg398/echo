package ru.echo.radio

import android.os.Bundle
import android.view.View
import android.widget.TextView

class SettingsActivity : ThemedActivity() {
    private val channels by lazy { ChannelStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        @Suppress("DEPRECATION")
        val info = packageManager.getPackageInfo(packageName, 0)
        @Suppress("DEPRECATION")
        val code = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        findViewById<TextView>(R.id.app_version).text = getString(R.string.app_version, info.versionName.orEmpty(), code)
        findViewById<android.widget.Switch>(R.id.amoled_toggle).apply {
            isChecked = getSharedPreferences("radio", MODE_PRIVATE).getBoolean("amoled_theme", false)
            setOnCheckedChangeListener { _, enabled ->
                getSharedPreferences("radio", MODE_PRIVATE).edit().putBoolean("amoled_theme", enabled).apply()
                recreate()
            }
        }
        findViewById<View>(R.id.back_button).setOnClickListener { finish() }
        findViewById<View>(R.id.channels_row).setOnClickListener {
            startActivity(android.content.Intent(this, ChannelsActivity::class.java))
        }
        val padding = (16 * resources.displayMetrics.density).toInt()
        findViewById<View>(R.id.settings_root).setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            view.setPadding(insets.systemWindowInsetLeft, padding + insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, padding + insets.systemWindowInsetBottom)
            insets
        }
        updateSummary()
    }

    override fun onResume() { super.onResume(); updateSummary() }

    private fun updateSummary() {
        findViewById<TextView>(R.id.channels_summary).text = channels.snapshot.selected?.let {
            "${it.name} · ${it.frequency}"
        } ?: getString(R.string.no_channels)
    }

}
