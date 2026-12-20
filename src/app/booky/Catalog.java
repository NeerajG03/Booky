package app.booky;

import android.content.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** Library mutations use one preference edit. Recordings retain their private key across moves. */
final class Catalog {
  final Reader r;
  final SharedPreferences p;

  Catalog(Reader reader) {
    r = reader;
    p = r.prefs;
  }

  static boolean audio(String id) {
    return id.startsWith("listen-");
  }

  static String standalone(JSONObject sound) {
    return "listen-" + sound.optString("key");
  }

  String title(String id) {
    return p.getString("title" + id, "Untitled");
  }

  boolean paired(String id) {
    return p.contains("paired:" + id);
  }

  String kind(String id) {
    return audio(id) ? "Audiobook" : paired(id) ? "Read along" : "EPUB";
  }

  List<String> keys(String prefix) {
    List<String> result = new ArrayList<>();
    for (String key : p.getAll().keySet())
      if (key.startsWith(prefix) && !key.equals("titlesample"))
        result.add(key.substring(prefix.length()));
    result.sort(String.CASE_INSENSITIVE_ORDER);
    return result;
  }

  void groups(SharedPreferences.Editor edit, String from, String to, boolean retain) {
    for (String group : keys("group:")) {
      String key = "group:" + group;
      Set<String> members = new HashSet<>(p.getStringSet(key, Collections.emptySet()));
      if (!members.contains(from)) continue;
      if (!retain) members.remove(from);
      if (to != null) members.add(to);
      edit.putStringSet(key, members);
    }
  }

  void forget(SharedPreferences.Editor e, String id) {
    for (String k : p.getAll().keySet())
      if (k.startsWith(id) || k.startsWith("prep:" + id + ":")) e.remove(k);
    e.remove("title" + id)
        .remove("author:" + id)
        .remove("paired:" + id)
        .remove("pausedMatch:" + id)
        .remove("completeMatch:" + id);
    if (id.equals(Audiobooks.ALICE)) e.remove("aliceDetached");
    Cover.invalidate(r, id);
  }

  void reload(String target) {
    if (r.shelf != null) r.shelf.dismiss();
    r.hidden = false;
    r.showShelf = true;
    if (target == null) {
      List<String> ids = keys("title");
      target = ids.isEmpty() ? "sample" : ids.get(0);
    }
    if (target.equals("sample")) r.sample();
    else r.load(target, null);
  }

  void details(String id) {
    Settings s = new Settings(r, "Book details");
    s.label(kind(id) + "   ·   " + title(id));
    s.item("Edit details & groups", "book", () -> edit(id));
    if (!paired(id) || audio(id))
      s.item(audio(id) ? "Add EPUB" : "Add audiobook", "add", () -> new Imports(r).attach(id));
    else {
      s.item(
          "Separate into two books", "chapters", () -> change(id, "Separate books", false, false));
      s.item("Remove EPUB", "book", s.ui.error, () -> change(id, "Remove EPUB", true, false));
      s.item(
          "Remove audiobook",
          "listen",
          s.ui.error,
          () -> change(id, "Remove audiobook", false, true));
    }
    s.item("Delete book", "delete", s.ui.error, () -> change(id, "Delete book", true, true));
    s.show();
  }

  void edit(String id) {
    Settings s = new Settings(r, "Edit book");
    EditText name = s.field("Title", title(id)),
        author = s.field("Author", p.getString("author:" + id, ""));
    Map<String, Set<String>> changes = new HashMap<>();
    if (!keys("group:").isEmpty()) s.label("Groups");
    for (String g : keys("group:")) {
      Set<String> set = new HashSet<>(p.getStringSet("group:" + g, Collections.emptySet()));
      changes.put(g, set);
      s.check(
          g,
          set.contains(id),
          on -> {
            if (on) set.add(id);
            else set.remove(id);
          });
    }
    s.submit(
        "Save changes",
        author,
        () -> {
          String value = name.getText().toString().trim();
          if (value.isEmpty()) {
            name.setError("Enter a title");
            return;
          }
          SharedPreferences.Editor e =
              p.edit()
                  .putString("title" + id, value)
                  .putString("author:" + id, author.getText().toString().trim());
          changes.forEach((g, set) -> e.putStringSet("group:" + g, set));
          e.apply();
          Cover.invalidate(r, id);
          s.dismiss();
          if (id.equals(r.book)) {
            r.bookChrome();
            if (r.solo != null) r.solo.bind();
          }
          if (r.shelf != null) r.shelf.rebind();
        });
    s.show();
  }

