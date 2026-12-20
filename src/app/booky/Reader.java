package app.booky;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.os.*;
import android.speech.tts.*;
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
  final ListeningPosition listening = new ListeningPosition(this);
  final Audiobooks audio = new Audiobooks(this);
  Cover thumb;
  ImageButton chapters;
  TextView play, voice;
  static final Pattern chapter =
      Pattern.compile("(?i)^(chapter +(?:[ivxlcdm]+|[0-9]+)[.:]?) +(?=.)");
  TextView title, status;

  SharedPreferences prefs;
  String book = "sample", key = "", ai = "";
  ArrayList<String> rows = new ArrayList<>();
  ArrayList<Integer> heads = new ArrayList<>();

  int pos, size, offset, rangeEnd;
  boolean running, ready;

  enum Demo {
    HEART("Kokoro · Heart", "af_heart.mp3", 18286, 35484),
    EMMA("Kokoro · Emma", "bf_emma.mp3", 16409, 32391),
    KARA("Kara Shallenberg", "kara.mp3", 19290, 37790);
    final String name, file;
    final int second, third;

    Demo(String name, String file, int second, int third) {
      this.name = name;
      this.file = file;
      this.second = second;
      this.third = third;
    }
  }

  Demo demo;
  volatile int token;
  TextToSpeech speech;
  MediaPlayer player;
  AudioManager sound;
  AudioFocusRequest focus;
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
    voice = ui.text("", 15, ui.ink, Style.medium);
    status = ui.text("", 12, ui.muted, Typeface.DEFAULT);
    status.setPadding(0, dp(4), 0, 0);
    for (TextView v : new TextView[] {voice, status}) {
      v.setSingleLine();
      v.setEllipsize(TextUtils.TruncateAt.END);
      info.addView(v, -1, -2);
    }
    info.setMinimumHeight(dp(48));
    ui.action(info, 0, 18, this::voices);
    bottom.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
    play =
        ui.pill(
            "Listen",
            "play",
            true,
            () -> {
              if (running) pause();
              else if (audio.paired()) audio.play();
              else {
                if (player == null && !listening.saved) list.startAtVisibleLine();
                start(demo);
              }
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
    title.setText(
        book.equals("sample") ? "Alice in Wonderland" : prefs.getString("title" + book, "Book"));
    aa.setVisibility(Catalog.audio(book) ? View.GONE : View.VISIBLE);
    chapters.setVisibility(Catalog.audio(book) || book.equals("sample") ? View.GONE : View.VISIBLE);
    thumb.bind(book, null);
  }

  public void onCreate(Bundle state) {
    super.onCreate(state);
    prefs = getSharedPreferences("reader", 0);
    if (state != null) importTarget = state.getString("importTarget");
    narrator = prefs.getInt("narrator", 0);
    ai = prefs.getString("cloudVoice", "");
    size = prefs.getInt("size", 20);
    font = prefs.getInt("font", 0);
    letterSpacing = prefs.getInt("letterSpacing", 1);
    lineSpacing = prefs.getInt("lineSpacing", 1);
    paged = prefs.getBoolean("paged", false);
    boolean compare = state == null && "app.booky.COMPARE".equals(getIntent().getAction());
    showShelf = state == null ? !compare : state.getBoolean("shelf");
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
    sound = getSystemService(AudioManager.class);
    focus =
        new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build())
            .setOnAudioFocusChangeListener(
                c -> {
                  if (c < 0 && running) pause();
                })
            .build();
    colors();
    initSpeech();
    String id = compare ? "sample" : prefs.getString("current", "sample");
    if ("app.booky.LISTEN".equals(getIntent().getAction())) showShelf = false;
    if (id.equals(Audiobooks.ALICE) && !new File(getFilesDir(), id).exists()) audio.alice();
    else if (id.equals("sample")) sample();
    else load(id, null);
    if (compare) root.post(this::index);
  }

  void refresh() {
    list.refresh();
    if (opening) return;
    String playback =
        running
            ? "Pause"
            : player != null
                    || offset > 0
                    || listening.saved
                    || audio.paired() && audio.saved() >= 0
                ? "Resume"
                : "Listen";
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
    String prep = demo == null && ai.isEmpty() && narrator >= 0 ? Preparation.summary(this) : "";
    voice.setText((demo != null ? demo.name : displayVoice()) + "  ▾");
    voice.setContentDescription("Voice settings, " + voice.getText());
    Map.Entry<Integer, String> section = pages.navigation.floorEntry(pos);
    String location = percent() + "% read";
    if (!compactPlayer && section != null && prep.isEmpty()) location += " · " + section.getValue();
    status.setText(
        (book.equals("sample") ? "Voice sample" : location) + (prep.isEmpty() ? "" : " · " + prep));
  }

  void save() {
    prefs.edit().putInt(book + "pos", pos).putInt(book + "percent", percent()).apply();
  }

  void jump(int i) {
    if (!running) {
      listening.clear();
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
    listening.restore();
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

  void sample() {
    ArrayList<String> lines = new ArrayList<>();
    try (BufferedReader r =
        new BufferedReader(new InputStreamReader(getAssets().open("alice.txt")))) {
      String line;
      while ((line = r.readLine()) != null) lines.add(line);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    Pages layout = new Pages();
    for (String line : lines) {
      int i = layout.paragraphs.size();
      layout.paragraphs.add(new Pages.Paragraph(i, 0, line));
      layout.page.add(i);
      layout.offset.add(0);
    }
    show("sample", "Alice in Wonderland", lines, new ArrayList<>(), layout);
  }

  interface Pick {
    void pick(int i);
  }

  void choices(String name, List<String> items, Pick pick) {
    Settings sheet = new Settings(this, name);
    for (int i = 0; i < items.size(); i++) {
      int n = i;
      sheet.item(items.get(i), null, () -> pick.pick(n));
    }
    sheet.show();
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
        "Tap the page to hide controls. Hold a word to listen from there. While listening, tap"
            + " another word to jump. Tap the small cover to return to the library.");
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
      voice.setText("Opening book…");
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
                  if (rows.isEmpty()) sample();
                  else refresh();
                  message("Couldn’t read this book. Choose an unprotected text EPUB under 150 MB.");
                });
          }
        });
  }

  void index() {
    if (book.equals("sample")) {
      choices(
          "Alice · Play from the start",
          Arrays.asList(
              "Google · British",
              "Heart · American",
              "Emma · British",
              "Human · Kara Shallenberg",
              "Read aloud · selected voice"),
          i -> {
            if (i == 0) {
              google.compare();
              return;
            }
            stop();
            pos = 0;
            listening.clear();
            start(i <= Demo.values().length ? Demo.values()[i - 1] : null);
          });
      return;
    }
    Settings.contents(this);
  }

  ArrayList<Voice> installed = new ArrayList<>();

  void initSpeech() {
    speech =
        new TextToSpeech(
            this,
            result -> {
              if (result != 0 || isDestroyed()) return;
              Set<Voice> all = speech.getVoices();
              if (all == null) return;
              for (Voice v : all)
                if (!v.isNetworkConnectionRequired() && !v.getFeatures().contains("notInstalled"))
                  installed.add(v);
              installed.sort(
                  Comparator.comparing((Voice v) -> !v.getLocale().getLanguage().equals("en"))
                      .thenComparing(v -> !v.getLocale().equals(Locale.US))
                      .thenComparing(v -> -v.getQuality())
                      .thenComparing(Voice::getName));
              for (Voice v : installed)
                if (v.getName().equals(prefs.getString("voice", ""))) {
                  installed.remove(v);
                  installed.add(0, v);
                  break;
                }
              speech.setSpeechRate(prefs.getFloat("speed", 0.8f));
              if (!installed.isEmpty()) ready = speech.setVoice(installed.get(0)) == 0;
            });
    speech.setOnUtteranceProgressListener(
        new UtteranceProgressListener() {
          public void onStart(String id) {}

          public void onDone(String id) {
            handler.post(
                () -> {
                  if (id.equals("" + token)) next();
                });
          }

          public void onError(String id) {
            handler.post(
                () -> {
                  if (id.equals("" + token))
                    fail("Install an offline voice in Android speech settings.");
                });
          }

          public void onRangeStart(String id, int begin, int end, int frame) {
            handler.post(
                () -> {
                  if (id.equals("" + token)) {
                    offset = base + begin;
                    rangeEnd = base + end;
                    track(offset);
                  }
                });
          }
        });
  }

  int base;

  void track(int at) {
    listening.checkpoint();
    list.track(at);
  }

  int narrator;
  VoicePreview preview;
  final GoogleVoices google = new GoogleVoices(this);

  String displayVoice() {
    if (ai.isEmpty() && narrator == GoogleVoices.ID)
      return google.britishSelected() ? "Google · British" : "Google · Previous voice";
    return voiceName().replace("Kokoro · ", "");
  }

  String voiceName() {
    if (!ai.isEmpty()) return "Cloud · " + ai + (key.isEmpty() ? " · key needed" : "");
    if (narrator == GoogleVoices.ID) return "Google · " + prefs.getString("googleLabel", "AI");
    return narrator < 0 ? "Device voice" : "Kokoro · " + Neural.NAMES[narrator];
  }

  void voices() {
    if (opening) return;
    if (audio.paired()) audio.options();
    else Settings.voices(this);
  }

  final SharedPreferences.OnSharedPreferenceChangeListener preparationChanged =
      (settings, k) -> {
        if (k == null || isDestroyed()) return;
        if ("prepTime".equals(k)) message(settings.getString("prepEvent", ""));
        if (!running && (k.startsWith("prep:") || "prepTime".equals(k))) refresh();
      };

  @Override
  protected void onStart() {
    super.onStart();
    immersive(hidden && !showShelf && shelf == null);
    audio.activate();
    prefs.registerOnSharedPreferenceChangeListener(preparationChanged);
    refresh();
  }

  void start(Demo recorded) {
    if (audio.paired()) {
      audio.play();
      return;
    }
    if (recorded == null && !ai.isEmpty() && key.isEmpty()) {
      Narration.cloud(this);
      return;
    }
    if (sound.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
      message("Audio is busy.");
      return;
    }
    running = true;
    demo = recorded;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (player != null) {
      player.start();
      if (demo == null)
        player.setPlaybackParams(
            player.getPlaybackParams().setSpeed(prefs.getFloat("listenSpeed", 1f)));
      refresh();
      tick(token);
      return;
    }
    speak();
  }

  void speak() {
    int id = ++token;
    jump(pos);
    if (listening.seek == 0) listening.from = offset;
    if (demo == null && listening.seek == 0) listening.store();
    if (demo != null) {
      try (android.content.res.AssetFileDescriptor a = getAssets().openFd(demo.file)) {
        media(null, a, id);
      } catch (Exception e) {
        fail("Recording unavailable.");
      }
    } else if (ai.isEmpty() && narrator == GoogleVoices.ID) {
      google.speak(id, rows.get(pos).substring(offset), offset);
    } else if (ai.isEmpty() && narrator < 0) {
      if (!ready) {
        fail("No offline voice ready. Check Voice → Android speech settings, then reopen Booky.");
        return;
      }
      base = offset;
      if (speech.speak(rows.get(pos).substring(base), TextToSpeech.QUEUE_FLUSH, null, "" + id)
          == TextToSpeech.ERROR) fail("Unable to read. Choose another voice.");
    } else {
      status.setText("Preparing " + voiceName() + "…");
      request(id, pos, false);
    }
  }

  void request(int id, int i, boolean preload) {
    String text = rows.get(i).substring(preload ? 0 : listening.from), secret = key, name = ai;
    int selected = narrator;
    String volume = book;
    network.execute(
        () -> {
          if (id != token) return;
          try {
            File f =
                name.isEmpty()
                    ? Neural.shared.render(getApplicationContext(), volume, text, selected)
                    : Cloud.fetch(getCacheDir(), name, secret, text);
            if (!preload)
              handler.post(
                  () -> {
                    if (id == token) media(f, null, id);
                  });
          } catch (Exception | LinkageError e) {
            android.util.Log.w("BookyVoice", e.getClass().getSimpleName());
            if (!preload)
              handler.post(
                  () -> {
                    if (id == token)
                      fail(
                          name.isEmpty()
                              ? "Offline voice unavailable. Check storage or choose an Android"
                                  + " voice."
                              : "Couldn’t load AI audio. Check your connection, key and billing or"
                                  + " select a device voice.");
                  });
          }
        });
  }

  void media(File f, android.content.res.AssetFileDescriptor a, int id) {
    try {
      player = new MediaPlayer();
      if (a != null) player.setDataSource(a);
      else player.setDataSource(f.getPath());
      player.setOnErrorListener(
          (p, w, x) -> {
            if (f != null) f.delete();
            fail("Audio playback failed.");
            return true;
          });
      player.setOnCompletionListener(
          p -> {
            if (demo != null) finishBook();
            else next();
          });
      player.setOnPreparedListener(
          p -> {
            if (id != token) return;
            if (demo == null && listening.seek > 0) {
              p.seekTo(
                  Math.min(listening.seek, Math.max(0, p.getDuration() - 1)),
                  MediaPlayer.SEEK_CLOSEST);
              listening.seek = 0;
            }
            p.start();
            if (demo == null)
              p.setPlaybackParams(
                  p.getPlaybackParams().setSpeed(prefs.getFloat("listenSpeed", 1f)));
            refresh();
            tick(id);
            if (demo == null && pos + 1 < rows.size()) request(id, pos + 1, true);
          });
      player.prepareAsync();
    } catch (Exception e) {
      fail("Unable to open audio.");
    }
  }

  final Runnable clockTick = () -> tick(token);

  void tick(int id) {
    if (id != token || !running || player == null) return;
    int ms = player.getCurrentPosition(), duration = player.getDuration();
    int begin = 0;
    if (demo != null) {
      int line = ms < demo.second ? 0 : ms < demo.third ? 1 : 2;
      if (line != pos) jump(line);
      begin = line == 0 ? 0 : line == 1 ? demo.second : demo.third;
      duration = line == 0 ? demo.second : line == 1 ? demo.third : duration;
    }
    int from = demo == null ? listening.from : 0;
    int at =
        from
            + (int)
                ((long) (rows.get(pos).length() - from)
                    * (ms - begin)
                    / Math.max(1, duration - begin));
    at = Math.min(rows.get(pos).length() - 1, Math.max(from, at));
    if (demo == null) {
      while (at > from && !Character.isWhitespace(rows.get(pos).charAt(at - 1))) at--;
      offset = at;
      if (at != from) rangeEnd = 0;
    }
    track(at);
    handler.removeCallbacks(clockTick);
    handler.postDelayed(clockTick, 250);
  }

  void next() {
    handler.removeCallbacks(clockTick);
    if (player != null) {
      player.release();
      player = null;
    }
    offset = rangeEnd = 0;
    if (++pos == rows.size()) {
      finishBook();
      return;
    }
    speak();
  }

  void finishBook() {
    stop();
    jump(0);
    status.setText(
        book.equals("sample") ? "Try the other voice  ·  Same 148 words" : "End of book");
  }

  void fail(String reason) {
    stop();
    message(reason);
  }

  void pause() {
    if (audio.service() != null) {
      audio.service().pause();
      return;
    }
    if (running) listening.store();
    if (player != null && player.isPlaying()) {
      player.pause();
      running = false;
      idle();
    } else {
      int at = offset, end = rangeEnd;
      stop();
      offset = at;
      rangeEnd = end;
      refresh();
    }
  }

  void idle() {
    handler.removeCallbacks(clockTick);
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    sound.abandonAudioFocusRequest(focus);
    refresh();
  }

  void stopForVoiceChange() {
    int at = offset;
    stop();
    offset = at;
  }

  void stop() {
    if (audio.current != null) {
      audio.stop();
      running = false;
    }
    if (running) listening.store();
    listening.seek = 0;
    ++token;
    running = false;
    demo = null;
    offset = rangeEnd = 0;
    google.stop();
    if (speech != null) speech.stop();
    if (player != null) {
      player.release();
      player = null;
    }
    idle();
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
    if (preview != null) preview.stop();
    prefs.unregisterOnSharedPreferenceChangeListener(preparationChanged);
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
    google.close();
    speech.shutdown();
    io.shutdownNow();
    network.shutdown();
    super.onDestroy();
  }
}
