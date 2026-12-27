package trial;

import android.app.Activity;
import android.media.*;
import android.media.session.*;
import android.os.Bundle;
import android.util.Log;

/** Plays a tone as a music app does: with a session and the audio focus. */
public class Player extends Activity {
    private MediaSession session;
    private AudioTrack track;
    private AudioFocusRequest focus;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        short[] tone = new short[44100];
        for (int n = 0; n < tone.length; n++) tone[n] = (short) (Math.sin(n * 2 * Math.PI * 440 / 44100) * 8000);
        AudioAttributes music = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        track = new AudioTrack.Builder().setAudioAttributes(music).setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(tone.length * 2)
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(44100).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).build();
        track.write(tone, 0, tone.length);
        track.setLoopPoints(0, tone.length, -1);
        session = new MediaSession(this, "trial");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPause() { pause("session"); }
            @Override public void onPlay() { play(); }
        });
        session.setActive(true);
    }

    @Override protected void onResume() { super.onResume(); play(); }

    private void play() {
        AudioManager audio = getSystemService(AudioManager.class);
        if (focus != null) audio.abandonAudioFocusRequest(focus);
        audio.requestAudioFocus(focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setOnAudioFocusChangeListener(change -> { if (change < 0) pause("focus " + change); }).build());
        track.play();
        tell(PlaybackState.STATE_PLAYING);
        Log.i("TrialPlayer", "plays");
    }

    private void pause(String why) {
        track.pause();
        tell(PlaybackState.STATE_PAUSED);
        Log.i("TrialPlayer", "paused by " + why);
    }

    private void tell(int state) {
        session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)
            .setState(state, 0, 1).build());
    }
}
