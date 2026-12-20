package app.booky;

import android.app.*;
import android.graphics.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

final class Library extends Dialog {
  private final Reader reader;
  private final AppUpdates updates;
  private final Style ui;
  private final List<String> books = new ArrayList<>(),
      results = new ArrayList<>(),
      groups = new ArrayList<>();
  private final EditText search;
  private final TextView filter, edit;
  private final LinearLayout featured, controls;
  private final ListView shelf;
  private String group = "";
  private final int width, columns;
  private final BaseAdapter adapter =
      new BaseAdapter() {
        public int getCount() {
          return (results.size() + columns - 1) / columns;
        }

        public String getItem(int i) {
          return results.get(i * columns);
        }

        public long getItemId(int i) {
          return i;
        }

        public View getView(int row, View old, ViewGroup parent) {
          LinearLayout line = old == null ? box(false) : (LinearLayout) old;
          if (old == null) {
            line.setBaselineAligned(false);
            for (int i = 0; i < columns; i++) line.addView(new Tile(), weight());
          }
          for (int i = 0; i < columns; i++) {
            Tile tile = (Tile) line.getChildAt(i);
            int at = row * columns + i;
            tile.setVisibility(at >= results.size() ? View.INVISIBLE : View.VISIBLE);
            if (at < results.size()) tile.bind(results.get(at));
          }
          return line;
        }
      };

  int dp(int n) {
    return reader.dp(n);
  }

  LinearLayout.LayoutParams weight() {
    return new LinearLayout.LayoutParams(0, -2, 1);
  }

  LinearLayout box(boolean vertical) {
    LinearLayout v = new LinearLayout(getContext());
    if (vertical) v.setOrientation(LinearLayout.VERTICAL);
    v.setGravity(vertical ? Gravity.START : Gravity.CENTER_VERTICAL);
    return v;
  }

  void gap(LinearLayout l, int n) {
    l.addView(new Space(getContext()), dp(n), dp(n));
  }

  private final class Tile extends LinearLayout {
    final Cover cover;
    final TextView title, author, progress;

    Tile() {
      super(reader);
      setOrientation(VERTICAL);
      setPadding(dp(10), dp(10), dp(10), dp(19));
      cover = new Cover(reader);
      LinearLayout.LayoutParams art =
          new LinearLayout.LayoutParams(dp(112), dp((int) ((width - 32) / columns * 1.10f)));
      art.gravity = Gravity.CENTER_HORIZONTAL;
      addView(cover, art);
      title = ui.text("", 17, reader.ui.ink, ui.display);
      title.setMaxLines(2);
      title.setEllipsize(TextUtils.TruncateAt.END);
      title.setPadding(0, dp(13), 0, dp(4));
      title.setGravity(Gravity.CENTER_HORIZONTAL);
      addView(title);
      author = ui.text("", 14, ui.muted, Typeface.DEFAULT);
      author.setGravity(Gravity.CENTER_HORIZONTAL);
      author.setSingleLine();
      author.setEllipsize(TextUtils.TruncateAt.END);
      addView(author);
      progress = ui.text("", 12, ui.primary(), Style.medium);
      progress.setGravity(Gravity.CENTER_HORIZONTAL);
      progress.setPadding(0, dp(5), 0, 0);
      addView(progress);
    }

    void bind(String id) {
      title.setText(name(id));
      cover.bind(id, author);
      int percent = reader.prefs.getInt(id + "percent", 0);
      progress.setText(new Catalog(reader).kind(id) + (percent > 0 ? " · " + percent + "%" : ""));
      progress.setVisibility(progress.length() > 0 ? VISIBLE : GONE);
      ui.action(this, 0, 18, () -> open(id));
      setOnLongClickListener(
          v -> {
            new Catalog(reader).details(id);
            return true;
          });
    }
  }

