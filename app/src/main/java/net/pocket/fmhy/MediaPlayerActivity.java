package net.pocket.fmhy;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Plays downloaded video and audio (MP4, MKV, WebM, MP3, FLAC…), queuing the other media in the same folder. */
@OptIn(markerClass = UnstableApi.class)
public class MediaPlayerActivity extends Activity {
    ExoPlayer player;
    PlayerView view;
    SharedPreferences prefs;
    final ArrayList<File> queue = new ArrayList<>();

    static String key(File f) { return "m_" + Integer.toHexString((f.getPath() + f.length()).hashCode()); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        File file = new File(String.valueOf(getIntent().getStringExtra("path")));
        if (!file.exists()) { Toast.makeText(this, "File not found", Toast.LENGTH_SHORT).show(); finish(); return; }
        prefs = getSharedPreferences("media", 0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);

        view = new PlayerView(this);
        view.setBackgroundColor(Color.BLACK);
        view.setShowSubtitleButton(true);
        view.setShowNextButton(true);
        view.setShowPreviousButton(true);
        view.setShowFastForwardButton(true);
        view.setShowRewindButton(true);
        view.setKeepScreenOn(true);
        setContentView(view);

        boolean audio = Library.kind(file) == Library.AUDIO;
        File[] sib = file.getParentFile() == null ? null : file.getParentFile().listFiles(f -> f.isFile() && Library.kind(f) == (audio ? Library.AUDIO : Library.VIDEO));
        if (sib != null) { Collections.addAll(queue, sib); Collections.sort(queue, (x, y) -> Pages.NATURAL.compare(x.getName(), y.getName())); }
        if (!queue.contains(file)) queue.add(0, file);
        int start = queue.indexOf(file);

        player = new ExoPlayer.Builder(this).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build();
        view.setPlayer(player);
        List<MediaItem> items = new ArrayList<>();
        for (File f : queue) items.add(item(f));
        player.setMediaItems(items, start, prefs.getLong(key(file), 0));
        player.addListener(new Player.Listener() {
            @Override public void onVideoSizeChanged(VideoSize s) {
                if (s.width > 0 && s.height > 0)
                    setRequestedOrientation(s.width >= s.height ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
            }
            @Override public void onPlayerError(PlaybackException e) {
                Toast.makeText(MediaPlayerActivity.this, "Can't play this file: " + e.getErrorCodeName(), Toast.LENGTH_LONG).show();
            }
            @Override public void onMediaItemTransition(MediaItem m, int reason) {
                if (m == null || reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) return;
                int i = player.getCurrentMediaItemIndex();
                if (i >= 0 && i < queue.size()) { long p = prefs.getLong(key(queue.get(i)), 0); if (p > 0) player.seekTo(i, p); }
            }
        });
        player.prepare();
        player.setPlayWhenReady(true);
    }

    MediaItem item(File f) {
        MediaItem.Builder b = new MediaItem.Builder().setUri(Uri.fromFile(f))
            .setMediaMetadata(new MediaMetadata.Builder().setTitle(Library.base(f.getName())).build());
        ArrayList<MediaItem.SubtitleConfiguration> subs = new ArrayList<>();
        String base = Library.base(f.getName());
        File dir = f.getParentFile();
        String[][] kinds = {{"srt", MimeTypes.APPLICATION_SUBRIP}, {"vtt", MimeTypes.TEXT_VTT}, {"ass", MimeTypes.TEXT_SSA}, {"ssa", MimeTypes.TEXT_SSA}};
        if (dir != null) for (String[] k : kinds) {
            File s = new File(dir, base + "." + k[0]);
            if (s.exists()) subs.add(new MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(s)).setMimeType(k[1]).setLanguage("und")
                .setSelectionFlags(subs.isEmpty() ? C.SELECTION_FLAG_DEFAULT : 0).build());
        }
        if (!subs.isEmpty()) b.setSubtitleConfigurations(subs);
        return b.build();
    }

    void savePos() {
        if (player == null) return;
        int i = player.getCurrentMediaItemIndex();
        if (i < 0 || i >= queue.size()) return;
        long pos = player.getCurrentPosition(), dur = player.getDuration();
        boolean nearEnd = dur > 0 && dur - pos < 15_000;
        prefs.edit().putLong(key(queue.get(i)), nearEnd ? 0 : pos).apply();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override protected void onPause() { super.onPause(); savePos(); if (player != null) player.pause(); }

    @Override protected void onDestroy() {
        savePos();
        if (player != null) { player.release(); player = null; }
        super.onDestroy();
    }
}
