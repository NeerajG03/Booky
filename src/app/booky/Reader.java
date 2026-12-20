package app.booky;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.os.*;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

public class Reader extends Activity {
  int teal = 0xff96391f, paper = 0xfffbf7ec, ink = 0xff29271f;
  LinearLayout root, top, bottom;
  boolean dark, hidden, opening;
  int theme, font, letterSpacing, lineSpacing;
  boolean compactPlayer;
  boolean paged, showShelf;
  Library shelf;
  String importTarget;
  Solo solo;
  FrameLayout page;
  TextView aa;
  ReadingView list;
  Pages pages = new Pages();
  Style ui;

  final Audiobooks audio = new Audiobooks(this);
  Cover thumb;
  ImageButton chapters;
  TextView play, audioLabel;
  static final Pattern chapter =
      Pattern.compile("(?i)^(chapter +(?:[ivxlcdm]+|[0-9]+)[.:]?) +(?=.)");
  TextView title, status;

  SharedPreferences prefs;
  String book = "";
  ArrayList<String> rows = new ArrayList<>();
  ArrayList<Integer> heads = new ArrayList<>();

  int pos, size, offset, rangeEnd;
  boolean running;
  ExecutorService io = Executors.newSingleThreadExecutor(),
      network = Executors.newSingleThreadExecutor();
  Handler handler = new Handler(Looper.getMainLooper());

  int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  void message(String s) {
    Toast.makeText(this, s, Toast.LENGTH_LONG).show();
  }