  Library(Reader r) {
    super(
        r,
        r.ui.night
            ? android.R.style.Theme_Material_NoActionBar
            : android.R.style.Theme_Material_Light_NoActionBar);
    reader = r;
    ui = r.ui;
    width = r.getResources().getConfiguration().screenWidthDp;
    columns = Math.max(width < 300 ? 1 : 2, width / 180);
    for (String k : r.prefs.getAll().keySet()) {
      if (k.startsWith("title")) books.add(k.substring(5));
      if (k.startsWith("group:")) groups.add(k.substring(6));
    }
    books.remove("sample");
    books.sort(Comparator.comparing(this::name, String.CASE_INSENSITIVE_ORDER));
    books.remove(r.book);
    if (!r.book.equals("sample")) books.add(0, r.book);
    LinearLayout root = box(true);
    root.setBackgroundColor(ui.surface);
    setContentView(root);
    getWindow().setStatusBarColor(ui.surface);
    getWindow().setNavigationBarColor(ui.surface);
    getWindow().getDecorView().setSystemUiVisibility(r.ui.night ? 0 : 8208);
    boolean shortScreen = r.getResources().getConfiguration().screenHeightDp < 440;
    LinearLayout header = box(false);
    header.setPadding(dp(23), dp(14), dp(10), dp(14));
    if (!shortScreen) root.addView(header, -1, -2);
    TextView title = ui.text("Library", 36, r.ui.ink, Typeface.SERIF);
    title.setMaxLines(1);
    title.setAutoSizeTextTypeUniformWithConfiguration(
        16, 36, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    header.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1));
    search = new EditText(getContext());
    search.setHint("Search your library");
    search.setSingleLine();
    search.setTextColor(r.ui.ink);
    search.setHintTextColor(ui.muted);
    search.setTextSize(17);
    search.setBackground(ui.round(ui.panel, 24));
    search.setPadding(dp(18), 0, dp(18), 0);
    search.setVisibility(View.GONE);
    LinearLayout tools = box(false);
    tools.setPadding(dp(10), dp(6), dp(10), dp(8));
    tools.addView(
        ui.icon(
            "search",
            "Search",
            false,
            () -> {
              boolean show = search.getVisibility() != View.VISIBLE;
              search.setVisibility(show ? View.VISIBLE : View.GONE);
              if (show) {
                search.requestFocus();
                search.post(
                    () ->
                        r.getSystemService(android.view.inputmethod.InputMethodManager.class)
                            .showSoftInput(search, 0));
              } else search.setText("");
              update();
            }));
    gap(tools, 8);
    TextView add = ui.pill("Import", "add", true, this::importBook);
    add.setMaxLines(1);
    add.setAutoSizeTextTypeUniformWithConfiguration(
        11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    tools.addView(add, new LinearLayout.LayoutParams(0, dp(48), 1));
    gap(tools, 8);
    tools.addView(ui.icon("more", "Library options", false, this::menu));
    shelf = new ListView(getContext());
    shelf.setDivider(null);
    shelf.setSelector(new android.graphics.drawable.ColorDrawable(0));
    shelf.setPadding(dp(12), dp(4), dp(12), dp(20));
    shelf.setClipToPadding(false);
    shelf.setVerticalScrollBarEnabled(false);
    root.addView(shelf, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(50));
    params.setMargins(dp(20), dp(4), dp(20), 0);
    updates = new AppUpdates(reader);
    root.addView(updates.banner(), -1, -2);
    root.addView(search, params);
    LinearLayout.LayoutParams dock = new LinearLayout.LayoutParams(dp(Math.min(410, width)), -2);
    dock.gravity = Gravity.CENTER_HORIZONTAL;
    root.addView(tools, dock);
    LinearLayout intro = box(true);
    intro.setPadding(dp(8), shortScreen ? dp(8) : 0, dp(8), 0);
    featured = box(true);
    intro.addView(featured, -1, -2);
    controls = box(false);
    controls.setPadding(dp(2), dp(14), 0, 0);
    filter = ui.text("Books", 23, r.ui.ink, Typeface.SERIF);
    filter.setSingleLine();
    filter.setEllipsize(TextUtils.TruncateAt.END);

    filter.setGravity(Gravity.CENTER_VERTICAL);
    ui.action(filter, 0, 15, this::chooseGroup);
    controls.addView(filter, new LinearLayout.LayoutParams(0, dp(52), 1));
    edit = ui.text("", 14, ui.primary(), Style.medium);
    edit.setGravity(Gravity.CENTER);
    edit.setPadding(dp(14), 0, dp(14), 0);
    ui.action(
        edit,
        ui.panel,
        22,
        () -> {
          if (group.isEmpty()) chooseGroup();
          else manage(group);
        });
    controls.addView(edit, -2, dp(44));
    intro.addView(controls, -1, -2);
    shelf.addHeaderView(intro, null, false);
    shelf.setAdapter(adapter);
    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int i, int j, int k) {}

          public void onTextChanged(CharSequence s, int i, int j, int k) {}

