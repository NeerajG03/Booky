package app.booky;

import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.util.*;

/** Reader-side bridge. The services never hold an Activity or its views. */
final class Audiobooks {
  static final String ALICE = "alice-kara";
  static final int PICK = 83;
  static WeakReference<Audiobooks> visible = new WeakReference<>(null);
  final Reader r;
  Recording current;
  private Alignment.Word last;
  private Settings sheet;
  private TextView detail, firstPassage, transport;
  private SeekBar bar;
  private int second = -1;
  private boolean dragging, loading;

  Audiobooks(Reader r) {
    this.r = r;
  }

  static void changed(PairService.Job job, String error) {
    Audiobooks a = visible.get();
    if (a == null || !job.id.equals(a.r.book)) return;
    boolean fresh = a.current != job.audio;
    a.current = job.audio;
    if (fresh) a.r.listening.clear();
    if (!a.r.running
        && a.last == null
        && a.current != null
        && a.saved() >= 0
        && a.current.word(a.saved()) != null) a.highlight(a.saved(), true);
    if (error != null) a.r.message(error);
    if (PairService.active == null && error == null && a.current != null)
      a.r.message(a.current.state());
    if (fresh || PairService.active == null) {
      if (a.sheet != null && a.sheet.isShowing()) {
        a.sheet.dismiss();
        a.options();
      }
    }
    if (fresh || PairService.active == null) a.r.refresh();
    else a.chrome();
  }

  void activate() {
    visible = new WeakReference<>(this);
    if (r.rows.isEmpty() || r.opening) return;
    if (current == null && !loading && r.prefs.contains("paired:" + r.book)) load();
    else if (service() != null) sync(service(), true);
    else if (current != null && r.running) {
      r.running = false;
      r.refresh();
    }
  }

  private boolean restored;

  void restoreQueue() {
    if (restored) return;
    restored = true;
    for (String k : r.prefs.getAll().keySet()) {
      if (!k.startsWith("paired:")) continue;
      String id = k.substring(7);
      if (Catalog.audio(id)
          || id.equals(r.book)
          || PairService.forBook(id) != null
          || r.prefs.getBoolean("pausedMatch:" + id, false)
          || r.prefs.getBoolean("completeMatch:" + id, false)) continue;
      r.io.execute(
          () -> {
            try {
              Book book = new Book(new File(r.getFilesDir(), id));
              Recording audio = Recording.read(r, id, book.rows);
              if (audio == null || audio.complete()) return;
              r.handler.post(
                  () -> {
                    if (!r.isDestroyed()
                        && !id.equals(r.book)
                        && r.prefs.contains(k)
                        && !r.prefs.getBoolean("pausedMatch:" + id, false))
                      PairService.enqueue(r, new PairService.Job(audio));
                  });
            } catch (Exception ignored) {
              // The reader shows recovery options if the user opens an unavailable recording.
            }
          });
    }
  }

  void load() {
    if (sheet != null) sheet.dismiss();
    last = null;
    second = -1;
    current = null;
    loading = false;
    String id = r.book;
    ArrayList<String> rows = r.rows;
    PairService.Job j = PairService.forBook(id);

    RecordingService live = RecordingService.live;
    if (live != null && live.audio != null && live.audio.id.equals(id)) {
      current = live.audio;
      sync(live, true);
      return;
    }
    if (j != null) {
      current = j.audio;
      if (current != null && saved() >= 0)
        r.list.post(
            () -> {
              if (r.rows == rows) highlight(saved(), true);
            });
      return;
    }
    if (!r.prefs.contains("paired:" + id)) {
      if (id.equals(ALICE) && !r.prefs.getBoolean("aliceDetached", false)) {
        PairService.start(
            r, new ArrayList<>(Collections.singletonList(null)), "Kara Shallenberg · Chapter 1");
      }
      return;
    }
    loading = true;
    r.io.execute(
        () -> {
          Recording a = null;
          try {
            a = Recording.read(r, id, rows);
          } catch (Exception e) {
          }
          Recording loaded = a;
          r.handler.post(
              () -> {
                if (r.isDestroyed() || r.rows != rows) return;
                loading = false;
                current = loaded;
                if (current == null)
                  r.message("Couldn’t open saved audio. Reconnect the recording.");
                else {
                  if (saved() >= 0) highlight(saved(), true);
                  if (!Catalog.audio(id)
                      && !current.complete()
                      && !busy()
                      && !r.prefs.getBoolean("pausedMatch:" + id, false))
                    PairService.start(r, null, "");
                }
                r.refresh();
              });
        });
  }

