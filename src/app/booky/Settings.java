package app.booky;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.*;

final class Settings extends Dialog {
  final Reader r;
  final LinearLayout panel;
  final Style ui;

  private int actionGap;

  static Settings audiobook(Reader r, String name) {
    Settings sheet = new Settings(r, name);
    sheet.actionGap = r.dp(10);
    int side = r.dp(r.getResources().getConfiguration().screenWidthDp < 370 ? 18 : 24);
    sheet.panel.setPadding(side, r.dp(16), side, r.dp(24));
    return sheet;
  }

  Settings(Reader reader, String name) {
    super(
        reader,
        reader.ui.night
            ? android.R.style.Theme_Material_Dialog
            : android.R.style.Theme_Material_Light_Dialog);
    r = reader;
    ui = r.ui;
    actionGap = r.dp(5);
    requestWindowFeature(Window.FEATURE_NO_TITLE);
    Window w = getWindow();
    w.setBackgroundDrawable(new ColorDrawable(0));
    w.setGravity(Gravity.BOTTOM);
    w.setDimAmount(.32f);
    ScrollView scroll = new ScrollView(r);
    panel = new LinearLayout(r);
    panel.setOrientation(LinearLayout.VERTICAL);
    panel.setBackground(ui.round(ui.surface, 30));
    int margin = r.dp(r.getResources().getConfiguration().screenWidthDp < 370 ? 12 : 22);
    panel.setPadding(margin, r.dp(12), margin, r.dp(18));
    scroll.addView(panel);
    setContentView(scroll);
    w.setLayout(Math.min(r.dp(540), r.dp(r.getResources().getConfiguration().screenWidthDp)), -2);
    LinearLayout head = row();
    TextView title = ui.text(name, 26, r.ui.ink, Typeface.SERIF);
    title.setMaxLines(1);
    title.setAutoSizeTextTypeUniformWithConfiguration(
        14, 26, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    head.addView(title, new LinearLayout.LayoutParams(0, r.dp(48), 1));
    title.setGravity(Gravity.CENTER_VERTICAL);
    title.setAccessibilityHeading(true);
    head.addView(ui.icon("close", "Close", false, this::dismiss));
  }

  LinearLayout row() {
    LinearLayout l = new LinearLayout(r);
    l.setGravity(Gravity.CENTER_VERTICAL);
    panel.addView(l, -1, -2);
    return l;
  }

  LinearLayout.LayoutParams weight() {
    return new LinearLayout.LayoutParams(0, -2, 1);
  }

  TextView label(String name) {
    TextView label = ui.text(name, 14, ui.muted, Style.medium);
    label.setPadding(0, r.dp(18), 0, r.dp(8));
    panel.addView(label);
    return label;
  }

  void item(String text, String icon, Runnable run) {
    item(text, icon, ui.ink, run);
  }

  void item(String text, String icon, int color, Runnable run) {
    TextView v = ui.text(text, 16, color, Style.medium);
    v.setPadding(r.dp(17), r.dp(14), r.dp(17), r.dp(14));
    v.setMinHeight(r.dp(56));
    v.setGravity(Gravity.CENTER_VERTICAL);
    if (icon != null) {
      v.setCompoundDrawablesRelativeWithIntrinsicBounds(
          ui.symbol(icon, color, 22), null, null, null);
      v.setCompoundDrawablePadding(r.dp(16));
    }
    ui.action(
        v,
        ui.panel,
        17,
        () -> {
          dismiss();
          run.run();
        });
    add(v);
  }

  void add(View v) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = actionGap;
    panel.addView(v, p);
  }

  EditText field(String title, String value) {
    label(title);
    EditText v = new EditText(getContext());
    v.setText(value);
    v.setSingleLine();
    v.setTextSize(17);
    v.setTextColor(ui.ink);
    v.setMinHeight(r.dp(56));
    v.setPadding(r.dp(14), r.dp(10), r.dp(14), r.dp(10));
    v.setContentDescription(title);
    v.setHint(title);
    v.setHintTextColor(ui.muted);
    GradientDrawable shape = ui.round(ui.panel, 16);
    v.setBackground(shape);
    v.setOnFocusChangeListener((a, f) -> shape.setStroke(f ? r.dp(2) : 0, ui.primary()));
    panel.addView(v, -1, -2);
    getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    return v;
  }

