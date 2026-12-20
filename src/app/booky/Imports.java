package app.booky;

import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.media.*;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.widget.*;
import java.io.*;
import java.security.*;
import java.util.*;
import org.json.*;

/** Validate and stage the complete selection before publishing any library entries. */
final class Imports {
  final Reader r;
  final Catalog books;
  final SharedPreferences p;
  final Map<String, Part> texts = new LinkedHashMap<>();
  final List<Part> tracks = new ArrayList<>();
  final Set<String> hashes = new HashSet<>();
  File stage;
  String target, existing;
  volatile boolean cancelled;
  boolean published;
  Settings dialog;

  Imports(Reader r) {
    this.r = r;
    p = r.prefs;
    books = new Catalog(r);
  }

  void attach(String id) {
    Settings s = Settings.audiobook(r, Catalog.audio(id) ? "Add EPUB" : "Add audiobook");
    s.label(books.title(id));
    s.item("Choose files", "add", () -> pick(id));
    List<String> candidates = candidates(!Catalog.audio(id));
    if (!candidates.isEmpty()) s.label("From your library");
    for (String other : candidates)
      s.item(
          books.title(other),
          Catalog.audio(other) ? "listen" : "book",
          () -> {
            existing = Catalog.audio(id) ? id : other;
            confirm(Catalog.audio(id) ? other : id);
          });
    s.show();
  }

  List<String> candidates(boolean sound) {
    List<String> ids = books.keys("title");
    ids.removeIf(
        id ->
            sound != Catalog.audio(id)
                || !sound && (books.paired(id) || PairService.forBook(id) != null));
    ids.sort(Comparator.comparing(books::title, String.CASE_INSENSITIVE_ORDER));
    return ids;
  }

