package app.booky;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.media.*;
import android.media.session.*;
import android.os.*;
import android.widget.Toast;

/** The session owns playback across rotation, backgrounding and screen lock. Main thread only. */
public final class RecordingService extends Service {
  static RecordingService live;
  static Recording queued;
  Recording audio;
  private MediaSession session;
  private Bitmap artwork;
  private MediaPlayer player;
  private SharedPreferences prefs;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final AudioAttributes attributes =
      new AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_MEDIA)
          .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
          .build();
  private final AudioFocusRequest focus =
      new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
          .setAudioAttributes(attributes)
          .setOnAudioFocusChangeListener(
              change -> {
                if (change < 0) pause();
              })
          .build();
  private final BroadcastReceiver unplug =
      new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
          pause();
        }
      };
  private boolean prepared, seeking;
  boolean playing;
  int time;
  private int part = -1, baseTime;
  private long saved;
  private final PlaybackClock clock = new PlaybackClock();
  private float rate = 1f;

  boolean advancing() {
    return playing && prepared && !seeking;
  }

  double positionAt(long nanos) {
    return advancing() ? clock.frame(nanos) : time;
  }

  private static final String CHANNEL = "audiobook";

  static void play(Reader r, Recording a, int at) {
    queued = a;
    try {
      r.startForegroundService(new Intent(r, RecordingService.class).putExtra("time", at));
    } catch (RuntimeException e) {
      queued = null;
      r.message("Couldn’t start playback. Try again.");
    }
  }

  @Override
  public IBinder onBind(Intent i) {
    return null;
  }

  @Override
  public void onCreate() {
    super.onCreate();
    live = this;
    prefs = getSharedPreferences("reader", 0);
    getSystemService(NotificationManager.class)
        .createNotificationChannel(
            new NotificationChannel(CHANNEL, "Audiobooks", NotificationManager.IMPORTANCE_LOW));
    session = new MediaSession(this, "Booky");
    session.setCallback(
        new MediaSession.Callback() {
          public void onPause() {
            pause();
          }

          public void onPlay() {
            if (audio != null) launch(time);
          }

          public void onStop() {
            close();
          }

          public void onSeekTo(long ms) {
            move((int) ms);
          }

          public void onFastForward() {
            move(time + 15000);
          }

          public void onRewind() {
            move(time - 15000);
          }
        });
    IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
    if (Build.VERSION.SDK_INT >= 33) registerReceiver(unplug, filter, RECEIVER_NOT_EXPORTED);
    else registerReceiver(unplug, filter);
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int id) {
    if (queued == null) {
      if (audio != null) return START_NOT_STICKY;
      stopSelf();
      return START_NOT_STICKY;
    }
    if (audio != queued) {
      release();
      audio = queued;
      artwork = null;
      Recording requested = audio;
      Cover.playback(
          requested,
          bitmap ->
              handler.post(
                  () -> {
                    if (audio != requested) return;
                    artwork = bitmap;
                    metadata();
                    publish();
                  }));
    }
    queued = null;
    metadata();
    session.setActive(true);
    launch(intent.getIntExtra("time", 0));
    return START_NOT_STICKY;
  }

  private void metadata() {
    MediaMetadata.Builder info =
        new MediaMetadata.Builder()
            .putString(
                MediaMetadata.METADATA_KEY_TITLE, prefs.getString("title" + audio.id, "Audiobook"))
            .putLong(MediaMetadata.METADATA_KEY_DURATION, audio.duration);
    if (artwork != null) info.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork);
    session.setMetadata(info.build());
  }

  private float speed() {
    return prefs.getFloat("recordingSpeed", 1f);
  }

  private void publish() {
    int state = playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
    session.setPlaybackState(
        new PlaybackState.Builder()
            .setState(state, time, playing ? speed() : 0)
            .setActions(
                PlaybackState.ACTION_PLAY_PAUSE
                    | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY
                    | PlaybackState.ACTION_STOP
                    | PlaybackState.ACTION_REWIND
                    | PlaybackState.ACTION_FAST_FORWARD
                    | PlaybackState.ACTION_SEEK_TO)
            .build());
    PendingIntent open =
        PendingIntent.getActivity(
            this,
            32,
            new Intent(this, Reader.class)
                .setAction("app.booky.LISTEN")
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE);
    Notification n =
        new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.book_notification)
            .setLargeIcon(artwork)
            .setContentTitle(prefs.getString("title" + audio.id, "Audiobook"))
            .setContentText(playing ? "Playing" : "Paused")
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setOngoing(playing)
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()))
            .build();
    if (playing) startForeground(432, n);
    else {
      getSystemService(NotificationManager.class).notify(432, n);
      stopForeground(STOP_FOREGROUND_DETACH);
    }
  }

  private void launch(int ms) {
    playing = true;
    publish();
    if (getSystemService(AudioManager.class).requestAudioFocus(focus)
        != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
      pause();
      Toast.makeText(this, "Audio is busy", Toast.LENGTH_SHORT).show();
      return;
    }
    if (ms == time && prepared && !seeking) resumePlayer();
    else move(ms);
  }

  static int source(MediaPlayer player, Recording audio, int index, int time)
      throws java.io.IOException {
    int baseTime = audio.starts[index];
    Mp3Index frames = audio.frames[index];
    if (frames == null || time == baseTime) player.setDataSource(audio.paths[index]);
    else
      try (java.io.FileInputStream file = new java.io.FileInputStream(audio.paths[index])) {
        // Start two frames early for the MP3 bit reservoir. The clock includes the preroll.
        int frame = Math.max(0, frames.frame(time - baseTime) - 2);
        baseTime += frames.time(frame);
        int bytes = frames.offset(frame);
        player.setDataSource(file.getFD(), bytes, file.getChannel().size() - bytes);
      }
    return baseTime;
  }

  void move(int ms) {
    if (audio == null) return;
    time = Math.max(0, Math.min(ms, audio.duration - 1));
    handler.removeCallbacks(tick);
    int index = audio.part(time);
    try {
      if (index == part && prepared && audio.frames[index] == null) {
        if (player.isPlaying()) player.pause();
        seek();
      } else {
        release();
        part = index;
        player = new MediaPlayer();
        player.setAudioAttributes(attributes);
        player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
        baseTime = source(player, audio, index, time);
        player.setOnErrorListener(
            (p, w, e) -> {
              if (p == player) error();
              return true;
            });
        player.setOnPreparedListener(
            p -> {
              if (p != player) return;
              prepared = true;
              if (audio.frames[part] == null) seek();
              else if (playing) resumePlayer();
            });
        player.setOnSeekCompleteListener(
            p -> {
              if (p != player) return;
              seeking = false;
              if (playing) resumePlayer();
            });
        player.setOnCompletionListener(
            p -> {
              if (p != player || seeking || !playing) return;
              if (part + 1 < audio.paths.length) move(audio.starts[part + 1]);
              else {
                time = audio.duration - 1;
                close();
              }
            });
        player.prepareAsync();
      }
      update(true);
      publish();
    } catch (Exception e) {
      error();
    }
  }

  private void seek() {
    try {
      seeking = true;
      player.seekTo(time - audio.starts[part], MediaPlayer.SEEK_CLOSEST);
    } catch (RuntimeException e) {
      error();
    }
  }

  void resumePlayer() {
    if (!playing || !prepared || seeking) return;
    try {
      player.start();
      rate = speed();
      clock.reset(time, rate, System.nanoTime());
      player.setPlaybackParams(player.getPlaybackParams().setSpeed(rate));
      publish();
      handler.removeCallbacks(tick);
      handler.post(tick);
    } catch (RuntimeException e) {
      error();
    }
  }

  private final Runnable tick =
      new Runnable() {
        public void run() {
          if (!playing || !prepared || seeking) return;
          time = Math.min(audio.duration - 1, baseTime + player.getCurrentPosition());
          update(false);
          handler.postDelayed(this, Audiobooks.visible.get() == null ? 500 : 40);
        }
      };

  private void update(boolean force) {
    long now = SystemClock.elapsedRealtime();
    if (force) clock.reset(time, rate, System.nanoTime());
    else clock.observe(time, rate, System.nanoTime());
    if (force || now - saved > 2000) {
      PairService.prioritize();
      saved = now;
      audio.store(prefs, time);
    }
    Audiobooks.sync(this, force);
  }

  void pause() {
    if (!playing) return;
    playing = false;
    if (prepared && !seeking) {
      player.pause();
      time = Math.min(audio.duration - 1, baseTime + player.getCurrentPosition());
    }
    handler.removeCallbacks(tick);
    getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
    update(true);
    publish();
  }

  private void error() {
    close();
    Toast.makeText(
            this,
            "Couldn’t play this recording. Check the file and try pairing again.",
            Toast.LENGTH_LONG)
        .show();
  }

  private void release() {
    handler.removeCallbacks(tick);
    if (player != null) player.release();
    player = null;
    prepared = seeking = false;
    part = -1;
  }

  void close() {
    if (audio != null) {
      playing = false;
      update(true);
      audio = null;
      artwork = null;
    }
    release();
    session.setActive(false);
    getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
    stopForeground(STOP_FOREGROUND_REMOVE);
    getSystemService(NotificationManager.class).cancel(432);
    stopSelf();
  }

  @Override
  public void onDestroy() {
    if (audio != null) close();
    unregisterReceiver(unplug);
    session.release();
    if (live == this) live = null;
    super.onDestroy();
  }
}
