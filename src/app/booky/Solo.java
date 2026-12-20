package app.booky;

import android.content.res.ColorStateList;
import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Standalone original recording. Uses the same session, timeline and speed as read-along. */
final class Solo extends ScrollView {
  final Reader r;
  final LinearLayout body;
  final SeekBar timeline;
  final Cover cover;
  final TextView title, author, time;
  boolean touch;

  Solo(Reader reader) {
    super(reader);
    r = reader;
    Style ui = r.ui;
    setFillViewport(true);
    setBackgroundColor(ui.surface);
    body = new LinearLayout(r);
    body.setOrientation(1);
    body.setGravity(Gravity.CENTER);
    body.setPadding(r.dp(26), r.dp(18), r.dp(26), r.dp(18));
    addView(body);
    cover = new Cover(r);
    int height =
        Math.min(
            328,
            Math.min(
                r.getResources().getConfiguration().screenHeightDp / 3,
                r.getResources().getConfiguration().screenWidthDp - 58));
    body.addView(cover, r.dp(height * 2 / 3), r.dp(height));
    title = ui.text("", 26, ui.ink, ui.display);
    title.setGravity(Gravity.CENTER);
    title.setPadding(0, r.dp(24), 0, r.dp(6));
    body.addView(title);
    author = ui.text("", 17, ui.muted, ui.italic);
    author.setGravity(Gravity.CENTER);
    body.addView(author);
    time = ui.text("", 15, ui.accent, Style.medium);
    time.setPadding(0, r.dp(18), 0, 0);
    time.setGravity(Gravity.CENTER);
    body.addView(time);
    timeline = new SeekBar(r);
    timeline.setEnabled(false);
    timeline.setContentDescription("Audiobook position");
    timeline.setProgressTintList(ColorStateList.valueOf(ui.accent));
    timeline.setThumbTintList(ColorStateList.valueOf(ui.accent));
    body.addView(timeline, -1, r.dp(56));
    timeline.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar b) {
            touch = true;
          }

          public void onStopTrackingTouch(SeekBar b) {
            touch = false;
            r.audio.playAt(b.getProgress());
          }

          public void onProgressChanged(SeekBar b, int ms, boolean user) {
            if (user) {
              time.setText(Audiobooks.clock(ms));
              if (!touch) r.audio.playAt(ms);
            }
          }
        });
    AudioActions actions = new AudioActions(r, true);
    for (int seconds : new int[] {-15, 15})
      actions.button(
          ui.pill(
              seconds < 0 ? "−15 s" : "+15 s",
              null,
              false,
              () -> {
                if (r.audio.current != null)
                  r.audio.playAt(
                      Math.max(
                          0,
                          Math.min(r.audio.current.duration - 1, r.audio.time() + seconds * 1000)));
              }));
    body.addView(actions, -1, -2);
    TextView add = ui.pill("Add EPUB", "book", false, () -> new Imports(r).attach(r.book));
    ui.action(add, 0, 24, () -> new Imports(r).attach(r.book));
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.topMargin = r.dp(10);
    body.addView(add, params);
    bind();
  }

  void bind() {
    title.setText(r.prefs.getString("title" + r.book, ""));
    cover.bind(r.book, author);
  }

  void update() {
    if (touch || r.audio.current == null) return;
    int ms = r.audio.time();
    int duration = r.audio.current.duration;
    timeline.setEnabled(true);
    timeline.setMax(duration);
    timeline.setProgress(ms);
    time.setText(Audiobooks.clock(ms) + "  /  " + Audiobooks.clock(duration));
  }
}
