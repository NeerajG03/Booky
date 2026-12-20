package app.booky;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;

/** Processes a single book on a worker thread. Each published map is already durable. */
public final class PairService extends Service {
  private static final ExecutorService worker = Executors.newSingleThreadExecutor();
  static Job active;
  private static final ArrayDeque<Job> waiting = new ArrayDeque<>();

  static Job forBook(String id) {
    if (active != null && active.id.equals(id)) return active;
    for (Job j : waiting) if (j.id.equals(id)) return j;
    return null;
  }

  // If playback approaches the edge of the matched audio, prioritize its next windows.
  private static boolean urgent(Job job) {
    RecordingService live = RecordingService.live;
    if (live == null
        || !live.playing
        || job == null
        || job.audio == null
        || job.audio != live.audio) return false;
    int part = live.audio.part(live.time);
    Alignment.Map map = live.audio.maps[part];
    return !map.complete && live.time - live.audio.starts[part] + 120000 >= map.through;
  }

  static void prioritize() {
    RecordingService s = RecordingService.live;
    if (active == null || s == null || s.audio == null || s.audio == active.audio) return;
    Job target = forBook(s.audio.id);
    if (urgent(target) && waiting.remove(target)) {
      waiting.addFirst(target);
      active.rotate = true;
    }
  }

  static void cancel(String id) {
    Job job = forBook(id);
    if (job == null) return;
    job.cancelled = true;
    waiting.remove(job);
  }

  static void pause(Reader r) {
    Job j = forBook(r.book);
    if (j == null) return;
    r.prefs.edit().putBoolean("pausedMatch:" + j.id, true).apply();
    if (j == active) {
      j.cancelled = true;
      j.progress = "Pausing…";
    } else waiting.remove(j);
    r.refresh();
  }

  private final Handler main = new Handler(Looper.getMainLooper());
  private static final String CHANNEL = "matching";

  static final class Job {
    final String id, label;
    final ArrayList<String> rows;
    final ArrayList<Uri> files;
    volatile boolean cancelled, rotate;
    int windows;
    String progress = "Opening audio…";
    Recording audio;

    Job(Recording existing) {
      audio = existing;
      id = existing.id;
      rows = existing.rows;
      files = null;
      label = existing.label;
    }

    Job(Reader r, ArrayList<Uri> files, String label) {
      this.id = r.book;
      this.label = label;
      this.files = files;
      rows = r.rows;
      audio = r.audio.current;
    }
  }

  static void start(Reader r, ArrayList<Uri> files, String label) {
    if (forBook(r.book) != null) return;
    r.prefs.edit().remove("pausedMatch:" + r.book).apply();
    enqueue(r, new Job(r, files, label));
  }

  static void enqueue(Reader r, Job job) {
    if (forBook(job.id) != null) return;
    r.prefs.edit().remove("completeMatch:" + job.id).apply();
    if (active != null) {
      job.progress = "Queued";
      waiting.addLast(job);
      r.refresh();
      return;
    }
    active = job;
    try {
      r.startForegroundService(new Intent(r, PairService.class));
      r.refresh();
    } catch (RuntimeException e) {
      active = null;
      r.message("Couldn’t start matching. Try again.");
    }
  }

  private void notice(String text, int percent) {
    PendingIntent open =
        PendingIntent.getActivity(
            this,
            80,
            new Intent(this, Reader.class)
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE);
    PendingIntent pause =
        PendingIntent.getService(
            this,
            81,
            new Intent(this, PairService.class).setAction("pause"),
            PendingIntent.FLAG_IMMUTABLE);
    startForeground(
        431,
        new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.book_notification)
            .setContentTitle("Matching audiobook")
            .setContentText(text)
            .setContentIntent(open)
            .setProgress(100, Math.max(0, percent), percent < 0)
            .setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(null, "Pause", pause).build())
            .build());
  }

  @Override
  public IBinder onBind(Intent i) {
    return null;
  }

  @Override
  public int onStartCommand(Intent i, int flags, int startId) {
    Job j = active;
    if (j == null) {
      stopSelf();
      return START_NOT_STICKY;
    }
    if ("pause".equals(i.getAction())) {
      getSharedPreferences("reader", 0).edit().putBoolean("pausedMatch:" + j.id, true).apply();
      j.cancelled = true;
      return START_NOT_STICKY;
    }
    getSystemService(NotificationManager.class)
        .createNotificationChannel(
            new NotificationChannel(
                CHANNEL, "Matching audiobooks", NotificationManager.IMPORTANCE_LOW));
    notice(j.progress, -1);
    worker.execute(() -> run(j));
    return START_NOT_STICKY;
  }

  private void run(Job j) {
    PowerManager.WakeLock lock =
        getSystemService(PowerManager.class)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Booky:Matching");
    String error = null;
    try {
      lock.acquire(6 * 3600000L);
      Recording a =
          j.audio != null ? j.audio : Recording.attach(this, j.id, j.rows, j.label, j.files);
      main.post(
          () -> {
            if (active != j) return;
            j.audio = a;
            j.progress = "Matching…";
            Audiobooks.changed(j, null);
          });
      for (int n = 0; n < a.paths.length && !j.cancelled; n++) {
        if (j.rotate) break;
        if (a.maps[n].complete) continue;
        int part = n;
        int length = (n + 1 < a.paths.length ? a.starts[n + 1] : a.duration) - a.starts[n];
        Alignment.Map m =
            Alignment.run(
                this,
                a.mapId(n),
                Uri.fromFile(new File(a.paths[n])),
                a.rows,
                (partial, pct) -> {
                  int total = (int) ((100L * a.starts[part] + (long) length * pct) / a.duration);
                  main.post(
                      () -> {
                        if (active != j) return;
                        a.maps[part] = partial;
                        if (!waiting.isEmpty() && ++j.windows >= 18 && !urgent(j)) j.rotate = true;
                        String label =
                            total == 0
                                ? "Matching · " + Audiobooks.clock(partial.through)
                                : "Matching " + total + "%";
                        if (!label.equals(j.progress)) {
                          j.progress = label;
                          notice(label, total);
                        }
                        Audiobooks.changed(j, null);
                      });
                  return !j.cancelled && !j.rotate;
                });
        main.post(() -> a.maps[part] = m);
      }
    } catch (Exception | LinkageError e) {
      android.util.Log.w("BookyPair", e.getClass().getSimpleName());
      error =
          "Couldn’t match the recording. Check that it’s unprotected and there’s space on the"
              + " device.";
    } finally {
      if (lock.isHeld()) lock.release();
      String message = error;
      main.post(
          () -> {
            if (active != j) return;
            active = null;
            if (j.audio != null && j.audio.complete())
              getSharedPreferences("reader", 0)
                  .edit()
                  .putBoolean("completeMatch:" + j.id, true)
                  .apply();
            if (j.rotate && !j.cancelled && message == null && !j.audio.complete()) {
              j.windows = 0;
              j.rotate = false;
              j.progress = "Queued";
              waiting.addLast(j);
            } else Audiobooks.changed(j, message);
            Job next = waiting.pollFirst();
            if (next == null) {
              stopForeground(STOP_FOREGROUND_REMOVE);
              stopSelf();
            } else {
              active = next;
              next.progress = "Opening audio…";
              notice(next.progress, -1);
              worker.execute(() -> run(next));
            }
          });
    }
  }

  @Override
  public void onDestroy() {
    if (active != null) active.cancelled = true;
    super.onDestroy();
  }
}
