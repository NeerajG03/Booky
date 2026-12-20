package app.booky;

import android.graphics.*;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.regex.*;

final class ReadingView extends ListView {
  final Reader r;
  final WordLight light;
  boolean manual;
  private long scrollingUntil;
  private float downX, downY;
  private boolean held;
  private final Runnable hold =
      () -> {
        int i = pointToPosition((int) downX, (int) downY) - getFirstVisiblePosition();
        TextView t = (TextView) getChildAt(i);
        if (t != null) {
          held = true;
          t.performLongClick();
        }
      };
  private final ArrayDeque<int[]> history = new ArrayDeque<>();

  private final BaseAdapter adapter =
      new BaseAdapter() {
        public int getCount() {
          return r.pages.paragraphs.size();
        }

        public Pages.Paragraph getItem(int i) {
          return r.pages.paragraphs.get(i);
        }

        public long getItemId(int i) {
          return i;
        }

        public View getView(int i, View old, ViewGroup group) {
          TextView t = old == null ? new TextView(r) : (TextView) old;

          Pages.Paragraph p = getItem(i);
          boolean heading = p.level > 0;
          boolean major = p.level == 1 || p.level == 2;
          t.setIncludeFontPadding(false);
          t.setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY);
          t.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL);
          t.setGravity(heading ? Gravity.CENTER_HORIZONTAL : Gravity.START);
          t.setTypeface(
              heading
                  ? (major ? r.ui.display : r.ui.italic)
                  : r.font == 1
                      ? Typeface.SANS_SERIF
                      : r.font == 2 ? Typeface.SERIF : r.ui.garamond);
          t.setTextSize(
              r.size
                  + (p.level == 1
                      ? 10
                      : p.level == 2
                          ? 7
                          : p.level == 3
                              ? 2
                              : heading ? -2 : p.contents ? 0 : r.font == 0 ? 3 : 0));
          boolean prose = !heading && !p.contents;
          // Justifying very short lines can leave several words' worth of space between words.
          int measure = group.getWidth() - getPaddingLeft() - getPaddingRight() - r.dp(16);
          t.setJustificationMode(
              prose && measure >= t.getTextSize() * 13
                  ? Layout.JUSTIFICATION_MODE_INTER_WORD
                  : Layout.JUSTIFICATION_MODE_NONE);
          t.setLetterSpacing(
              !prose ? 0 : r.letterSpacing == 0 ? -.025f : r.letterSpacing == 2 ? .055f : 0);
          float normal = r.font == 0 ? 1.14f : 1.24f;
          float extra = !prose ? 0 : r.lineSpacing == 0 ? -.12f : r.lineSpacing == 2 ? .26f : 0;
          t.setLineSpacing(0, heading ? 1.22f : normal + extra);
          int leading =
              Math.round(t.getPaint().getFontSpacing() * (t.getLineSpacingMultiplier() - 1));
          t.setPadding(
              r.dp(8),
              r.dp(major ? 36 : heading ? 20 : p.contents ? 12 : 0),
              r.dp(8),
              heading ? r.dp(major ? 24 : 12) : p.contents ? r.dp(12) : leading + r.dp(2));
          t.setTextColor(r.ink);
          paint(t, i);
          t.setOnTouchListener(
              (v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN)
                  t.setTag(new float[] {e.getX(), e.getY()});
                return false;
              });
          t.setOnLongClickListener(
              v -> {
                float[] xy = (float[]) t.getTag();
                int at = xy == null ? 0 : t.getOffsetForPosition(xy[0], xy[1]);
                if (xy != null && r.audio.tap(t, i, xy[0], xy[1], true)) return true;
                r.listening.choose(i, p.suppliedTitle ? 0 : at);
                return true;
              });
          t.setOnClickListener(
              v -> {
                float[] xy = (float[]) t.getTag();
                if (xy != null && follow(t, xy[0], xy[1])) return;
                if (xy != null && r.audio.tap(t, i, xy[0], xy[1], false)) return;
                if (getItem(i).contents) followFirst(t);
                else r.toggle();
              });
          return t;
        }
      };

  ReadingView(Reader reader) {
    super(reader);
    r = reader;
    light = new WordLight(reader);
    setClipChildren(false);
    setDivider(null);
    setSelector(new android.graphics.drawable.ColorDrawable(0));
    int width = r.getResources().getConfiguration().screenWidthDp;
    int margin = r.dp(Math.max(width < 370 ? 18 : 26, (width - 620) / 2));
    setPadding(margin - r.dp(8), r.dp(12), margin - r.dp(8), r.dp(18));
    setAdapter(adapter);
    setOnScrollListener(
        new OnScrollListener() {
          public void onScroll(AbsListView l, int a, int b, int c) {
            if (r.audio.current != null) light.invalidate();
          }

          public void onScrollStateChanged(AbsListView l, int state) {
            if (state == SCROLL_STATE_TOUCH_SCROLL) manual = true;
            if (state == 0) {
              if (manual && !r.running && !r.opening) remember(true);
              manual = false;
            }
          }
        });
  }

  void paint(TextView t, int index) {
    Pages.Paragraph p = r.pages.paragraphs.get(index);
    SpannableStringBuilder s = new SpannableStringBuilder(p.text);
    Matcher number = Reader.chapter.matcher(p.text);
    if (p.level > 0 && number.find()) {
      int split = number.end() - 1;
      s.replace(split, split + 1, "\n");
      s.setSpan(new RelativeSizeSpan(.46f), 0, split, 33);
      s.setSpan(new ForegroundColorSpan(r.ui.terracotta), 0, split, 33);
      s.setSpan(new TypefaceSpan("sans-serif-medium"), 0, split, 33);
      s.setSpan(
          new MetricAffectingSpan() {
            public void updateMeasureState(TextPaint p) {
              p.setLetterSpacing(.17f);
            }

            public void updateDrawState(TextPaint p) {
              updateMeasureState(p);
            }
          },
          0,
          split,
          33);
    }
    if (p.level == 0
        && !p.contents
        && index > 0
        && r.pages.paragraphs.get(index - 1).level > 0
        && Character.isUpperCase(s.charAt(0))) {
      s.setSpan(new RelativeSizeSpan(1.52f), 0, 1, 33);
      s.setSpan(new ForegroundColorSpan(r.ui.terracotta), 0, 1, 33);
    }
    if (p.level == 0 && !p.contents && index > 0 && r.pages.paragraphs.get(index - 1).level == 0)
      s.setSpan(
          new LeadingMarginSpan.Standard(Math.round(t.getTextSize() * 1.14f), 0),
          0,
          s.length(),
          33);
    for (Pages.Run run : p.runs) {
      int a = run.start, b = run.end;
      switch (run.tag) {
        case "br":
          s.replace(a, b, "\n");
          break;
        case "i":
        case "em":
          s.setSpan(new StyleSpan(Typeface.ITALIC), a, b, 33);
          break;
        case "b":
        case "strong":
          s.setSpan(new StyleSpan(Typeface.BOLD), a, b, 33);
          break;
        case "sup":
        case "sub":
          s.setSpan(run.tag.equals("sup") ? new SuperscriptSpan() : new SubscriptSpan(), a, b, 33);
          s.setSpan(new RelativeSizeSpan(.74f), a, b, 33);
          break;
        case "a":
          Integer row = r.pages.anchors.get(run.target);
          if (row == null || row >= r.rows.size()) break;
          if (p.contents) {
            a = 0;
            b = s.length();
          }
          s.setSpan(
              new ClickableSpan() {
                public void onClick(View v) {
                  r.stop();
                  r.jump(row);
                }

                public void updateDrawState(TextPaint paint) {
                  paint.setColor(r.teal);
                  paint.setUnderlineText(!p.contents);
                }
              },
              a,
              b,
              33);
          break;
      }
    }
    if (r.audio.current == null
        && (r.running || r.offset > 0 || r.player != null)
        && r.pos < r.rows.size()
        && r.pages.page.get(r.pos) == index) {
      int from = r.pages.offset.get(r.pos), end = from + r.rows.get(r.pos).length();
      s.setSpan(new BackgroundColorSpan(Style.blend(r.paper, r.teal, .15f)), from, end, 33);
      if (r.rangeEnd > r.offset && from + r.rangeEnd <= end)
        s.setSpan(
            new BackgroundColorSpan(r.dark ? 0xff895b11 : 0xffffe09a),
            from + r.offset,
            from + r.rangeEnd,
            33);
    }
    t.setText(s, TextView.BufferType.SPANNABLE);
  }

  private boolean follow(TextView t, float x, float y) {
    int at = t.getOffsetForPosition(x, y);
    if (at < 0) return false;
    ClickableSpan[] links = ((Spanned) t.getText()).getSpans(at, at, ClickableSpan.class);
    if (links.length == 0) return false;
    links[0].onClick(t);
    return true;
  }

  private void followFirst(TextView t) {
    if (!follow(t, 0, t.getPaddingTop())) r.toggle();
  }

  void refresh() {
    light.invalidate();
    setVerticalScrollBarEnabled(!r.paged);
    adapter.notifyDataSetChanged();
  }

  private int[] first() {
    if (getChildCount() == 0) return null;
    TextView v = (TextView) getChildAt(0);
    Layout l = v.getLayout();
    if (l == null) return null;
    int y = getPaddingTop() - v.getTop() - v.getPaddingTop();
    int line = l.getLineForVertical(Math.max(0, y));
    return new int[] {getFirstVisiblePosition(), l.getLineStart(line), y - l.getLineTop(line)};
  }

  void startAtVisibleLine() {
    int[] current = first();
    if (current == null || current[0] >= adapter.getCount()) return;
    int row = r.pages.passage(current[0], current[1]);
    int at =
        r.pages.paragraphs.get(current[0]).suppliedTitle ? 0 : current[1] - r.pages.offset.get(row);
    String text = r.rows.get(row);
    while (at > 0 && at < text.length() && !Character.isWhitespace(text.charAt(at - 1))) at--;
    r.pos = row;
    r.offset = Math.max(0, Math.min(at, text.length() - 1));
  }

  void remember(boolean scrolling) {
    if (r.opening || r.running) return;
    int[] location = first();
    if (location != null && location[0] < adapter.getCount()) save(location, scrolling);
  }

  private void save(int[] location, boolean scrolling) {
    int row = r.pages.passage(location[0], location[1]);
    r.prefs
        .edit()
        .putInt(r.book + "anchor", row)
        .putInt(
            r.book + "character",
            r.pages.paragraphs.get(location[0]).suppliedTitle
                ? -1
                : location[1] - r.pages.offset.get(row))
        .putInt(r.book + "inset", location[2])
        .apply();
    if (scrolling && (row != r.pos || r.listening.saved || r.audio.saved() >= 0)) {
      if (r.player != null) r.stop();
      if (r.audio.paired()) r.audio.reset();
      r.listening.clear();
      r.pos = row;
      r.offset = r.rangeEnd = 0;
      r.save();
      r.refresh();
    }
  }

  void restore() {
    history.clear();
    int row = r.prefs.getInt(r.book + "anchor", -1);
    if (row < 0 || row >= r.rows.size()) {
      jump(r.pos);
      return;
    }
    int character = r.prefs.getInt(r.book + "character", 0);
    place(
        character < 0 ? r.pages.destination(row) : r.pages.page.get(row),
        character < 0 ? 0 : r.pages.offset.get(row) + character,
        r.prefs.getInt(r.book + "inset", 0));
  }

  void jump(int row) {
    history.clear();
    if (row >= r.pages.page.size()) return;
    int at = r.pages.offset.get(row) + (r.running || r.audio.current != null ? r.offset : 0);
    place(at == 0 ? r.pages.destination(row) : r.pages.page.get(row), at, 0);
  }

  private TextView measured(int i) {
    TextView v = (TextView) adapter.getView(i, null, this);
    v.measure(
        MeasureSpec.makeMeasureSpec(
            getWidth() - getPaddingLeft() - getPaddingRight(), MeasureSpec.EXACTLY),
        0);
    return v;
  }

  private void place(int index, int at, int inset) {
    if (index < 0 || index >= adapter.getCount()) return;
    if (at == 0 && inset == 0) {
      setSelectionFromTop(index, 0);
      return;
    }
    if (getWidth() == 0) {
      post(() -> place(index, at, inset));
      return;
    }
    TextView v = measured(index);
    Layout l = v.getLayout();
    int line = l.getLineForOffset(Math.min(at, v.length()));
    int y =
        line == 0 && r.paged ? 0 : v.getPaddingTop() + l.getLineTop(line) + (r.paged ? 0 : inset);
    setSelectionFromTop(index, -y);
  }

  boolean visibleWord() {
    int page = r.pages.page.get(r.pos);
    if (page < getFirstVisiblePosition() || page > getLastVisiblePosition()) return false;
    int[] edge = r.paged ? boundary() : null;
    return edge == null
        || page < edge[0]
        || page == edge[0] && r.pages.offset.get(r.pos) + r.offset < edge[1];
  }

  void track(int at) {
    int page = r.pages.page.get(r.pos);
    TextView t = (TextView) getChildAt(page - getFirstVisiblePosition());
    if (t == null || t.getLayout() == null) return;
    int ch = Math.min(t.length(), r.pages.offset.get(r.pos) + at);
    Layout l = t.getLayout();
    int y = t.getTop() + t.getPaddingTop() + l.getLineTop(l.getLineForOffset(ch));
    if (r.audio.current != null) {
      int bottom =
          y + l.getLineBottom(l.getLineForOffset(ch)) - l.getLineTop(l.getLineForOffset(ch));
      if (r.paged) {
        if (bottom > getHeight() - getPaddingBottom() || y < getPaddingTop() - 1 || !visibleWord())
          place(page, ch, 0);
      } else if (y < getPaddingTop() - 1 || bottom > getHeight() - r.dp(75)) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now >= scrollingUntil) {
          scrollingUntil = now + 285;
          smoothScrollBy(y - getHeight() / 3, 270);
        }
      }
      return;
    }
    if (y > getHeight() - r.dp(72) || y < getPaddingTop()) {
      if (r.paged) place(page, ch, 0);
      else scrollListBy(y - getHeight() / 3);
    }
    if (r.rangeEnd > 0) paint(t, page);
  }

  // Stop at the first line that does not fit. The next page starts with that line.
  int[] boundary() {
    int bottom = getHeight() - getPaddingBottom();
    for (int i = 1; i < getChildCount(); i++) {
      int index = getFirstVisiblePosition() + i;
      if (index >= adapter.getCount()) break;
      Pages.Paragraph p = r.pages.paragraphs.get(index);
      if (p.suppliedTitle || (p.level > 0 && p.level <= 2 && Reader.chapter.matcher(p.text).find()))
        return new int[] {index, 0, getChildAt(i).getTop()};
    }
    for (int i = getChildCount() - 1; i >= 0; i--) {
      TextView v = (TextView) getChildAt(i);
      Layout l = v.getLayout();
      if (l == null || v.getBottom() < bottom) break;
      int y = v.getTop() + v.getPaddingTop();
      int line = l.getLineForVertical(Math.max(0, bottom - y));
      if (y + l.getLineBottom(line) > bottom)
        return new int[] {
          getFirstVisiblePosition() + i, l.getLineStart(line), y + l.getLineTop(line)
        };
    }
    return null;
  }

  protected void dispatchDraw(Canvas c) {
    int[] edge = r.paged ? boundary() : null;
    c.save();
    if (edge != null) c.clipRect(0, 0, getWidth(), edge[2]);

    super.dispatchDraw(c);
    c.restore();
  }

  private void turn(boolean forward) {
    int[] cur = first();
    if (cur == null) return;
    int[] next;
    if (forward) {
      next = boundary();
      if (next == null) {
        int ix = getLastVisiblePosition() + 1;
        if (ix >= adapter.getCount()) return;
        next = new int[] {ix, 0, 0};
      }
      history.push(cur);
    } else if (!history.isEmpty()) next = history.pop();
    else {
      int ix = cur[0], remaining = getHeight() - getPaddingTop() - getPaddingBottom();
      TextView v = measured(ix);
      Layout l = v.getLayout();
      remaining -= cur[1] == 0 ? 0 : v.getPaddingTop() + l.getLineTop(l.getLineForOffset(cur[1]));
      while (ix > 0 && remaining > 0) {
        v = measured(--ix);
        remaining -= v.getMeasuredHeight();
      }
      l = v.getLayout();
      int line =
          remaining >= 0
              ? 0
              : l.getLineForVertical(Math.max(0, -remaining - v.getPaddingTop() - 1)) + 1;
      next = new int[] {ix, line >= l.getLineCount() ? 0 : l.getLineStart(line), 0};
    }
    if (r.running || r.player != null) r.stop();
    if (next[1] == 0) next[2] = -measured(next[0]).getPaddingTop();
    else next[2] = 0;
    save(next, true);
    place(next[0], next[1], next[2]);
  }

  public boolean dispatchTouchEvent(MotionEvent e) {
    if (!r.paged) return super.dispatchTouchEvent(e);
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      downX = e.getX();
      downY = e.getY();
      held = false;
      int ix = pointToPosition((int) downX, (int) downY) - getFirstVisiblePosition();
      View child = getChildAt(ix);
      if (child != null)
        child.setTag(new float[] {downX - child.getLeft(), downY - child.getTop()});
      postDelayed(hold, ViewConfiguration.getLongPressTimeout());
    }
    if (e.getActionMasked() == MotionEvent.ACTION_CANCEL
        || e.getActionMasked() == MotionEvent.ACTION_UP
        || Math.abs(e.getX() - downX) > r.dp(8)
        || Math.abs(e.getY() - downY) > r.dp(8)) removeCallbacks(hold);
    if (held) return true;
    if (e.getActionMasked() == MotionEvent.ACTION_UP) {
      float dx = e.getX() - downX, dy = e.getY() - downY;
      if (Math.max(Math.abs(dx), Math.abs(dy)) > r.dp(32))
        turn(Math.abs(dx) > Math.abs(dy) ? dx < 0 : dy < 0);
      else {
        int i = pointToPosition((int) downX, (int) downY) - getFirstVisiblePosition();
        TextView t = (TextView) getChildAt(i);
        int[] edge = boundary();
        if (edge != null && downY >= edge[2]) t = null;
        if (t != null && follow(t, downX - t.getLeft(), downY - t.getTop())) return true;
        if (t != null
            && r.audio.tap(
                t, i + getFirstVisiblePosition(), downX - t.getLeft(), downY - t.getTop(), false))
          return true;
        if (downX < getWidth() * .25f || downX > getWidth() * .75f) turn(downX > getWidth() / 2f);
        else r.toggle();
      }
    }
    return true;
  }
}
