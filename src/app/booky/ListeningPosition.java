package app.booky;

import android.app.*;
import java.util.regex.*;

final class ListeningPosition {
  private final Reader r;
  int seek, from;
  boolean saved;
  private long lastSaved;

  void checkpoint() {
    if (android.os.SystemClock.elapsedRealtime() - lastSaved >= 3000) store();
  }

  ListeningPosition(Reader reader) {
    r = reader;
  }

  void choose(int paragraph, int at) {
    Pages.Paragraph p = r.pages.paragraphs.get(paragraph);
    Matcher words = Pattern.compile("[\\p{L}\\p{N}]+(?:['’\\-][\\p{L}\\p{N}]+)*").matcher(p.text);
    int start = 0;
    while (words.find()) {
      start = words.start();
      if (words.end() >= at) break;
    }
    int row = r.pages.passage(paragraph, start);
    int relative = start - r.pages.offset.get(row);
    if (relative < 0 || relative >= r.rows.get(row).length()) return;
    String preview = p.text.substring(start, Math.min(start + 88, p.text.length()));
    if (r.running) r.pause();
    Settings.confirm(
        r,
        preview + (start + 88 < p.text.length() ? "…" : ""),
        () -> {
          r.stop();
          r.pos = row;
          r.offset = relative;
          r.rangeEnd = relative;
          while (r.rangeEnd < r.rows.get(row).length()
              && !Character.isWhitespace(r.rows.get(row).charAt(r.rangeEnd))) r.rangeEnd++;
          r.start(null);
        });
  }

  void clear() {
    saved = false;
    seek = from = 0;
    r.prefs.edit().remove(r.book + "listenRow").apply();
  }

  void store() {
    if (r.demo != null || r.rows.isEmpty() || r.pos >= r.rows.size()) return;
    lastSaved = android.os.SystemClock.elapsedRealtime();
    int ms = 0;
    if (r.player != null)
      try {
        ms = r.player.getCurrentPosition();
      } catch (IllegalStateException ignored) {
      }
    saved = true;
    r.prefs
        .edit()
        .putInt(r.book + "listenRow", r.pos)
        .putInt(r.book + "listenChar", r.offset)
        .putInt(r.book + "listenFrom", from)
        .putInt(r.book + "listenMs", ms)
        .putString(r.book + "listenVoice", r.voiceName())
        .apply();
  }

  void restore() {
    int row = r.prefs.getInt(r.book + "listenRow", -1);
    saved = row == r.pos;
    seek = 0;
    if (!saved) return;
    r.offset = Math.min(r.rows.get(row).length() - 1, r.prefs.getInt(r.book + "listenChar", 0));
    if (r.voiceName().equals(r.prefs.getString(r.book + "listenVoice", ""))) {
      seek = r.prefs.getInt(r.book + "listenMs", 0);
      if (seek > 0) from = Math.min(r.offset, r.prefs.getInt(r.book + "listenFrom", 0));
    }
  }
}
