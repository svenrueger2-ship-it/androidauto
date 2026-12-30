package de.parkkino;

import android.content.Context;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;

/**
 * Medien-Sitzung für Park-Kino: Steuerung über Handy-Benachrichtigung, Sperrbildschirm,
 * Bluetooth und (wenn das Auto sie weitergibt) Lenkradtasten. Hält den Ton im Hintergrund am Leben.
 */
final class Playback {

    interface Controls {
        void playPause();
        void play();
        void pause();
        void next();
        void prev();
        void seekTo(long ms);
    }

    private static Playback inst;

    static synchronized Playback get(Context ctx) {
        if (inst == null) inst = new Playback(ctx.getApplicationContext());
        return inst;
    }

    private final Context app;
    private final MediaSession session;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Controls controls;
    private boolean shownPlaying, shown, statePlaying;
    private String shownTitle = "";
    private long stateAt;
    private long shownDur = -2;
    private double statePos;

    private Playback(Context app) {
        this.app = app;
        session = new MediaSession(app, "ParkKino");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { run(c -> c.play()); }
            @Override public void onPause() { run(c -> c.pause()); }
            @Override public void onSkipToNext() { run(c -> c.next()); }
            @Override public void onSkipToPrevious() { run(c -> c.prev()); }
            @Override public void onFastForward() { run(c -> c.next()); }
            @Override public void onRewind() { run(c -> c.prev()); }
            @Override public void onSeekTo(long pos) { run(c -> c.seekTo(pos)); }
            @Override public void onStop() { run(c -> c.pause()); }
        });
    }

    private interface Call { void on(Controls c); }

    private void run(Call call) {
        main.post(() -> { if (controls != null) call.on(controls); });
    }

    MediaSession.Token token() { return session.getSessionToken(); }

    void setControls(Controls c) { controls = c; }

    void toggle() { run(Controls::playPause); }
    void next() { run(Controls::next); }
    void prev() { run(Controls::prev); }

    /** Vom Browser jede Sekunde aufgerufen. */
    void update(boolean has, boolean playing, String title, double posSec, double durSec) {
        if (!has) {
            if (session.isActive()) session.setActive(false);
            if (shown) {
                shown = false;
                PlaybackService.hide(app);
            }
            return;
        }
        if (title == null || title.isEmpty()) title = "Park-Kino";
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND
                | (durSec > 0 ? PlaybackState.ACTION_SEEK_TO : 0);
        // Nur bei Änderung, Sprung oder alle 10 s melden – spart Arbeit im System
        long now = android.os.SystemClock.elapsedRealtime();
        double expected = statePos + (statePlaying ? (now - stateAt) / 1000.0 : 0);
        if (playing != statePlaying || Math.abs(posSec - expected) > 2.5 || now - stateAt > 10000 || !shown) {
            statePlaying = playing;
            statePos = posSec;
            stateAt = now;
            session.setPlaybackState(new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                            (long) (posSec * 1000), playing ? 1f : 0f)
                    .build());
        }
        long durMs = durSec > 0 ? (long) (durSec * 1000) : -1;
        if (!title.equals(shownTitle) || !shown || durMs != shownDur) {
            shownDur = durMs;
            session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Park-Kino")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, durMs)
                    .build());
        }
        if (!session.isActive()) session.setActive(true);
        if (!shown || playing != shownPlaying || !title.equals(shownTitle)) {
            shown = true;
            shownPlaying = playing;
            shownTitle = title;
            PlaybackService.show(app, title, playing);
        }
    }

    /** Nur der Browser, der gerade steuert, darf aufräumen (sonst trifft es eine neue Verbindung). */
    void release(Controls owner) {
        if (controls != owner) return;
        controls = null;
        update(false, false, null, 0, 0);
    }
}
