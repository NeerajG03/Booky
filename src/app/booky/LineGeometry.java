package app.booky;

import android.graphics.*;
import android.text.Layout;
import java.util.Arrays;

/**
 * Measure the same shaped text runs Android draws, including the actual justification and paragraph
 * indent. Cursor positions can disagree with glyphs on justified lines.
 */
final class LineGeometry extends Canvas {
  private Layout layout;
  private CharSequence source;
  private int line = -1, first, last, width;
  private float[] x = new float[0];

  LineGeometry() {
    super(Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8));
  }

  void measure(Layout l, int n) {
    if (layout == l && source == l.getText() && width == l.getWidth() && line == n) return;
    layout = l;
    source = l.getText();
    line = n;
    width = l.getWidth();
    first = l.getLineStart(n);
    last = l.getLineEnd(n);
    if (x.length < last - first + 1) x = new float[last - first + 1];
    Arrays.fill(x, Float.NaN);
    int top = l.getLineTop(n), bottom = l.getLineBottom(n);
    save();
    try {
      scale(1f / Math.max(1, width), 1f / Math.max(1, bottom - top));
      translate(0, -top);
      l.draw(this);
    } finally {
      restore();
    }
  }

  float horizontal(int offset) {
    float value=at(offset,Float.NaN);
    return Float.isNaN(value)?layout.getPrimaryHorizontal(offset):value;
  }
  float at(int offset, float fallback) {
    int i = offset - first;
    if (i < 0 || i > last - first || Float.isNaN(x[i])) return fallback;
    return x[i];
  }

  private void capture(
      CharSequence text,
      int start,
      int end,
      int cs,
      int ce,
      float origin,
      float y,
      boolean rtl,
      Paint p) {
    if (rtl
        || y < layout.getLineTop(line)
        || y > layout.getLineBottom(line)
        || start < first
        || end > last) return;
    for (int i = start; i <= end; i++) {
      if (i > start
          && i < end
          && !Character.isWhitespace(text.charAt(i))
          && !Character.isWhitespace(text.charAt(i - 1))) continue;
      x[i - first] = origin + p.getRunAdvance(text, start, end, cs, ce, false, i);
    }
  }

  @Override
  public void drawTextRun(
      CharSequence s, int start, int end, int cs, int ce, float x, float y, boolean rtl, Paint p) {
    capture(s, start, end, cs, ce, x, y, rtl, p);
  }

  @Override
  public void drawText(CharSequence s, int start, int end, float x, float y, Paint p) {
    capture(s, start, end, start, end, x, y, false, p);
  }

  @Override
  public void drawText(String s, int start, int end, float x, float y, Paint p) {
    capture(s, start, end, start, end, x, y, false, p);
  }

  @Override
  public void drawTextRun(
      char[] s, int start, int count, int cs, int cc, float origin, float y, boolean rtl, Paint p) {
    if (rtl
        || y < layout.getLineTop(line)
        || y > layout.getLineBottom(line)
        || start + count > last - first) return;
    for (int i = start; i <= start + count; i++) {
      if (i > start
          && i < start + count
          && !Character.isWhitespace(s[i])
          && !Character.isWhitespace(s[i - 1])) continue;
      x[i] = origin + p.getRunAdvance(s, start, start + count, cs, cs + cc, false, i);
    }
  }
}