  void pick(String id) {
    r.importTarget = id;
    try {
      r.startActivityForResult(
          new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .setType("*/*")
              .addCategory(Intent.CATEGORY_OPENABLE)
              .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true),
          1);
    } catch (ActivityNotFoundException e) {
      r.message("No file picker available.");
    }
  }

  static class Part {
    File file;
    String hash, name, title, author = "", album = "", sort;
    int length;
  }

  void receive(Intent data, String id) {
    target = id;
    Set<Uri> uris = new LinkedHashSet<>();
    if (data.getData() != null) uris.add(data.getData());
    ClipData clip = data.getClipData();
    if (clip != null)
      for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
    uris.remove(null);
    if (uris.isEmpty()) return;
    Settings wait = new Settings(r, "Checking files");
    TextView progress = r.ui.text("Opening…", 16, r.ui.ink, Style.medium);
    wait.add(progress);
    wait.add(
        new ProgressBar(r, null, android.R.attr.progressBarStyleHorizontal) {
          {
            setIndeterminate(true);
          }
        });
    wait.setOnDismissListener(d -> cancelled = true);
    wait.show();
    r.io.execute(
        () -> {
          String problem = null;
          try {
            stage =
                java.nio.file.Files.createTempDirectory(r.getCacheDir().toPath(), "selection-")
                    .toFile();
            int number = 0;
            for (Uri u : uris) {
              String label = "Checking file " + (++number) + " of " + uris.size();
              r.handler.post(() -> progress.setText(label));
              Part part = inspect(u, number);
              if (!hashes.add(part.hash)) {
                part.file.delete();
                continue;
              }
              if (part.length == 0) texts.put(part.hash, part);
              else tracks.add(part);
            }
            tracks.sort(Comparator.comparing(a -> a.sort));
            if (!tracks.isEmpty()) duplicates();
            if (target != null
                && (Catalog.audio(target)
                    ? texts.size() != 1 || !tracks.isEmpty()
                    : tracks.isEmpty() || !texts.isEmpty()))
              throw new ImportError(
                  "Choose only " + (Catalog.audio(target) ? "one EPUB." : "the audiobook files."));
          } catch (Exception ex) {
            problem =
                ex instanceof ImportError
                    ? ex.getMessage()
                    : "Choose a readable EPUB, MP3 or M4B. Check storage and try again.";
          }
          String error = problem;
          r.handler.post(
              () -> {
                if (r.isDestroyed() || cancelled || !wait.isShowing()) {
                  clean();
                  return;
                }
                wait.setOnDismissListener(null);
                wait.dismiss();
                if (error != null) {
                  clean();
                  r.message(error);
                  return;
                }
                review();
              });
        });
  }

  static final class ImportError extends IOException {
    ImportError(String message) {
      super(message);
    }
  }

  static String meta(MediaMetadataRetriever m, int field, String fallback) {
    String value = m.extractMetadata(field);
    return value == null || value.trim().isEmpty() ? fallback : value.trim();
  }

  static String order(String name) {
    java.util.regex.Matcher m =
        java.util.regex.Pattern.compile("[0-9]+").matcher(name.toLowerCase(Locale.ROOT));
    StringBuffer out = new StringBuffer();
    while (m.find())
      m.appendReplacement(
          out, String.format(Locale.ROOT, "%020d", new java.math.BigInteger(m.group())));
    return m.appendTail(out).toString();
  }

  String digest(InputStream input, File out) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    try (InputStream in = input;
        FileOutputStream stream = out == null ? null : new FileOutputStream(out)) {
      byte[] buf = new byte[131072];
      for (int n; (n = in.read(buf)) != -1; ) {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        digest.update(buf, 0, n);
        if (stream != null) stream.write(buf, 0, n);
      }
    }
    // Retain the double digest used by earlier imports.
    byte[] hash = digest.digest(digest.digest());
    StringBuilder hex = new StringBuilder();
    for (byte b : hash) hex.append(String.format(Locale.ROOT, "%02x", b));
    return hex.toString();
  }

  Part inspect(Uri uri, int index) throws Exception {
    Part part = new Part();
    part.file = new File(stage, "part" + index);
    part.name = "Track " + index;
    try (Cursor c =
        r.getContentResolver()
            .query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst() && !c.isNull(0)) part.name = c.getString(0);
    } catch (Exception ignored) {
    }
    part.sort = order(part.name);
    part.hash = digest(r.getContentResolver().openInputStream(uri), part.file);
    try (DataInputStream in = new DataInputStream(new FileInputStream(part.file))) {
      if (in.readInt() == 0x504b0304) {
        if (part.file.length() > 150000000)
          throw new ImportError("EPUB files must be smaller than 150 MB.");
        Book b = new Book(part.file);
        part.title = b.title;
        part.author = new Jacket(part.file).author;
        File alice = new File(r.getFilesDir(), Audiobooks.ALICE);
        if (!p.contains("title" + part.hash)
            && alice.length() == part.file.length()
            && part.hash.equals(digest(new FileInputStream(alice), null)))
          part.hash = Audiobooks.ALICE;
        return part;
      }
    }
    MediaMetadataRetriever m = new MediaMetadataRetriever();
    try {
      m.setDataSource(part.file.getPath());
      part.length = Integer.parseInt(meta(m, MediaMetadataRetriever.METADATA_KEY_DURATION, "0"));
      if (part.length <= 0
          || m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null
          || m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != null)
        throw new IOException();
      part.title =
          meta(
              m,
              MediaMetadataRetriever.METADATA_KEY_TITLE,
              part.name.replaceFirst("[.][^.]+$", ""));
      part.album = meta(m, MediaMetadataRetriever.METADATA_KEY_ALBUM, "");
      part.author =
          meta(
              m,
              MediaMetadataRetriever.METADATA_KEY_AUTHOR,
              meta(m, MediaMetadataRetriever.METADATA_KEY_ARTIST, ""));
      String track = meta(m, MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER, "").split("/")[0];
      if (!track.isEmpty())
        part.sort =
            order(
                meta(m, MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER, "1")
                    + "-"
                    + track
                    + "-"
                    + part.name);
      if (tracks.isEmpty()) {
        byte[] bytes = m.getEmbeddedPicture();
        if (bytes != null) {
          BitmapFactory.Options opts = new BitmapFactory.Options();
          opts.inJustDecodeBounds = true;
          BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
          opts.inJustDecodeBounds = false;
          opts.inSampleSize = 1;
          while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 1200)
            opts.inSampleSize *= 2;
          Bitmap image = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
          if (image != null)
            try (FileOutputStream stream = new FileOutputStream(new File(stage, "cover.jpg"))) {
              image.compress(Bitmap.CompressFormat.JPEG, 90, stream);
            }
        }
      }
    } finally {
      m.release();
    }
    return part;
  }

  void duplicates() throws Exception {
    long total = 0;
    for (Part part : tracks) total += part.length;
    if (total > Integer.MAX_VALUE)
      throw new ImportError("This recording is too long. Import smaller volumes separately.");
    for (String id : books.keys("paired:")) {
      JSONObject json = new JSONObject(p.getString("paired:" + id, ""));
      JSONArray digests = json.optJSONArray("hashes");
      int count = json.getJSONArray("lengths").length(), hits = 0;
      File dir = new File(r.getFilesDir(), json.getString("key"));
      for (int i = 0; i < count; i++) {
        File f = new File(dir, "audio" + i);
        String hash = digests == null ? null : digests.optString(i);
        for (Part part : tracks)
          if (part.file.length() == f.length()) {
            if (hash == null) hash = digest(new FileInputStream(f), null);
            if (hash.equals(part.hash)) {
              hits++;
              break;
            }
          }
      }
      if (hits == 0) continue;
      if (hits != count || count != tracks.size())
        throw new ImportError(
            "Some chapters already belong to “"
                + books.title(id)
                + "”. Choose a single complete recording.");
      existing = id;
      return;
    }
  }

  String title(String id) {
    return p.contains("title" + id) ? books.title(id) : texts.get(id).title;
  }

  String soundTitle() {
    if (existing != null) return books.title(existing);
    Part first = tracks.get(0);
    return first.album.isEmpty() ? first.title : first.album;
  }

  static String norm(String s) {
    return s.toLowerCase(Locale.ROOT)
        .replaceAll("\\b(unabridged|audiobook|chapter [0-9]+|part [0-9]+)\\b", "")
        .replaceAll("[^\\p{L}\\p{N}]", "");
  }

  void review() {
    if (existing != null && !Catalog.audio(existing)) {
      if (target != null && !target.equals(existing)) {
        r.message("This audiobook is already paired. Separate it in Book details first.");
        clean();
        return;
      }
      r.message("Audiobook already in your library.");
      commit(null);
      return;
    }
    if (target != null) {
      if (Catalog.audio(target)) {
        existing = target;
        confirm(texts.keySet().iterator().next());
      } else confirm(target);
      return;
    }
    boolean sound = !tracks.isEmpty();
    List<String> choices = candidates(!sound);
    if (sound) {
      for (String key : texts.keySet())
        if (!choices.contains(key) && !books.paired(key) && PairService.forBook(key) == null)
          choices.add(0, key);
    } else if (texts.size() != 1 || books.paired(texts.keySet().iterator().next())) choices.clear();
    String first = sound ? soundTitle() : title(texts.keySet().iterator().next());
    String normalized = norm(first);
    choices.sort(
        Comparator.comparingInt(
            key -> norm(title(key)).equals(normalized) ? 0 : texts.containsKey(key) ? 1 : 2));
    Settings s = Settings.audiobook(r, sound ? "Import audiobook" : "Import EPUB");
    dialog = s;
    s.setOnDismissListener(
        d -> {
          if (!published && dialog == s) clean();
        });
    s.label(first + (tracks.size() > 1 ? "  ·  " + tracks.size() + " chapters in order" : ""));
    if (!texts.isEmpty() && (sound || texts.size() > 1))
      for (Part part : texts.values()) s.label("EPUB  ·  " + title(part.hash));
    if (tracks.size() > 1) s.label(tracks.get(0).name + " → " + tracks.get(tracks.size() - 1).name);
    String add =
        choices.isEmpty()
            ? "Add to library"
            : texts.isEmpty() ? "Keep as audiobook" : sound ? "Keep separate" : "Keep as EPUB";
    if ((sound && existing != null && !Catalog.audio(existing))
        || (!sound && texts.size() == 1 && p.contains("title" + texts.keySet().iterator().next()))
        || sound && existing != null && texts.isEmpty()) add = "Open existing book";
    boolean selected =
        sound && texts.size() == 1 && choices.contains(texts.keySet().iterator().next());
    if (selected)
      s.add(
          r.ui.pill(
              "Pair selected files",
              "listen",
              true,
              () -> commit(texts.keySet().iterator().next())));
    s.add(r.ui.pill(add, null, !selected, () -> commit(null)));
    if (selected) choices.remove(texts.keySet().iterator().next());
    if (!choices.isEmpty())
      s.label(
          selected
              ? "Or pair with a different EPUB"
              : sound ? "Pair with an EPUB" : "Pair with an audiobook");
    for (String key : choices) {
      boolean recommended = normalized.length() >= 4 && norm(title(key)).equals(normalized);
      TextView v =
          r.ui.pill(
              (recommended ? "Suggested · " : "") + title(key),
              sound ? "book" : "listen",
              recommended && !selected,
              () -> {
                if (!sound) existing = key;
                commit(sound ? key : texts.keySet().iterator().next());
              });
      s.add(v);
    }
    s.show();
  }

  void confirm(String id) {
    if (books.paired(id) || PairService.forBook(id) != null) {
      r.message("This book already has a recording.");
      clean();
      return;
    }
    Settings s = Settings.audiobook(r, "Read along");
    dialog = s;
    s.setOnDismissListener(
        d -> {
          if (!published) clean();
        });
    s.label("EPUB  ·  " + title(id));
    s.label("Audio  ·  " + soundTitle());
    s.add(r.ui.pill("Pair and open", "listen", true, () -> commit(id)));
    s.show();
  }

  JSONObject buildRecording(List<File> moved) throws Exception {
    String key = "audio-" + UUID.randomUUID();
    File dest = new File(r.getFilesDir(), key);
    if (!dest.mkdir()) throw new IOException();
    moved.add(dest);
    JSONArray lengths = new JSONArray(), digests = new JSONArray();
    for (int i = 0; i < tracks.size(); i++) {
      Part part = tracks.get(i);
      if (!part.file.renameTo(new File(dest, "audio" + i))) throw new IOException();
      lengths.put(part.length);
      digests.put(part.hash);
    }
    new File(stage, "cover.jpg").renameTo(new File(dest, "cover.jpg"));
    return new JSONObject()
        .put("key", key)
        .put("lengths", lengths)
        .put("hashes", digests)
        .put(
            "label", soundTitle() + (tracks.size() > 1 ? " · " + tracks.size() + " chapters" : ""));
  }

  void commit(String pair) {
    if (published) return;
    List<File> moved = new ArrayList<>();
    try {
      if (pair != null && (books.paired(pair) || PairService.forBook(pair) != null))
        throw new IOException();
      SharedPreferences.Editor e = p.edit();
      String open = pair;
      for (Part part : texts.values()) {
        String id = part.hash;
        if (open == null) open = id;
        File dest = new File(r.getFilesDir(), id);
        if (!dest.exists()) {
          if (!part.file.renameTo(dest)) throw new IOException();
          moved.add(dest);
        }
        if (!p.contains("title" + id))
          e.putString("title" + id, part.title).putString("author:" + id, part.author);
      }
      if (existing != null && open == null) open = existing;
      if ((!tracks.isEmpty() && existing == null) || pair != null) {
        JSONObject json =
            existing == null
                ? buildRecording(moved)
                : new JSONObject(p.getString("paired:" + existing, ""));
        if (pair == null) {
          String key = Catalog.standalone(json);
          if (open == null) open = key;
          e.putString("title" + key, soundTitle())
              .putString("author:" + key, tracks.get(0).author)
              .putString("paired:" + key, json.toString());
        } else {
          if (existing != null) {
            if (!Catalog.audio(existing)) throw new IOException();
            if (r.book.equals(existing)) r.stop();
            int saved = p.getInt(existing + "audioTime", -1);
            if (saved >= 0) e.putInt(pair + "audioTime", saved);
            books.groups(e, existing, pair, false);
            books.forget(e, existing);
          }
          e.putString("paired:" + pair, json.toString())
              .remove("completeMatch:" + pair)
              .remove("pausedMatch:" + pair)
              .remove(pair + "listenRow");
        }
      }
      if (open == null) throw new IOException();
      published = true;
      e.putString("current", open).apply();
      if (dialog != null) dialog.dismiss();
      if (r.shelf != null) r.shelf.dismiss();
      r.hidden = false;
      r.load(open, null);
    } catch (Exception ex) {
      if (!published) for (File f : moved) Catalog.erase(f);
      if (dialog != null) dialog.dismiss();
      r.message("Couldn’t import the selection. Check available storage.");
    } finally {
      clean();
    }
  }

  void clean() {
    if (stage != null) Catalog.erase(stage);
  }
}