  void chrome() {
    top.removeAllViews();
    bottom.removeAllViews();
    top.setGravity(Gravity.CENTER_VERTICAL);
    android.content.res.Configuration config = getResources().getConfiguration();
    compactPlayer = config.screenWidthDp < 410 || config.fontScale > 1.1f;
    boolean shortScreen = config.screenHeightDp < 430;
    top.setPadding(0, 0, 0, 0);
    title = ui.text("", 17, ink, ui.italic);
    title.setAutoSizeTextTypeUniformWithConfiguration(
        13, 17, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    title.setMaxLines(1);
    title.setEllipsize(TextUtils.TruncateAt.END);
    title.setGravity(Gravity.CENTER);
    title.setPadding(dp(6), 0, dp(6), 0);
    top.addView(title, new LinearLayout.LayoutParams(0, shortScreen ? 0 : dp(38), 1));
    chapters = ui.icon("chapters", "Contents", false, this::index);

    aa = ui.text("Aa", 21, ui.ink, ui.display);
    aa.setGravity(Gravity.CENTER);
    aa.setContentDescription("Reading settings");
    ui.action(aa, 0, 24, () -> Settings.reading(this));
    aa.setAutoSizeTextTypeUniformWithConfiguration(
        14, 21, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    bottom.setGravity(Gravity.CENTER_VERTICAL);
    int pad = dp(shortScreen ? 4 : 8);
    bottom.setPadding(dp(6), pad, dp(8), pad);
    bottom.setBackground(ui.round(ui.tint(), 23));
    thumb = new Cover(this);
    FrameLayout library = new FrameLayout(this);
    library.addView(thumb, new FrameLayout.LayoutParams(dp(30), dp(43), Gravity.CENTER));
    library.setContentDescription("Library");
    ui.action(library, 0, 18, this::library);
    bottom.addView(library, dp(48), dp(48));
    LinearLayout info = new LinearLayout(this);
    info.setOrientation(LinearLayout.VERTICAL);
    info.setGravity(Gravity.CENTER_VERTICAL);
    info.setPadding(dp(4), 0, dp(2), 0);
    audioLabel = ui.text("", 15, ui.ink, Style.medium);
    status = ui.text("", 12, ui.muted, Typeface.DEFAULT);
    status.setPadding(0, dp(4), 0, 0);
    for (TextView v : new TextView[] {audioLabel, status}) {
      v.setSingleLine();
      v.setEllipsize(TextUtils.TruncateAt.END);
      info.addView(v, -1, -2);
    }
    info.setMinimumHeight(dp(48));
    ui.action(info, 0, 18, audio::options);
    bottom.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
    play =
        ui.pill(
            "Listen",
            "play",
            true,
            () -> {
              if (running) pause();
              else if (audio.paired()) audio.play();
              else audio.pick();
            });
    bottom.addView(chapters, dp(48), dp(48));
    bottom.addView(aa, dp(48), dp(48));
    if (compactPlayer) {
      play.setPadding(dp(13), 0, dp(13), 0);
      play.setCompoundDrawablePadding(0);
      bottom.addView(play, dp(48), dp(48));
    } else bottom.addView(play);
    if (!rows.isEmpty()) bookChrome();
  }

  void bookChrome() {
    title.setText(prefs.getString("title" + book, "Book"));
    aa.setVisibility(Catalog.audio(book) ? View.GONE : View.VISIBLE);
    chapters.setVisibility(Catalog.audio(book) ? View.GONE : View.VISIBLE);
    thumb.bind(book, null);
  }

  public void onCreate(Bundle state) {
    super.onCreate(state);
    prefs = getSharedPreferences("reader", 0);
    if (state != null) importTarget = state.getString("importTarget");
    size = prefs.getInt("size", 20);
    font = prefs.getInt("font", 0);
    letterSpacing = prefs.getInt("letterSpacing", 1);
    lineSpacing = prefs.getInt("lineSpacing", 1);
    paged = prefs.getBoolean("paged", false);
    showShelf = state == null || state.getBoolean("shelf");
    hidden = state != null && state.getBoolean("hidden");
    theme = prefs.getInt("theme", 3);
    root = new LinearLayout(this);
    root.setOrientation(1);
    root.setBackgroundColor(paper);
    WindowManager.LayoutParams attrs = getWindow().getAttributes();
    attrs.layoutInDisplayCutoutMode =
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
    getWindow().setAttributes(attrs);
    root.setOnApplyWindowInsetsListener(
        (view, insets) -> {
          android.view.DisplayCutout cutout = insets.getDisplayCutout();
          boolean focus = hidden && cutout != null;
          view.setPadding(
              focus ? cutout.getSafeInsetLeft() : 0,
              focus ? cutout.getSafeInsetTop() : 0,
              focus ? cutout.getSafeInsetRight() : 0,
              focus ? cutout.getSafeInsetBottom() : 0);
          return insets;
        });
    setContentView(root);
    top = new LinearLayout(this);
    root.addView(top, -1, -2);
    list = new ReadingView(this);
    page = new FrameLayout(this);
    page.addView(list.light, -1, -1);
    page.addView(list, -1, -1);
    root.addView(page, new LinearLayout.LayoutParams(-1, 0, 1));
    bottom = new LinearLayout(this);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    int margin = dp(getResources().getConfiguration().screenWidthDp < 370 ? 6 : 14);
    lp.width = Math.min(dp(580), dp(getResources().getConfiguration().screenWidthDp) - 2 * margin);
    lp.gravity = Gravity.CENTER_HORIZONTAL;
    lp.setMargins(0, dp(4), 0, dp(getResources().getConfiguration().screenHeightDp < 430 ? 4 : 10));
    root.addView(bottom, lp);
    colors();
    String id = prefs.getString("current", "");
    if ("app.booky.LISTEN".equals(getIntent().getAction())) showShelf = false;
    if (id.isEmpty() || "sample".equals(id)) {
      List<String> ids = new Catalog(this).keys("title");
      if (ids.isEmpty()) emptyLibrary();
      else load(ids.get(0), null);
    } else load(id, null);
  }

  void emptyLibrary() {
    book = "";
    rows.clear();
    pages = new Pages();
    pos = 0;
    hidden = false;
    showShelf = false;
    if (solo != null) page.removeView(solo);
    solo = null;
    top.setVisibility(View.GONE);
    bottom.setVisibility(View.GONE);
    list.setVisibility(View.INVISIBLE);
    list.light.setVisibility(View.INVISIBLE);
    root.post(
        () -> {
          if (!isFinishing() && !isDestroyed() && rows.isEmpty()) library();
        });
  }

  void refresh() {
    list.refresh();
    if (opening || rows.isEmpty()) return;
    play.setVisibility(audio.paired() ? View.VISIBLE : View.GONE);
    String playback = running ? "Pause" : audio.saved() >= 0 ? "Resume" : "Listen";
    play.setText(compactPlayer ? "" : playback);
    play.setContentDescription(playback);
    play.setCompoundDrawablesRelativeWithIntrinsicBounds(
        ui.symbol(running ? "pause" : "play", ui.foreground(), compactPlayer ? 22 : 18),
        null,
        null,
        null);
    if (audio.paired()) {
      audio.chrome();
      return;
    }
    audioLabel.setText("Add audiobook");
    audioLabel.setContentDescription("Add audiobook");
    status.setText(percent() + "% read");
  }

  void save() {
    prefs.edit().putInt(book + "pos", pos).putInt(book + "percent", percent()).apply();
  }

  void jump(int i) {
    if (!running) {

      if (audio.paired()) audio.reset();
    }
    pos = i;
    prefs.edit().remove(book + "anchor").apply();
    save();
    refresh();
    list.jump(i);
  }

  void show(
      String id, String name, ArrayList<String> lines, ArrayList<Integer> headings, Pages layout) {
    stop();
    pages = layout;
    book = id;
    rows = lines;
    heads = headings;
    loading(false);
    if (solo != null) {
      page.removeView(solo);
      solo = null;
    }
    if (Catalog.audio(id)) {
      hidden = false;
      immersive(false);
      top.setVisibility(View.GONE);
      bottom.setVisibility(View.VISIBLE);
      list.setVisibility(View.INVISIBLE);
      list.light.setVisibility(View.INVISIBLE);
      solo = new Solo(this);
      page.addView(solo, -1, -1);
      root.setBackgroundColor(ui.surface);
    } else {
      root.setBackgroundColor(paper);
      immersive(hidden && !showShelf);
    }
    prefs.edit().putString("current", id).putString("title" + id, name).apply();
    bookChrome();
    pos = Math.min(rows.size() - 1, prefs.getInt(id + "pos", Math.max(0, pages.start)));

    audio.load();
    audio.restoreQueue();
    refresh();
    if (solo == null) list.post(list::restore);
    if (showShelf) {
      showShelf = false;
      root.post(
          () -> {
            if (!isFinishing() && !isDestroyed()) library();
          });
    }
  }

  interface Pick {
    void pick(int i);
  }

  int percent() {
    if (Catalog.audio(book))
      return audio.current == null
          ? prefs.getInt(book + "percent", 0)
          : (int) (100L * audio.time() / Math.max(1, audio.current.duration));
    return rows.size() < 2 ? 0 : 100 * pos / (rows.size() - 1);
  }

  void remember() {
    if (solo == null && !rows.isEmpty()) list.remember(false);
  }

  void toggle() {
    remember();
    hidden = !hidden;
    immersive(hidden);
    for (View v : new View[] {top, bottom}) v.setVisibility(hidden ? View.GONE : View.VISIBLE);
    if (!running) list.restore();
  }

  public void onBackPressed() {
    if (hidden) toggle();
    else library();
  }

  void colors() {
    dark = theme == 2 || theme == 3 && (getResources().getConfiguration().uiMode & 48) == 32;
    ui = new Style(this);
    teal = dark == ui.night ? ui.accent : ui.terracotta;
    ink = theme == 3 ? ui.ink : dark ? 0xffe1e3db : 0xff29271f;
    paper = theme == 3 ? ui.surface : dark ? 0xff201b1a : theme == 0 ? Color.WHITE : 0xfffbf7ec;
    immersive(hidden && !showShelf);
    root.setBackgroundColor(paper);
    chrome();
  }

  private void immersive(boolean reading) {
    Window window = getWindow();
    boolean night = Catalog.audio(book) ? ui.night : dark;
    int barColor = Catalog.audio(book) ? ui.surface : paper;
    // Android may reserve the cutout above the content view even with both bars hidden.
    // Paint the window itself so that inset has exactly the current page color.
    window.setBackgroundDrawable(new ColorDrawable(barColor));
    window.setStatusBarColor(barColor);
    window.setNavigationBarColor(barColor);
    root.requestApplyInsets();
    if (Build.VERSION.SDK_INT >= 30) {
      WindowInsetsController controller = window.getInsetsController();
      if (controller == null) return;
      int mask =
          WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
              | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
      controller.setSystemBarsAppearance(night ? 0 : mask, mask);
      controller.setSystemBarsBehavior(
          reading
              ? WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
              : WindowInsetsController.BEHAVIOR_SHOW_BARS_BY_SWIPE);
      int bars = WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars();
      if (reading) controller.hide(bars);
      else controller.show(bars);
    } else {
      int flags =
          night
              ? 0
              : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
      if (reading)
        flags |=
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
      window.getDecorView().setSystemUiVisibility(flags);
    }
  }

  @Override
  public void onWindowFocusChanged(boolean focused) {
    super.onWindowFocusChanged(focused);
    if (focused) immersive(hidden && !showShelf && shelf == null);
  }

  void library() {
    if (opening) return;
    if (shelf != null && shelf.isShowing()) return;
    immersive(false);
    shelf = new Library(this);
    shelf.setOnDismissListener(
        d -> {
          if (shelf == d) {
            shelf = null;
            if (!isFinishing() && !isDestroyed()) {
              immersive(hidden);
              if (audio.service() != null) Audiobooks.sync(audio.service(), true);
            }
          }
        });
    shelf.setOnCancelListener(d -> moveTaskToBack(true));
    shelf.show();
  }

  void importBook() {
    new Imports(this).pick(null);
  }

  void help() {
    Settings s = new Settings(this, "Reading with Booky");
    s.label(
        "Import EPUB, MP3 or M4B files together or separately. Hold a book to edit it. Select"
            + " chapter files together in one import.");
    s.label(
        "Tap the page to hide controls. With a matched audiobook, hold a word to listen from there."
            + " Tap another word to jump. Tap the small cover to return to the library.");
    s.show();
  }

  protected void onActivityResult(int code, int result, Intent data) {
    super.onActivityResult(code, result, data);
    if (code == 1 && result == RESULT_OK && data != null)
      new Imports(this).receive(data, importTarget);
    importTarget = null;
  }

  void loading(boolean busy) {
    opening = busy;
    top.setVisibility(busy || hidden ? View.GONE : View.VISIBLE);
    bottom.setVisibility(busy || hidden ? View.GONE : View.VISIBLE);
    list.setVisibility(busy ? View.INVISIBLE : View.VISIBLE);
    list.light.setVisibility(busy ? View.INVISIBLE : View.VISIBLE);
    status.setEnabled(!busy);
    if (busy) {
      audioLabel.setText("Opening book…");
      thumb.setVisibility(View.INVISIBLE);
    } else thumb.setVisibility(View.VISIBLE);
    if (busy) status.setText("");
  }

  void load(String id, android.net.Uri uri) {
    stop();
    remember();
    loading(true);
    if (Catalog.audio(id)) {
      String name = prefs.getString("title" + id, "Audiobook");
      Pages layout = new Pages();
      layout.paragraphs.add(new Pages.Paragraph(0, 0, name));
      layout.page.add(0);
      layout.offset.add(0);
      show(id, name, new ArrayList<>(Collections.singletonList(name)), new ArrayList<>(), layout);
      return;
    }
    io.execute(
        () -> {
          try {
            File file = new File(getFilesDir(), id);
            Book b = new Book(file);
            runOnUiThread(
                () -> {
                  if (!isDestroyed())
                    show(
                        file.getName(),
                        prefs.getString("title" + id, b.title),
                        b.rows,
                        b.headings,
                        b.pages);
                });
          } catch (Exception e) {
            runOnUiThread(
                () -> {
                  if (isDestroyed()) return;
                  loading(false);
                  if (rows.isEmpty()) emptyLibrary();
                  else refresh();
                  message("Couldn’t read this book. Choose an unprotected text EPUB under 150 MB.");
                });
          }
        });
  }

  void index() {
    Settings.contents(this);
  }

  @Override
  protected void onStart() {
    super.onStart();
    immersive(hidden && !showShelf && shelf == null);
    audio.activate();

    refresh();
  }

  void pause() {
    if (audio.service() != null) audio.service().pause();
  }

  void stop() {
    if (audio.current != null) audio.stop();
    running = false;
    offset = rangeEnd = 0;
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  }

  protected void onNewIntent(Intent i) {
    super.onNewIntent(i);
    if ("app.booky.LISTEN".equals(i.getAction()) && shelf != null) shelf.dismiss();
  }

  protected void onSaveInstanceState(Bundle state) {
    state.putString("importTarget", importTarget);
    state.putBoolean("shelf", showShelf || (shelf != null && shelf.isShowing()));
    state.putBoolean("hidden", hidden);
    super.onSaveInstanceState(state);
  }

  protected void onStop() {
    if (hidden) immersive(false);
    remember();
    if (running && !audio.paired()) pause();
    if (Audiobooks.visible.get() == audio) Audiobooks.visible.clear();
    super.onStop();
  }

  protected void onDestroy() {
    if (shelf != null) shelf.dismiss();
    if (audio.current != null) {
      audio.current = null;
      running = false;
    }
    stop();

    io.shutdownNow();
    network.shutdown();
    super.onDestroy();
  }
}