  void change(String id, String verb, boolean epub, boolean audio) {
    Settings s = new Settings(r, verb + "?");
    s.label(title(id));
    s.label(
        epub && audio
            ? "Delete this book, its Booky copies, progress and offline data?"
            : epub
                ? "Keep the audiobook and listening position. Delete Booky’s EPUB copy and reading"
                    + " data?"
                : audio
                    ? "Keep the EPUB and your page. Delete Booky’s recording, listening position"
                        + " and word timings?"
                    : "Keep both formats and their positions as separate entries. Pair them again"
                        + " to rebuild word timings.");
    s.label("Your original files stay untouched.");
    s.item(
        verb,
        epub || audio ? "delete" : "chapters",
        epub || audio ? s.ui.error : s.ui.accent,
        () -> {
          Settings pending = new Settings(r, "Updating library");
          pending.label("Finishing any work on this book…");
          pending.setCancelable(false);
          pending.show();
          if (id.equals(r.book)) {
            r.remember();
            r.stop();
          }
          if (RecordingService.queued != null && id.equals(RecordingService.queued.id))
            RecordingService.queued = null;
          RecordingService session = RecordingService.live;
          if (session != null && session.audio != null && session.audio.id.equals(id))
            session.close();
          drain(id, pending, epub, audio);
        });
    s.item("Cancel", null, () -> {});
    s.show();
  }

  void drain(String id, Settings pending, boolean epub, boolean audio) {
    if (r.isDestroyed()) return;
    PairService.Job job = PairService.forBook(id);
    if (job != null) PairService.cancel(id);
    boolean preparing = Preparation.active.startsWith("prep:" + id + ":");
    if (preparing) Preparation.pause = true;
    if (job != null || preparing) {
      r.handler.postDelayed(() -> drain(id, pending, epub, audio), 100);
      return;
    }
    pending.dismiss();
    try {
      JSONObject sound = paired(id) ? new JSONObject(p.getString("paired:" + id, "")) : null;
      SharedPreferences.Editor e = p.edit();
      String replacement = epub ? null : id;
      if (sound != null) {
        String key = sound.getString("key");
        if (!key.matches("audio-[a-zA-Z0-9-]+")) throw new IOException();
        if (!audio) {
          String other = standalone(sound);
          int ms = p.getInt(id + "audioTime", 0);
          e.putString("title" + other, title(id))
              .putString("author:" + other, p.getString("author:" + id, ""))
              .putString("paired:" + other, sound.toString())
              .putInt(other + "audioTime", ms)
              .putInt(other + "percent", percent(sound, ms));
          groups(e, id, other, !epub);
          if (epub) replacement = other;
        }
        e.remove("paired:" + id)
            .remove(id + "audioTime")
            .remove("completeMatch:" + id)
            .remove("pausedMatch:" + id);
        if (id.equals(Audiobooks.ALICE)) e.putBoolean("aliceDetached", true);
        r.io.execute(
            () -> {
              for (int i = 0; i < sound.optJSONArray("lengths").length(); i++)
                Alignment.clear(r, key + "-" + i);
              if (audio) erase(new File(r.getFilesDir(), key));
            });
      }
      if (epub) {
        if (audio) groups(e, id, null, false);
        forget(e, id);
        if (!audio(id)) {
          r.io.execute(
              () -> {
                new File(r.getFilesDir(), id).delete();
                erase(new File(r.getNoBackupFilesDir(), "narration-v2/" + id));
              });
        }
      }
      if (id.equals(r.book)) {
        r.audio.current = null;
        r.book = "sample";
        r.rows = new ArrayList<>();
        e.putString("current", replacement == null ? "sample" : replacement);
      } else replacement = r.book;
      e.apply();
      if (r.book.equals(replacement) && r.shelf != null) r.shelf.rebind();
      else reload(replacement);
    } catch (Exception ex) {
      r.message("Couldn’t update this book.");
    }
  }

  static int percent(JSONObject json, int ms) {
    long total = 0;
    JSONArray lengths = json.optJSONArray("lengths");
    for (int i = 0; i < lengths.length(); i++) total += lengths.optInt(i);
    return (int) Math.min(100, ms * 100L / Math.max(total, 1));
  }

  static void erase(File f) {
    File[] children = f.listFiles();
    if (children != null) for (File child : children) erase(child);
    f.delete();
  }
}