  void alice() {
    if (r.book.equals(ALICE)) {
      options();
      return;
    }
    File f = new File(r.getFilesDir(), ALICE);
    if (!f.isFile())
      try {
        File pending = new File(r.getFilesDir(), ALICE + ".tmp");
        Recording.copy(r.getAssets().open("alice.epub"), pending);
        if (!pending.renameTo(f)) throw new IOException();
      } catch (Exception e) {
        r.message("Couldn’t open Alice.");
        return;
      }
    r.load(ALICE, null);
  }

  boolean busy() {
    return PairService.forBook(r.book) != null;
  }

  boolean paired() {
    return current != null || busy() || loading || r.prefs.contains("paired:" + r.book);
  }

  RecordingService service() {
    RecordingService s = RecordingService.live;
    return s != null && current != null && s.audio == current ? s : null;
  }

  int saved() {
    return r.prefs.getInt(r.book + "audioTime", -1);
  }

  int time() {
    return service() == null ? Math.max(0, saved()) : service().time;
  }

  void reset() {
    if (service() != null) service().close();
    last = null;
    r.prefs.edit().remove(r.book + "audioTime").apply();
  }

  void stop() {
    if (service() != null) service().close();
    last = null;
  }

  static String clock(int ms) {
    int n = ms / 1000;
    return String.format(
        Locale.ROOT, n >= 3600 ? "%d:%02d:%02d" : "%2$d:%3$02d", n / 3600, n / 60 % 60, n % 60);
  }

  void chrome() {
    if (r.solo != null) r.solo.update();
    String state =
        current == null
            ? busy() ? PairService.forBook(r.book).progress : "Opening audio…"
            : current.state();
    r.voice.setText("Audiobook ▾");
    r.voice.setContentDescription("Audiobook controls, " + state);
    r.status.setText(
        current != null && (r.running || !busy())
            ? clock(time()) + " · " + r.percent() + "%"
            : state);
    if (firstPassage != null && current != null)
      firstPassage.setVisibility(current.first() < 0 ? View.GONE : View.VISIBLE);
    if (transport != null) transport.setText(r.running ? "Pause" : "Play");
    if (detail != null && current != null && !dragging) {
      updateDetail(state, time());
      bar.setProgress(time());
    }
  }

  private void updateDetail(String state, int ms) {
    String value = clock(ms) + " / " + clock(current.duration);
    String line = state + "   ·   " + value;
    int available = sheet.panel.getWidth();
    if (available == 0) available = sheet.getWindow().getAttributes().width;
    available -= sheet.panel.getPaddingLeft() + sheet.panel.getPaddingRight();
    detail.setText(detail.getPaint().measureText(line) > available ? state + "\n" + value : line);
  }

  void play() {
    if (current == null) {
      r.message("Opening the recording…");
      return;
    }
    int at = saved();
    if (at < 0 && r.solo != null) at = 0;
    if (at < 0) {
      r.list.startAtVisibleLine();
      at = current.seek(r.pos, r.offset);
      if (at < 0) at = 0;
    }
    playAt(at >= current.duration - 1 ? 0 : at);
  }

  void playAt(int at) {
    if (current == null) return;
    last = null;
    RecordingService.play(r, current, at);
  }

  boolean tap(TextView t, int paragraph, float x, float y, boolean force) {
    if (current == null || (!force && (!r.running || r.hidden))) return false;
    Pages.Paragraph p = r.pages.paragraphs.get(paragraph);
    if (p.suppliedTitle
        || p.contents
        || y < t.getPaddingTop()
        || y >= t.getHeight() - t.getPaddingBottom()) return false;
    int ch = t.getOffsetForPosition(x, y);
    if (ch < 0 || ch >= p.text.length()) return false;
    int row = r.pages.passage(paragraph, ch);
    int ms = current.seekWord(row, ch - r.pages.offset.get(row));
    if (ms < 0) {
      r.message(
          current.complete()
              ? "No recording matched this passage."
              : "This passage hasn’t been matched yet.");
      return true;
    }
    playAt(ms);
    return true;
  }

  private boolean framePending;
  private final Choreographer.FrameCallback animator = this::frame;

  private void nextFrame() {
    if (framePending) return;
    framePending = true;
    Choreographer.getInstance().postFrameCallback(animator);
  }

  private void frame(long nanos) {
    framePending = false;
    RecordingService live = service();
    if (visible.get() != this || live == null || !live.advancing() || r.opening || r.shelf != null)
      return;
    double position = live.positionAt(nanos);
    highlight((int) position, false);
    r.list.light.frame(position);
    nextFrame();
  }

