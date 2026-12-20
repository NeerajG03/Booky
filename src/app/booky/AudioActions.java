package app.booky;

import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.TextView;

/** Equal-size transport and speed buttons, measured against the actual sheet width. */
final class AudioActions extends ViewGroup {
  private final int gap, minimum;
  private final boolean transport;
  private int columns, height;

  AudioActions(Reader reader, boolean transport) {
    super(reader);
    this.transport = transport;
    gap = reader.dp(transport ? 10 : 8);
    minimum = reader.dp(48);
  }

  void button(TextView button) {
    button.setMinHeight(minimum);
    int pad = transport ? gap : gap * 3 / 4;
    button.setPadding(pad, gap, pad, gap);
    addView(button);
  }

  static void speeds(Settings s, String[] labels, int selected, Reader.Pick choose) {
    AudioActions grid = new AudioActions(s.r, false);
    for (int i = 0; i < labels.length; i++) {
      int index = i;
      TextView button =
          s.ui.pill(
              labels[i],
              null,
              false,
              () -> {
                choose.pick(index);
                grid.select(s.ui, index);
              });
      button.setContentDescription(labels[i].replace("×", " times speed"));
      grid.button(button);
    }
    grid.select(s.ui, selected);
    s.panel.addView(grid, -1, -2);
  }

  private void select(Style ui, int index) {
    for (int i = 0; i < getChildCount(); i++) {
      TextView button = (TextView) getChildAt(i);
      boolean active = i == index;
      button.setSelected(active);
      button.setTextColor(active ? ui.foreground() : ui.ink);
      ((RippleDrawable) button.getBackground())
          .getDrawable(0)
          .setTint(active ? ui.primary() : ui.panel);
    }
  }

  @Override
  protected void onMeasure(int widthSpec, int heightSpec) {
    int width = MeasureSpec.getSize(widthSpec), count = getChildCount();
    int natural = minimum;
    int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
    for (int i = 0; i < count; i++) {
      TextView button = (TextView) getChildAt(i);
      button.measure(free, free);
      natural = Math.max(natural, button.getMeasuredWidth());
      // Reserve the longer playback state even while paused.
      if (transport && count == 3 && i == 1)
        natural =
            Math.max(natural, (int) Math.ceil(button.getPaint().measureText("Pause")) + 2 * gap);
    }
    int fit = Math.max(1, (width + gap) / (natural + gap));
    int rows = (count + fit - 1) / fit;
    columns = (count + rows - 1) / rows;
    height = minimum;
    for (int i = 0; i < count; i++) {
      View child = getChildAt(i);
      child.measure(MeasureSpec.makeMeasureSpec(cellWidth(i, width), MeasureSpec.EXACTLY), free);
      height = Math.max(height, child.getMeasuredHeight());
    }
    for (int i = 0; i < count; i++) {
      View child = getChildAt(i);
      child.measure(
          MeasureSpec.makeMeasureSpec(child.getMeasuredWidth(), MeasureSpec.EXACTLY),
          MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }
    setMeasuredDimension(width, rows * height + (rows - 1) * gap);
  }

  private boolean stacked() {
    return transport && getChildCount() == 3 && columns == 2;
  }

  private int cellWidth(int i, int width) {
    int cells =
        stacked() ? (i == 1 ? 1 : 2) : Math.min(columns, getChildCount() - i / columns * columns);
    return Math.max(0, (width + gap) / cells - gap);
  }

  @Override
  protected void onLayout(boolean changed, int l, int t, int r, int b) {
    for (int i = 0; i < getChildCount(); i++) {
      View child = getChildAt(i);
      int row = stacked() ? (i == 1 ? 0 : 1) : i / columns;
      int col = stacked() ? (i == 2 ? 1 : 0) : i % columns;
      int width = child.getMeasuredWidth(), left = col * (width + gap), top = row * (height + gap);
      if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) left = getWidth() - left - width;
      child.layout(left, top, left + width, top + height);
    }
  }
}
