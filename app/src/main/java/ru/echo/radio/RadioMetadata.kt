package ru.echo.radio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.media3.common.MediaMetadata
import java.io.ByteArrayOutputStream

/** Local artwork shared by the notification, lock screen and system media controls. */
object RadioMetadata {
    private var cachedChannel: RadioChannel? = null
    private var cachedArtwork: ByteArray? = null

    @Synchronized private fun artwork(channel: RadioChannel): ByteArray {
        if (cachedChannel == channel) return cachedArtwork!!
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 512f, 512f,
            Color.rgb(64, 45, 27), Color.rgb(25, 21, 17), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 512f, 512f, paint)
        paint.shader = null
        paint.color = Color.rgb(239, 181, 104)
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        paint.textSize = 88f
        while (paint.measureText(channel.name) > 440f && paint.textSize > 22f) paint.textSize -= 2f
        canvas.drawText(TextUtils.ellipsize(channel.name, TextPaint(paint), 440f, TextUtils.TruncateAt.END).toString(), 256f, 218f, paint)
        if (!BuildConfig.SPEECH_RECOGNITION) {
            paint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            paint.textSize = 28f
            canvas.drawText("lite", 256f, 255f, paint)
        }
        paint.strokeWidth = 2f
        for (i in -15..15) {
            paint.alpha = if (i == 0) 255 else 90
            val x = 256f + i * 11f
            canvas.drawLine(x, if (i % 5 == 0) 325f else 337f, x, 355f, paint)
        }
        paint.alpha = 255
        canvas.drawLine(256f, 310f, 256f, 367f, paint)
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
            output.toByteArray().also { cachedChannel = channel; cachedArtwork = it }
        }
    }

    fun create(channel: RadioChannel): MediaMetadata = MediaMetadata.Builder()
        .setTitle(channel.name)
        .setArtworkData(artwork(channel), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        .build()
}
