package app.booky;

import android.graphics.*;
import android.text.Layout;
import android.widget.TextView;
import java.util.List;

/** A moving wash drawn underneath the shaped glyphs, independently of text measurement. */
final class WordLight extends android.view.View {
  private final Reader r;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Matrix transform = new Matrix();
  private final Shader day = wash(0xfff6ad22), night = wash(0xff865a16);
  private final Alignment.Word[] words = new Alignment.Word[3];
  private final RectF[] boxes = {new RectF(), new RectF(), new RectF()};
  private int base;
  private double stamp;
  private final int[] starts = new int[3], ends = new int[3];
  private final LineGeometry[] lines = {new LineGeometry(), new LineGeometry(), new LineGeometry()};

  private static boolean punctuation(char ch) {
    return ".,;:!?…‘’“”'\"()[]".indexOf(ch) >= 0;
  }

  WordLight(Reader reader) {
    super(reader);
    r = reader;
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  private static Shader wash(int color) {
    int clear = color & 0xffffff, side = clear | 0x50000000;
    return new LinearGradient(
        0,
        0,
        1,
        0,
        new int[] {clear, side, color, color, side, clear},
        new float[] {0, .085f, .23f, .77f, .915f, 1},
        Shader.TileMode.CLAMP);
  }

  void frame(double position) {
    stamp = position;
    if (words[1] != null) invalidate();
  }

  @Override
  protected void onDraw(Canvas c) {
    if (words[1] == null || r.audio.current == null || r.rangeEnd == 0 || r.pos != words[1].row)
      return;
    int first = r.list.getFirstVisiblePosition(), previous = -1;
    int[] edge = r.paged ? r.list.boundary() : null;
    c.save();
    c.clipRect(
        0,
        r.list.getPaddingTop(),
        getWidth(),
        edge == null ? getHeight() - r.list.getPaddingBottom() : edge[2]);
    for (Alignment.Word w : words) {
      if (w == null || w.row >= r.pages.page.size()) continue;
      int page = r.pages.page.get(w.row);
      if (page == previous) continue;
      previous = page;
      TextView view = (TextView) r.list.getChildAt(page - first);
      if (view == null) continue;
      c.save();
      c.translate(view.getLeft(), view.getTop());
      draw(c, view, page);
      c.restore();
    }
    c.restore();
  }

  void set(Recording audio, int ms, Alignment.Word word) {
    invalidate();
    words[0] = words[2] = null;
    words[1] = word;
    if (word == null) return;
    int part = audio.part(ms);
    base = audio.starts[part];
    stamp = ms;
    List<Alignment.Word> all = audio.maps[part].words;
    int lo = 0, hi = all.size();
    while (lo < hi) {
      int mid = (lo + hi) >>> 1;
      if (all.get(mid).startMs < word.startMs) lo = mid + 1;
      else hi = mid;
    }
    if (lo > 0 && near(all.get(lo - 1), word)) words[0] = all.get(lo - 1);
    if (lo + 1 < all.size() && near(word, all.get(lo + 1))) words[2] = all.get(lo + 1);
    for (int i = 0; i < 3; i++) {
      Alignment.Word item = words[i];
      if (item == null) continue;
      int page = r.pages.page.get(item.row);
      String text = r.pages.paragraphs.get(page).text;
      int start = r.pages.offset.get(item.row) + item.start;
      int end = start + item.end - item.start;
      while (start > 0 && punctuation(text.charAt(start - 1))) start--;
      while (end < text.length() && punctuation(text.charAt(end))) end++;
      starts[i] = start;
      ends[i] = end;
    }
    invalidate();
  }

  private boolean near(Alignment.Word a, Alignment.Word b) {
    if (b.startMs > a.endMs || b.row < a.row || b.row > a.row + 1) return false;
    if (a.row == b.row) return punctuation(r.rows.get(a.row), a.end, b.start);
    return punctuation(r.rows.get(a.row), a.end, r.rows.get(a.row).length())
        && punctuation(r.rows.get(b.row), 0, b.start);
  }

  private static boolean punctuation(String text, int start, int end) {
    for (int i = start; i < end; i++) if (Character.isLetterOrDigit(text.charAt(i))) return false;
    return true;
  }

  // A word spanning a hyphenated line break is rendered in two local pieces.
  void draw(Canvas c, TextView view, int page) {
    Alignment.Word w = words[1];
    if (w == null || r.audio.current == null || r.rangeEnd == 0 || w.row != r.pos || page < 0)
      return;
    Layout layout = view.getLayout();
    if (layout == null) return;
    int first = Integer.MAX_VALUE, last = -1;
    for (Alignment.Word item : words) {
      if (item == null || item.row >= r.pages.page.size() || r.pages.page.get(item.row) != page)
        continue;
      int start = r.pages.offset.get(item.row) + item.start, end = start + item.end - item.start;
      if (end > view.length() || start >= end) continue;
      first = Math.min(first, layout.getLineForOffset(start));
      last = Math.max(last, layout.getLineForOffset(end - 1));
    }
    if (last < 0) return;
    int duration = Math.max(1, w.endMs - w.startMs);
    float phase =
        WordMotion.phase(
            stamp - base - w.startMs,
            duration(words[0], duration),
            duration,
            duration(words[2], duration));
    float em = view.getTextSize();
    c.save();
    c.translate(view.getTotalPaddingLeft(), view.getTotalPaddingTop());
    for (int line = first; line <= last; line++) {
      LineGeometry geometry = lines[line % lines.length];
      geometry.measure(layout, line);
      float baseline = layout.getLineBaseline(line);
      float top = baseline + view.getPaint().ascent() - .04f * em;
      float bottom = baseline + view.getPaint().descent() + .03f * em;
      for (int i = 0; i < 3; i++) {
        RectF box = boxes[i];
        box.setEmpty();
        Alignment.Word item = words[i];
        if (item == null || r.pages.page.get(item.row) != page) continue;
        int start = starts[i], end = ends[i];
        if (start >= layout.getLineEnd(line)
            || end <= layout.getLineStart(line)
            || end > view.length()) continue;
        int lo = Math.max(start, layout.getLineStart(line));
        float left =
            start < layout.getLineStart(line)
                ? layout.getLineLeft(line)
                : geometry.horizontal(start);
        float right =
            end >= layout.getLineEnd(line) ? layout.getLineRight(line) : geometry.horizontal(end);
        float y = lo == 0 ? Math.min(top, layout.getLineTop(line)) : top;
        box.set(Math.min(left, right) - em * .115f, y, Math.max(left, right) + em * .115f, bottom);
      }
      // Do not bridge a real gap. Let the field settle into blank paper at its edge.
      double elapsed = stamp - base - w.startMs;
      float fade = Math.min(60f, duration * .28f);
      float opacity =
          r.running
              ? Math.max(
                  0f,
                  Math.min(
                      1f,
                      Math.min(
                          words[0] == null ? (float) elapsed / fade : 1f,
                          words[2] == null ? (float) (duration - elapsed) / fade : 1f)))
              : 1f;
      ribbon(c, phase, em, opacity);
    }
    c.restore();
  }

  private static int duration(Alignment.Word w, int fallback) {
    return w == null ? fallback : Math.max(1, w.endMs - w.startMs);
  }

  // Quadratic B-spline weights agree in value and slope where adjacent words meet.
  // The foreground travels; each glyph retains a stable field underneath.
  private void ribbon(Canvas c, float phase, float em, float opacity) {
    float a = WordMotion.previous(phase), b = WordMotion.center(phase), d = WordMotion.next(phase);
    a *= opacity;
    b *= opacity;
    d *= opacity;
    field(c, boxes[0], em, a);
    field(c, boxes[1], em, b);
    field(c, boxes[2], em, d);
    float mass = 0, left = 0, right = 0;
    RectF line = null;
    for (int i = 0; i < 3; i++) {
      RectF box = boxes[i];
      if (box.isEmpty()) continue;
      float weight = i == 0 ? a : i == 1 ? b : d;
      left += box.left * weight;
      right += box.right * weight;
      mass += weight;
      line = box;
    }
    if (mass < .002f) return;
    // At a wrap, normalize each line's local center and crossfade in place.
    band(c, left / mass, right / mass, line, em, .79f * mass, .33f);
  }

  private void field(Canvas c, RectF rect, float em, float alpha) {
    if (rect.isEmpty() || alpha < .006f) return;
    paint.setShader(null);
    paint.setColor(r.dark ? 0xff845812 : 0xffffc55b);
    paint.setAlpha(Math.round(255 * alpha));
    c.drawRoundRect(rect, em * .21f, em * .21f, paint);
  }

  private void band(
      Canvas c, float left, float right, RectF box, float em, float strength, float bleed) {
    if (strength < .005f || right <= left) return;
    float edge = (right - left) * .17f + em * bleed;
    left -= edge;
    right += edge;
    float radius = em * .43f;
    Shader shader = r.dark ? night : day;
    transform.setScale(right - left, 1);
    transform.postTranslate(left, 0);
    shader.setLocalMatrix(transform);
    paint.setShader(shader);
    paint.setAlpha(Math.round(strength * 255));
    c.drawRoundRect(left, box.top, right, box.bottom, radius, radius, paint);
  }
}