          public void afterTextChanged(Editable s) {
            update();
          }
        });
    getWindow()
        .setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    update();
  }

  void rebind() {
    books.clear();
    books.addAll(new Catalog(reader).keys("title"));
    books.sort(Comparator.comparing(this::name, String.CASE_INSENSITIVE_ORDER));
    update();
  }

  private void menu() {
    Settings s = new Settings(reader, "Library");
    s.item("Manage books", "book", this::manageBooks);
    s.item("New group", "add", () -> manage(""));
    s.item("Browse groups", "chapters", this::chooseGroup);
    s.label("Explore");
    s.item(
        "Alice · Narrated chapter 1",
        "listen",
        () -> {
          dismiss();
          reader.audio.alice();
        });
    s.item("Voice sample", "play", () -> open("sample"));
    s.item("Voice settings", "listen", () -> VoiceDefaults.settings(reader, false));
    s.item("App updates", "more", updates::show);
    s.item("Reading help", "book", reader::help);
    s.show();
  }

  private void manageBooks() {
    Settings s = new Settings(reader, "Manage books");
    if (books.isEmpty()) s.item("Import your first book", "add", this::importBook);
    Catalog catalog = new Catalog(reader);
    for (String id : books)
      s.item(
          name(id) + "\n" + catalog.kind(id),
          Catalog.audio(id) ? "listen" : "book",
          () -> catalog.details(id));
    s.show();
  }

  private void open(String id) {
    dismiss();
    if (id.equals(reader.book)) return;
    if (id.equals("sample")) reader.sample();
    else reader.load(id, null);
  }

  private void importBook() {
    reader.importBook();
  }

  private String name(String id) {
    return id.equals("sample")
        ? "Alice in Wonderland"
        : reader.prefs.getString("title" + id, "Untitled");
  }

  // A low-contrast engraving tinted from the actual cover.
  private final class Binding extends android.graphics.drawable.Drawable {
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final int color;
    final boolean single;

    Binding(int source, boolean single) {
      this.single = single;
      color = Style.blend(ui.surface, source, reader.ui.night ? .26f : .39f);
    }

    public void setAlpha(int a) {
      paint.setAlpha(a);
    }

    public void setColorFilter(ColorFilter f) {
      paint.setColorFilter(f);
    }

    public int getOpacity() {
      return PixelFormat.TRANSLUCENT;
    }

    public void getOutline(Outline outline) {
      outline.setRoundRect(getBounds(), dp(26));
    }

    public void draw(Canvas c) {
      int w = getBounds().width(), h = getBounds().height();
      if (w == 0 || h == 0) return;
      paint.setStyle(Paint.Style.FILL);
      paint.setShader(
          new LinearGradient(
              0, 0, w, h, color, Style.blend(color, ui.surface, .49f), Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, paint);
      paint.setShader(null);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(Math.max(1, dp(1) * .65f));
      paint.setColor(reader.ui.night ? 0x1cffffff : 0x1c673a22);
      float cx = single ? w * .5f : w * .22f, cy = single ? h * .29f : h * .52f;
      paint.setShader(
          new LinearGradient(
              0,
              0,
              single ? 0 : w * .45f,
              single ? h * .58f : 0,
              new int[] {paint.getColor(), paint.getColor(), 0},
              new float[] {0, .7f, 1},
              Shader.TileMode.CLAMP));
      for (int n = 0; n < 19; n++)
        c.drawCircle(cx, cy, (single ? w * .25f : w * .13f) + dp(n * 6), paint);
    }
  }

  private void feature(boolean single) {
    String id = reader.book;
    boolean sample = id.equals("sample");
    if (sample) {
      LinearLayout box = box(true);
      box.setPadding(dp(22), dp(24), dp(22), dp(26));
      box.setBackground(ui.round(ui.tint(), 28));
      box.addView(ui.text("Bring a book", 28, ui.ink, ui.display));
      gap(box, 10);
      box.addView(
          ui.text(
              "Choose an EPUB, an audiobook, or both to read along. You can pair them later, too.",
              16,
              ui.ink,
              Typeface.DEFAULT));
      gap(box, 20);
      box.addView(
          ui.pill(
              "Try Alice in Wonderland",
              "play",
              true,
              () -> {
                dismiss();
                reader.audio.alice();
              }));
      featured.addView(box, -1, -2);
      return;
    }
    android.content.res.Configuration config = reader.getResources().getConfiguration();
    boolean narrow = width < 370 || width < 340 * config.fontScale;
    boolean shortScreen = config.screenHeightDp < 440;
    LinearLayout card = box(single || narrow);
    card.setGravity(Gravity.CENTER);
    int inset = dp(narrow || shortScreen ? 12 : 18);
    card.setPadding(inset, single ? dp(30) : inset, inset, single ? dp(26) : inset);
    LinearLayout details = card;
    if (narrow) {
      details = box(false);
      card.addView(details, -1, -2);
    }
    card.setOnClickListener(v -> dismiss());
    card.setOnLongClickListener(
        v -> {
          new Catalog(reader).details(id);
          return true;
        });
    card.setClipToOutline(true);
    featured.addView(card, -1, -2);
    Cover cover = new Cover(reader);
    int h =
        single
            ? Math.min(
                320, Math.round(reader.getResources().getConfiguration().screenHeightDp * .33f))
            : narrow
                ? Math.round(width * .39f)
                : shortScreen ? 154 : Math.min(194, (int) (width * .44f));
    cover.palette = color -> card.setBackground(new Binding(color, single));
    card.setBackground(new Binding(ui.tint(), single));
    details.addView(cover, dp((int) (h * .7f)), dp(h));
    gap(details, single ? 25 : narrow ? 12 : 18);
    LinearLayout info = box(true);
    if (single) {
      info.setGravity(Gravity.CENTER);
      card.addView(info, -1, -2);
    } else details.addView(info, weight());
    TextView kicker =
        ui.text(
            new Catalog(reader).kind(id).toUpperCase(Locale.ROOT), 11, ui.primary(), Style.medium);
    kicker.setLetterSpacing(.12f);
    if (narrow) kicker.setVisibility(View.GONE);
    if (single) kicker.setGravity(Gravity.CENTER);
    info.addView(kicker);
    gap(info, 9);
    TextView title =
        ui.text(name(id), single ? 28 : narrow ? 17 : 21, reader.ui.ink, Typeface.SERIF);
    title.setMaxLines(3);
    title.setEllipsize(TextUtils.TruncateAt.END);
    if (single) title.setGravity(Gravity.CENTER);
    info.addView(title);
    gap(info, 5);
    TextView author = ui.text("", narrow ? 14 : 17, reader.ui.ink, ui.italic);
    author.setMaxLines(2);
    if (single) author.setGravity(Gravity.CENTER);
    info.addView(author);
    cover.bind(id, author);
    if (!sample) {
      gap(info, 13);
      LinearLayout progress = box(false);
      int percent = reader.percent();
      FrameLayout track = new FrameLayout(reader);
      track.setBackground(ui.round(reader.ui.night ? 0x30ffffff : 0x20101412, 4));
      View fill = new View(reader);
      fill.setBackground(ui.round(ui.primary(), 4));
      track.addView(fill, 0, -1);
      track.addOnLayoutChangeListener(
          (v, l, t, right, b, ol, ot, or, ob) -> {
            int w = (right - l) * percent / 100;
            if (fill.getLayoutParams().width != w)
              fill.setLayoutParams(new FrameLayout.LayoutParams(w, -1));
          });
      progress.addView(track, new LinearLayout.LayoutParams(0, dp(5), 1));
      gap(progress, 9);
      progress.addView(ui.text(percent + "%", 13, ui.muted, Style.medium));
      info.addView(progress, single ? dp(Math.min(208, width - 80)) : -1, -2);
    }
    gap(narrow ? card : info, shortScreen ? 10 : 16);
    LinearLayout actions = box(false);
    TextView read =
        ui.pill(
            Catalog.audio(id) ? "Open" : reader.pos == 0 ? "Read" : "Resume",
            null,
            true,
            this::dismiss);
    read.setMaxLines(1);
    read.setAutoSizeTextTypeUniformWithConfiguration(
        11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    actions.addView(read, new LinearLayout.LayoutParams(0, dp(48), 1));
    gap(actions, 8);
    Runnable listen =
        () -> {
          dismiss();
          reader.play.performClick();
        };
    if (single || narrow) {
      TextView audio = ui.pill(reader.running ? "Pause" : "Listen", null, false, listen);
      ui.action(audio, ui.surface, 26, listen);
      audio.setMaxLines(1);
      audio.setAutoSizeTextTypeUniformWithConfiguration(
          11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
      actions.addView(audio, new LinearLayout.LayoutParams(0, dp(48), 1));
    } else {
      ImageButton audio =
          ui.icon(
              reader.running ? "pause" : "listen",
              reader.running ? "Pause" : "Listen",
              false,
              listen);
      ui.action(audio, ui.surface, 26, listen);
      actions.addView(audio);
    }
    actions.addView(
        ui.icon("more", "Book details", false, () -> new Catalog(reader).details(id)),
        dp(48),
        dp(48));
    if (narrow) card.addView(actions, -1, -2);
    else
      info.addView(
          actions, single ? Math.min(dp(300), dp(width - 80)) : width > 540 ? dp(320) : -1, -2);
  }

  private void update() {
    String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
    boolean home = group.isEmpty() && search.getVisibility() != View.VISIBLE;
    Set<String> members = reader.prefs.getStringSet("group:" + group, Collections.emptySet());
    results.clear();
    for (String id : books) {
      if (home && id.equals(reader.book)) continue;
      if (home && id.equals("sample") && books.size() > 1) continue;
      if (!group.isEmpty() && !members.contains(id)) continue;
      if ((name(id) + " " + reader.prefs.getString("author:" + id, ""))
          .toLowerCase(Locale.ROOT)
          .contains(query)) results.add(id);
    }
    featured.removeAllViews();
    if (home) {
      android.content.res.Configuration config = reader.getResources().getConfiguration();
      boolean stacked =
          width >= 370
              && width >= 340 * config.fontScale
              && results.isEmpty()
              && config.screenHeightDp >= 620
              && width < 610;
      feature(stacked);
    } else if (results.isEmpty()) {
      TextView empty =
          ui.text(
              query.isEmpty() ? "No books in this group" : "No matching books",
              17,
              ui.muted,
              Typeface.DEFAULT);
      empty.setGravity(Gravity.CENTER);
      empty.setPadding(0, dp(32), 0, dp(32));
      featured.addView(empty, -1, -2);
    }
    controls.setVisibility(home && results.isEmpty() ? View.GONE : View.VISIBLE);
    filter.setText(group.isEmpty() ? (home ? "On your shelf" : "All books") : group + " ▾");
    edit.setText(group.isEmpty() ? "Groups" : "Edit group");
    adapter.notifyDataSetChanged();
    shelf.setSelection(0);
  }

  private void chooseGroup() {
    groups.sort(String.CASE_INSENSITIVE_ORDER);

    Settings s = new Settings(reader, "Groups");
    s.item("New group", "add", () -> manage(""));
    s.item(
        "All books",
        "book",
        () -> {
          group = "";
          update();
        });
    for (String g : groups)
      s.item(
          g,
          "chapters",
          () -> {
            group = g;
            update();
          });
    s.show();
  }

  private void manage(String current) {
    boolean create = current.isEmpty();
    Settings s = new Settings(reader, create ? "New group" : "Edit group");
    EditText input = s.field("Group name", current);
    input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(50)});
    Set<String> members =
        new HashSet<>(reader.prefs.getStringSet("group:" + current, Collections.emptySet()));
    TextView problem = ui.text("", 14, ui.error, Style.medium);
    problem.setVisibility(View.GONE);
    s.add(problem);
    s.submit(
        create ? "Create group" : "Save group",
        input,
        () -> {
          String next = input.getText().toString().trim();
          if (next.isEmpty()
              || next.equalsIgnoreCase("All books")
              || groups.stream().anyMatch(g -> !current.equals(g) && next.equalsIgnoreCase(g))) {
            problem.setText(next.isEmpty() ? "Enter a group name" : "That name is already in use");
            problem.setVisibility(View.VISIBLE);
            s.focus(input);
            return;
          }
          groups.remove(current);
          groups.add(next);
          reader
              .prefs
              .edit()
              .remove("group:" + current)
              .putStringSet("group:" + next, members)
              .apply();
          group = next;
          s.dismiss();
          search.setText("");
          update();
        });
    if (!create)
      s.item(
          "Delete group",
          "delete",
          ui.error,
          () -> {
            Settings d = new Settings(reader, "Delete group?");
            d.label("Remove “" + current + "”? All books stay in your library.");
            d.item(
                "Delete group",
                "delete",
                ui.error,
                () -> {
                  reader.prefs.edit().remove("group:" + current).apply();
                  groups.remove(current);
                  group = "";
                  update();
                });
            d.item("Cancel", null, () -> {});
            d.show();
          });
    s.label(books.isEmpty() ? "Add books after importing." : "Books in this group");
    for (String id : books)
      s.check(
          name(id),
          members.contains(id),
          on -> {
            if (on) members.add(id);
            else members.remove(id);
          });
    s.show();
    if (create) s.focus(input);
  }
}
