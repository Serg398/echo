package ru.echo.radio;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Framework-only probe: the separate test APK UID cannot load Echo's runtime libraries. */
public class ExternalAudioProbeActivity extends Activity {
    private MediaPlayer player;
    private AudioManager audio;
    private File wave;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {};

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        android.widget.TextView label = new android.widget.TextView(this);
        label.setText("Проверка параллельного звука Эхо");
        setContentView(label);
        audio = getSystemService(AudioManager.class);
        try {
            byte[] pcm = new byte[16000 * 2 * 30];
            ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            header.put(new byte[]{82,73,70,70}).putInt(36 + pcm.length).put(new byte[]{87,65,86,69,102,109,116,32});
            header.putInt(16).putShort((short)1).putShort((short)1).putInt(16000).putInt(32000);
            header.putShort((short)2).putShort((short)16).put(new byte[]{100,97,116,97}).putInt(pcm.length);
            wave = new File(getCacheDir(), "focus-probe.wav");
            try (FileOutputStream out = new FileOutputStream(wave)) { out.write(header.array()); out.write(pcm); }
            player = new MediaPlayer();
            player.setAudioAttributes(new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setDataSource(wave.getAbsolutePath()); player.setVolume(0f, 0f);
            player.setLooping(true); player.prepare(); player.start();
            runProbe(getIntent());
        } catch (Exception error) { throw new IllegalStateException(error); }
    }

    @Override public void onNewIntent(Intent intent) { super.onNewIntent(intent); runProbe(intent); }

    @SuppressWarnings("deprecation") private void runProbe(Intent intent) {
        if (intent.getBooleanExtra("finish", false)) { finishAndRemoveTask(); return; }
        audio.abandonAudioFocus(focusListener);
        int gain = intent.getIntExtra("gain", AudioManager.AUDIOFOCUS_GAIN);
        int stream = intent.getIntExtra("stream", AudioManager.STREAM_MUSIC);
        int result = audio.requestAudioFocus(focusListener, stream, gain);
        handler.postDelayed(() -> sendBroadcast(new Intent("ru.echo.radio.test.FOCUS_PROBE")
            .setPackage(intent.getStringExtra("targetPackage")).putExtra("gain", gain).putExtra("result", result)
            .putExtra("uid", android.os.Process.myUid()).putExtra("playing", player != null && player.isPlaying())), 1500);
    }

    @SuppressWarnings("deprecation") @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        audio.abandonAudioFocus(focusListener);
        if (player != null) player.release();
        if (wave != null) wave.delete();
        super.onDestroy();
    }
}