  static void sync(RecordingService s, boolean force) {
    Audiobooks a = visible.get();
    if (a == null || s.audio == null || a.current != s.audio || a.r.opening) return;
    Reader r = a.r;
    boolean flip = r.running != s.playing;
    r.running = s.playing;
    if (flip || force) {
      if (r.running) r.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
      else r.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    if (force || flip) a.highlight(s.time, true);
    if (r.solo == null && s.advancing() && r.shelf == null) a.nextFrame();
    if (flip || force) r.refresh();
    if (a.second != s.time / 1000) {
      a.second = s.time / 1000;
      a.chrome();
    }
  }

  private void highlight(int time, boolean force) {
    if (current == null || r.solo != null) return;
    Alignment.Word w = current.word(time);
    if (!force && w == last) return;
    last = w;
    r.list.light.set(current, time, w);
    if (w == null) {
      r.rangeEnd = 0;
      return;
    }
    boolean moved = r.pos != w.row;
    r.pos = w.row;
    r.offset = w.start;
    r.rangeEnd = w.end;
    if (moved || force) {
      r.save();
    }
    if (!r.list.visibleWord()) {
      r.list.jump(w.row);
      return;
    }
    r.list.track(w.start);
  }

  void pick() {
    new Imports(r).attach(r.book);
  }

  void options() {
    if (!paired()) {
      pick();
      return;
    }
    Settings s = Settings.audiobook(r, "Audiobook");
    sheet = s;
    s.setOnDismissListener(
        d -> {
          if (sheet == s) {
            sheet = null;
            detail = firstPassage = transport = null;
            bar = null;
            dragging = false;
          }
        });
    if (current == null) s.label(busy() ? PairService.forBook(r.book).progress : "Opening audio…");
    else {
      TextView recording = s.label(current.label);
      recording.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
      detail = r.ui.text("", 14, r.ui.ink, Style.medium);
      detail.setFontFeatureSettings("tnum");
      detail.setLineSpacing(r.dp(3), 1f);
      s.panel.addView(detail, -1, -2);
      bar = new SeekBar(r);
      bar.setThumbTintList(android.content.res.ColorStateList.valueOf(r.ui.accent));
      bar.setProgressTintList(android.content.res.ColorStateList.valueOf(r.ui.accent));
      bar.setMax(current.duration);
      bar.setContentDescription("Audiobook position");
      s.panel.addView(bar, -1, r.dp(48));
      bar.setOnSeekBarChangeListener(
          new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar b) {
              dragging = true;
            }

            public void onProgressChanged(SeekBar b, int ms, boolean user) {
              if (user) {
                updateDetail(current.state(), ms);
                if (!dragging) playAt(ms);
              }
            }

            public void onStopTrackingTouch(SeekBar b) {
              dragging = false;
              playAt(b.getProgress());
            }
          });
      AudioActions actions = new AudioActions(r, true);
      s.add(actions);
      for (int delta : new int[] {-15000, 0, 15000}) {
        TextView t =
            r.ui.pill(
                delta == 0 ? (r.running ? "Pause" : "Play") : delta < 0 ? "−15 s" : "+15 s",
                null,
                delta == 0,
                () -> {
                  if (delta == 0) {
                    s.dismiss();
                    r.play.performClick();
                  } else {
                    s.dismiss();
                    playAt(Math.max(0, Math.min(current.duration - 1, time() + delta)));
                  }
                });
        if (delta == 0) transport = t;
        else t.setContentDescription(delta < 0 ? "Back 15 seconds" : "Forward 15 seconds");
        actions.button(t);
      }
      s.label("Playback speed");
      float[] speeds = {.8f, 1f, 1.2f, 1.5f, 2f};
      int selected = 1;
      for (int i = 0; i < speeds.length; i++)
        if (speeds[i] == r.prefs.getFloat("recordingSpeed", 1f)) selected = i;
      AudioActions.speeds(
          s,
          new String[] {"0.8×", "1×", "1.2×", "1.5×", "2×"},
          selected,
          i -> {
            r.prefs.edit().putFloat("recordingSpeed", speeds[i]).apply();
            if (service() != null) service().resumePlayer();
          });
      if (r.solo == null) {
        s.label("Tap a word while listening to jump there. Hold a word when paused.");
        s.add(
            firstPassage =
                r.ui.pill(
                    "First matched passage",
                    null,
                    false,
                    () -> {
                      s.dismiss();
                      playAt(current.first());
                    }));
      }
      chrome();
    }
    if (r.solo == null && (busy() || current != null && !current.complete()))
      s.add(
          r.ui.pill(
              busy() ? "Pause matching" : "Continue matching",
              null,
              false,
              () -> {
                s.dismiss();
                if (busy()) PairService.pause(r);
                else PairService.start(r, null, "");
              }));
    if (!loading) s.item("Book details", "book", () -> new Catalog(r).details(r.book));
    s.show();
  }
}