  void check(String text, boolean checked, java.util.function.Consumer<Boolean> change) {
    CheckBox v = new CheckBox(getContext());
    v.setText(text);
    v.setTextColor(ui.ink);
    v.setTextSize(16);
    v.setButtonTintList(android.content.res.ColorStateList.valueOf(ui.accent));
    v.setMinHeight(r.dp(50));
    v.setPadding(r.dp(10), r.dp(6), r.dp(10), r.dp(6));
    v.setChecked(checked);
    v.setOnCheckedChangeListener((b, c) -> change.accept(c));
    add(v);
  }

  void submit(String name, EditText last, Runnable save) {
    last.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    last.setOnEditorActionListener(
        (v, id, e) -> {
          if (id != 6) return false;
          save.run();
          return true;
        });
    add(ui.pill(name, null, true, save));
  }

  void focus(EditText input) {
    input.requestFocus();
    input.setSelection(input.length());
    input.post(
        () ->
            r.getSystemService(android.view.inputmethod.InputMethodManager.class)
                .showSoftInput(input, 0));
  }

  void choices(String[] names, int selected, Reader.Pick pick) {
    LinearLayout l = row();
    for (int i = 0; i < names.length; i++) {
      int index = i;
      TextView t = ui.text(names[i], 15, r.ui.ink, Style.medium);
      if (names[0].equals("Garamond")) {
        t.setTypeface(i == 0 ? ui.garamond : i == 1 ? Typeface.SANS_SERIF : Typeface.SERIF);
        t.setTextSize(i == 0 ? 18 : 15);
      }
      if (names[0].equals("White") && i < 3) {
        GradientDrawable dot = ui.round(new int[] {0xffffffff, 0xfff6e4bc, 0xff201b1a}[i], 12);
        dot.setSize(r.dp(16), r.dp(16));
        dot.setStroke(r.dp(1), 0x55888888);
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);
        t.setPadding(r.dp(9), 0, r.dp(4), 0);
      }
      t.setMaxLines(1);
      t.setAutoSizeTextTypeUniformWithConfiguration(
          11,
          names[0].equals("Garamond") && i == 0 ? 18 : 15,
          1,
          android.util.TypedValue.COMPLEX_UNIT_SP);
      t.setGravity(Gravity.CENTER);
      t.setMinHeight(r.dp(48));
      t.setSelected(i == selected);
      t.setTextColor(i == selected ? ui.foreground() : r.ui.ink);
      ui.action(
          t,
          i == selected ? ui.primary() : ui.panel,
          22,
          () -> {
            pick.pick(index);
            for (int j = 0; j < l.getChildCount(); j++) {
              TextView v = (TextView) l.getChildAt(j);
              v.setSelected(j == index);
              v.setTextColor(j == index ? ui.foreground() : r.ui.ink);
              ((RippleDrawable) v.getBackground())
                  .getDrawable(0)
                  .setTint(j == index ? ui.primary() : ui.panel);
            }
          });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, r.dp(48), 1);
      if (i > 0) lp.leftMargin = r.dp(6);
      l.addView(t, lp);
    }
  }

  static void reading(Reader r) {
    reading(r, 0);
  }

  private static void reading(Reader r, int initial) {
    Settings s = new Settings(r, "Reading");
    android.content.res.Configuration screen = r.getResources().getConfiguration();
    if (screen.screenHeightDp < 440 && screen.screenWidthDp >= 560) {
      s.getWindow().setGravity(Gravity.BOTTOM | Gravity.END);
      s.getWindow().setLayout(r.dp(360), -2);
    }
    LinearLayout head = (LinearLayout) s.panel.getChildAt(0);
    head.removeViewAt(0);
    LinearLayout tabs = s.row();
    s.panel.removeView(tabs);
    head.addView(tabs, 0, s.weight());
    String[] labels = {"Text", "Spacing", "Page"};
    for (int i = 0; i < labels.length; i++) {
      int index = i;
      TextView tab = s.ui.text(labels[i], 16, r.ui.ink, Style.medium);
      tab.setGravity(Gravity.CENTER);
      tab.setMaxLines(1);
      tab.setAutoSizeTextTypeUniformWithConfiguration(
          11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
      tab.setOnClickListener(
          v -> {
            for (int j = 0; j < tabs.getChildCount(); j++) {
              TextView item = (TextView) tabs.getChildAt(j);
              item.setSelected(j == index);
              item.setTextColor(j == index ? s.ui.primary() : s.ui.muted);
              item.setBackground(j == index ? s.ui.round(s.ui.tint(), 24) : null);
            }
            s.panel.removeViews(1, s.panel.getChildCount() - 1);
            if (index == 0) textControls(s);
            else if (index == 1) spacingControls(s);
            else pageControls(s);
          });
      tabs.addView(tab, new LinearLayout.LayoutParams(0, r.dp(48), 1));
    }
    tabs.getChildAt(initial).performClick();
    s.show();
  }

  private static void textControls(Settings s) {
    Reader r = s.r;
    s.label("Text size");
    LinearLayout size = s.row();
    TextView value = s.ui.text("" + r.size, 19, r.ui.ink, Style.medium);
    value.setGravity(Gravity.CENTER);
    for (int change : new int[] {-1, 1}) {
      TextView button =
          s.ui.pill(
              change < 0 ? "A −" : "A +",
              null,
              false,
              () -> {
                r.remember();
                r.size = Math.max(15, Math.min(36, r.size + change));
                value.setText("" + r.size);
                s.updateText("size", r.size);
              });
      button.setTextSize(change < 0 ? 17 : 23);
      button.setContentDescription(change < 0 ? "Smaller text" : "Larger text");
      size.addView(button, s.weight());
      if (change < 0) size.addView(value, r.dp(68), -2);
    }
    s.label("Typeface");
    s.choices(
        new String[] {"Garamond", "Sans", "Serif"},
        r.font,
        i -> {
          r.remember();
          r.font = i;
          s.updateText("font", i);
        });
  }

  private static void spacingControls(Settings s) {
    Reader r = s.r;
    s.label("Letter spacing");
    s.choices(
        new String[] {"Tight", "Normal", "Wide"},
        r.letterSpacing,
        i -> {
          r.remember();
          r.letterSpacing = i;
          s.updateText("letterSpacing", i);
        });
    s.label("Line spacing");
    s.choices(
        new String[] {"Close", "Normal", "Loose"},
        r.lineSpacing,
        i -> {
          r.remember();
          r.lineSpacing = i;
          s.updateText("lineSpacing", i);
        });
  }

  private static void pageControls(Settings s) {
    Reader r = s.r;
    s.label("Page color");
    s.choices(
        new String[] {"White", "Paper", "Night", "Auto"},
        r.theme,
        i -> {
          if (i == r.theme) return;
          r.remember();
          r.theme = i;
          r.colors();
          s.updateText("theme", i);
          s.dismiss();
          reading(r, 2);
        });
    s.label("Layout");
    s.choices(
        new String[] {"Scroll", "Pages"},
        r.paged ? 1 : 0,
        i -> {
          if (r.paged == (i == 1)) return;
          r.remember();
          r.paged = i == 1;
          r.prefs.edit().putBoolean("paged", r.paged).apply();
          s.reflow();
          if (r.paged) r.message("Swipe to turn pages. Tap the center for controls.");
        });
  }

  private void updateText(String key, int value) {
    r.prefs.edit().putInt(key, value).apply();
    reflow();
  }

  private void reflow() {
    r.refresh();
    if (!r.running) r.list.restore();
    else r.list.jump(r.pos);
  }

  static void confirm(Reader r, String passage, Runnable action) {
    Settings s = new Settings(r, "Listen from here");
    TextView quote = s.ui.text(passage, 21, s.ui.ink, s.ui.garamond);
    quote.setPadding(0, r.dp(12), 0, r.dp(20));
    s.panel.addView(quote);
    s.panel.addView(
        s.ui.pill(
            "Listen",
            null,
            true,
            () -> {
              s.dismiss();
              action.run();
            }),
        -1,
        -2);
    s.show();
  }

  static void contents(Reader r) {
    Settings s = new Settings(r, "Contents");
    ArrayList<Integer> chapters =
        new ArrayList<>(r.pages.navigation.isEmpty() ? r.heads : r.pages.navigation.keySet());
    if (chapters.isEmpty() || chapters.get(0) != 0) chapters.add(0, 0);
    int selected = Collections.binarySearch(chapters, r.pos);
    int current = selected >= 0 ? selected : -selected - 2;
    ListView list = new ListView(r);
    list.setDivider(null);
    list.setAdapter(
        new BaseAdapter() {
          public int getCount() {
            return chapters.size();
          }

          public Integer getItem(int i) {
            return chapters.get(i);
          }

          public long getItemId(int i) {
            return getItem(i);
          }

          public View getView(int i, View old, ViewGroup parent) {
            int row = getItem(i);
            TextView t = old == null ? s.ui.text("", 17, r.ui.ink, s.ui.garamond) : (TextView) old;
            t.setText(
                r.pages.navigation.getOrDefault(row, row == 0 ? "Beginning" : r.rows.get(row)));
            t.setTypeface(i == current ? s.ui.display : s.ui.garamond);
            t.setTextSize(i == current ? 17 : 20);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(r.dp(14), r.dp(12), r.dp(14), r.dp(12));
            t.setMinHeight(r.dp(52));
            t.setBackground(i == current ? s.ui.round(s.ui.tint(), 16) : null);
            return t;
          }
        });
    list.setOnItemClickListener(
        (parent, v, i, id) -> {
          s.dismiss();
          r.stop();
          r.jump(chapters.get(i));
        });
    ((ViewGroup) s.panel.getParent()).removeView(s.panel);
    s.panel.addView(
        list,
        -1,
        Math.min(
            r.dp(chapters.size() * 65), r.getResources().getDisplayMetrics().heightPixels * 2 / 3));
    s.setContentView(s.panel);
    s.getWindow()
        .setLayout(
            Math.min(r.dp(540), r.dp(r.getResources().getConfiguration().screenWidthDp)), -2);
    list.setSelectionFromTop(current, r.dp(80));
    s.show();
  }

  static void voices(Reader r) {
    int group = VoiceDefaults.current(r);
    Settings s =
        new Settings(
            r, (group < 2 ? "American" : "British") + (group % 2 == 0 ? " · Female" : " · Male"));
    VoicePreview previews = new VoicePreview(s);
    if (!r.book.equals("sample"))
      s.panel.addView(
          s.ui.pill(
              "Pair audiobook",
              "listen",
              true,
              () -> {
                previews.stop();
                s.dismiss();
                r.audio.pick();
              }),
          -1,
          -2);
    s.label("Preview first. Tap a name to choose.");
    for (int i : VoiceCatalog.choices(group)) {
      if (i == GoogleVoices.ID) {
        r.google.addBritish(s, previews, false);
        continue;
      }
      boolean selected = r.ai.isEmpty() && r.narrator == i;
      previews.kokoro(
          i,
          selected,
          () -> {
            boolean playing = r.running;
            int at = r.offset;
            r.stop();
            Narration.selectLocal(r, i);
            r.offset = at;
            if (at > 0 || r.listening.saved) r.listening.store();
            r.refresh();
            s.dismiss();
            if (playing) r.start(null);
          });
    }
    if (r.demo == null && (!r.ai.isEmpty() || r.narrator != GoogleVoices.ID)) {
      s.label("Speed");
      float[] speeds = {.8f, 1f, 1.2f, 1.5f};
      boolean device = r.ai.isEmpty() && r.narrator < 0;
      String key = device ? "speed" : "listenSpeed";
      float current = r.prefs.getFloat(key, device ? .8f : 1f);
      int selected = -1;
      for (int i = 0; i < speeds.length; i++) if (speeds[i] == current) selected = i;
      s.choices(
          new String[] {"0.8×", "1×", "1.2×", "1.5×"},
          selected,
          i -> {
            r.prefs.edit().putFloat(key, speeds[i]).apply();
            if (device) {
              r.speech.setSpeechRate(speeds[i]);
              if (r.running) {
                r.pause();
                r.start(null);
              }
            } else if (r.running && r.player != null && r.player.isPlaying())
              r.player.setPlaybackParams(r.player.getPlaybackParams().setSpeed(speeds[i]));
          });
    }
    s.panel.addView(new Space(r), -1, r.dp(14));
    LinearLayout options = s.row();
    options.addView(
        s.ui.pill(
            "More voice settings",
            null,
            false,
            () -> {
              previews.stop();
              s.dismiss();
              VoiceDefaults.settings(r, true);
            }),
        new LinearLayout.LayoutParams(0, -2, 1.45f));
    options.addView(new Space(r), r.dp(8), 1);
    options.addView(
        s.ui.pill(
            "Audio options",
            null,
            false,
            () -> {
              previews.stop();
              s.dismiss();
              Narration.menu(r);
            }),
        s.weight());
    if (r.book.equals("sample")) s.panel.addView(new Space(r), -1, r.dp(8));
    if (r.book.equals("sample"))
      s.panel.addView(
          s.ui.pill(
              "Compare samples",
              null,
              false,
              () -> {
                s.dismiss();
                r.index();
              }),
          -1,
          -2);
    s.show();
  }
}
