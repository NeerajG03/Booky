package app.booky;

import android.content.*;
import android.media.*;
import android.net.Uri;
import java.io.*;
import java.util.*;
import org.json.*;

/** One continuous clock over one or more original audio files. */
final class Recording {
  final String id, key, label;
  final String[] paths;
  final int[] starts;
  final Mp3Index[] frames;
  final int duration;
  final Alignment.Map[] maps;
  final ArrayList<String> rows;
  final File dir;

  Recording(Context c, String book, ArrayList<String> text, JSONObject json) throws Exception {
    id = book;
    rows = text;
    key = json.getString("key");
    label = json.getString("label");
    dir = new File(c.getFilesDir(), key);
    JSONArray lengths = json.getJSONArray("lengths");
    int count = lengths.length();
    paths = new String[count];
    frames = new Mp3Index[count];
    maps = new Alignment.Map[count];
    starts = new int[count];
    int total = 0;
    for (int i = 0; i < count; i++) {
      starts[i] = total;

      paths[i] = new File(dir, "audio" + i).getPath();
      frames[i] = Mp3Index.read(paths[i]);
      total = Math.addExact(total, frames[i] == null ? lengths.getInt(i) : frames[i].duration());
      maps[i] = Catalog.audio(id) ? Alignment.empty() : Alignment.load(c, mapId(i), rows);
    }
    duration = total;
  }

  String mapId(int part) {
    return key + "-" + part;
  }

  int part(int time) {
    int index = Arrays.binarySearch(starts, time);
    return index < 0 ? Math.max(0, -index - 2) : index;
  }

  Alignment.Word word(int time) {
    int i = part(time);
    return maps[i].at(time - starts[i]);
  }

  int seek(int row, int offset) {
    for (int i = 0; i < maps.length; i++) {
      int at = maps[i].seek(row, offset);
      if (at >= 0) return starts[i] + at;
    }
    return -1;
  }

  // A touch on a missing name must not silently play a different word.
  int seekWord(int row, int at) {
    String text = rows.get(row);
    if (at < 0 || at > text.length()) return -1;
    if (at > 0 && (at == text.length() || !Character.isLetterOrDigit(text.charAt(at)))) at--;
    for (int i = 0; i < maps.length; i++) {
      int ms = maps[i].seek(row, at);
      if (ms < 0) continue;
      Alignment.Word w = maps[i].at(ms);
      if (w != null && w.row == row && w.start <= at && at < w.end) return starts[i] + ms;
    }
    return -1;
  }

  int first() {
    for (int i = 0; i < maps.length; i++)
      if (!maps[i].words.isEmpty()) return starts[i] + maps[i].words.get(0).startMs;
    return -1;
  }

  boolean complete() {
    for (Alignment.Map m : maps) if (!m.complete) return false;
    return true;
  }

  String state() {
    if (Catalog.audio(id)) return "Audiobook";
    if (PairService.forBook(id) != null) return PairService.forBook(id).progress;
    if (!complete()) return "Matching paused";
    return first() < 0 ? "No text matched" : "Ready";
  }

  void store(SharedPreferences prefs, int ms) {
    Alignment.Word w = word(ms);
    SharedPreferences.Editor edit = prefs.edit().putInt(id + "audioTime", ms).remove(id + "anchor");
    if (Catalog.audio(id)) edit.putInt(id + "percent", (int) (ms * 100L / duration));
    if (w != null)
      edit.putInt(id + "pos", w.row)
          .putInt(id + "percent", 100 * w.row / Math.max(1, rows.size() - 1));
    edit.apply();
  }

  static Recording read(Context c, String id, ArrayList<String> rows) throws Exception {
    String json = c.getSharedPreferences("reader", 0).getString("paired:" + id, null);
    if (json == null) return null;
    return new Recording(c, id, rows, new JSONObject(json));
  }

  static void copy(InputStream source, File file) throws IOException {
    try (InputStream in = source;
        FileOutputStream out = new FileOutputStream(file)) {
      if (in == null) throw new IOException();
      byte[] buf = new byte[131072];
      for (int n; (n = in.read(buf)) != -1; ) {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        out.write(buf, 0, n);
      }
    }
  }

  static Recording attach(
      Context c, String id, ArrayList<String> rows, String label, ArrayList<Uri> files)
      throws Exception {
    String key = "audio-" + UUID.randomUUID();
    File folder = new File(c.getFilesDir(), key);
    if (!folder.mkdir()) throw new IOException();
    boolean success = false;
    try {
      JSONArray lengths = new JSONArray();
      for (int i = 0; i < files.size(); i++) {
        File target = new File(folder, "audio" + i);
        Uri uri = files.get(i);
        copy(
            uri == null
                ? c.getAssets().open("kara-ch1.mp3")
                : c.getContentResolver().openInputStream(uri),
            target);
        MediaMetadataRetriever meta = new MediaMetadataRetriever();
        try {
          meta.setDataSource(target.getPath());
          int duration =
              Integer.parseInt(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
          if (duration <= 0
              || meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null)
            throw new IOException();
          lengths.put(duration);
        } finally {
          meta.release();
        }
      }
      JSONObject json =
          new JSONObject().put("key", key).put("label", label).put("lengths", lengths);
      Recording result = new Recording(c, id, rows, json);
      c.getSharedPreferences("reader", 0)
          .edit()
          .putString("paired:" + id, json.toString())
          .remove(id + "audioTime")
          .remove(id + "listenRow")
          .apply();
      success = true;
      return result;
    } finally {
      if (!success) deleteFiles(folder);
    }
  }

  private static void deleteFiles(File dir) {
    File[] files = dir.listFiles();
    if (files != null) for (File f : files) f.delete();
    dir.delete();
  }

  void remove(Context c) {
    deleteFiles(dir);
    for (int i = 0; i < maps.length; i++) Alignment.clear(c, mapId(i));
  }
}
