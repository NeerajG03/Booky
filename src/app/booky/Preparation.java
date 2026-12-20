package app.booky;

import android.app.*;
import android.content.*;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class Preparation extends Service {
  static final String CHANNEL = "narration";
  static volatile String active = "";
  static volatile boolean pause;
  private static final ExecutorService worker = Executors.newSingleThreadExecutor();
  private SharedPreferences prefs;
  private NotificationManager notifications;

  static String id(String book, int speaker) {
    return "prep:" + book + ":" + speaker;
  }

  static String summary(Reader reader) {
    String id = id(reader.book, reader.narrator);
    int count = reader.prefs.getInt(id, 0);
    if (active.equals(id))
      return (pause ? "Pausing" : "Preparing") + " · " + count + " / " + reader.rows.size();
    if (count == reader.rows.size()) return "Ready offline";
    if (count > 0) return "Paused · " + count + " / " + reader.rows.size();
    return "";
  }

  private Notification notice(String label, int current, int total, boolean ongoing) {
    PendingIntent open =
        PendingIntent.getActivity(
            this,
            0,
            new Intent(this, Reader.class)
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE);
    Notification.Builder builder =
        new Notification.Builder(this, CHANNEL)
            .setContentTitle("Booky")
            .setContentText(label)
            .setSmallIcon(R.drawable.book_notification)
            .setContentIntent(open)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!ongoing);
    if (ongoing) {
      PendingIntent cancel =
          PendingIntent.getService(
              this,
              1,
              new Intent(this, Preparation.class).setAction("pause"),
              PendingIntent.FLAG_IMMUTABLE);
      builder
          .setProgress(total, current, total == 0)
          .addAction(new Notification.Action.Builder(null, "Pause", cancel).build());
    }
    return builder.build();
  }

  @Override
  public IBinder onBind(Intent i) {
    return null;
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    if ("pause".equals(intent.getAction())) {
      pause = true;
      if (active.isEmpty()) stopSelf();
      return START_NOT_STICKY;
    }
    if (!active.isEmpty()) return START_NOT_STICKY;
    String book = intent.getStringExtra("book");
    int speaker = intent.getIntExtra("speaker", 0);
    prefs = getSharedPreferences("reader", 0);
    notifications = getSystemService(NotificationManager.class);
    notifications.createNotificationChannel(
        new NotificationChannel(CHANNEL, "Offline audiobooks", NotificationManager.IMPORTANCE_LOW));
    notifications.cancel(9);
    startForeground(8, notice("Preparing offline narration", 0, 0, true));
    pause = false;
    active = id(book, speaker);
    worker.execute(() -> prepare(book, speaker));
    return START_NOT_STICKY;
  }

  private void prepare(String book, int speaker) {
    PowerManager.WakeLock lock =
        getSystemService(PowerManager.class)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Booky:prepare");
    String result = "Preparation paused";
    try {
      lock.acquire(6 * 60 * 60 * 1000L);
      List<String> lines = new ArrayList<>();
      if (book.equals("sample")) {
        try (BufferedReader reader =
            new BufferedReader(new InputStreamReader(getAssets().open("alice.txt")))) {
          String line;
          while ((line = reader.readLine()) != null) lines.add(line);
        }
      } else lines = new Book(new File(getFilesDir(), book)).rows;
      long last = 0;
      int saved = prefs.getInt(active, 0);
      for (int i = 0; i < lines.size() && !pause; i++) {
        Neural.shared.render(this, book, lines.get(i), speaker);
        long now = SystemClock.elapsedRealtime();
        if ((i + 1 > saved && now - last > 900) || i + 1 == lines.size() || pause) {
          last = now;
          prefs.edit().putInt(active, Math.max(i + 1, saved)).apply();
          notifications.notify(
              8,
              notice("Preparing · " + (i + 1) + " / " + lines.size(), i + 1, lines.size(), true));
        }
        if (i + 1 == lines.size()) result = "Your offline audiobook is ready";
      }
    } catch (Exception | LinkageError e) {
      result = "Preparation stopped. Check storage and resume in Voice.";
      android.util.Log.w("BookyVoice", e.getClass().getSimpleName());
    } finally {
      if (lock.isHeld()) lock.release();
      String finalResult = result;
      new Handler(getMainLooper())
          .post(
              () -> {
                active = "";
                prefs
                    .edit()
                    .putString("prepEvent", finalResult)
                    .putLong("prepTime", SystemClock.elapsedRealtime())
                    .apply();
                stopForeground(STOP_FOREGROUND_REMOVE);
                notifications.notify(9, notice(finalResult, 0, 0, false));
                stopSelf();
              });
    }
  }
}
