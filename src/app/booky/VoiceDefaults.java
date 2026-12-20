package app.booky;

import android.content.SharedPreferences;

import static app.booky.VoiceCatalog.group;

final class VoiceDefaults {
  static int current(Reader r) {
    int fallback = r.narrator == GoogleVoices.ID && !r.google.britishSelected()
        ? 0 : Math.max(0, group(r.narrator));
    return r.prefs.getInt("voiceGroup", fallback);
  }

  static void remember(SharedPreferences.Editor edit, int voice) {
    int group = group(voice);
    if (group >= 0) edit.putInt("voiceGroup", group).putInt("voiceChoice" + group, voice);
  }

  static void settings(Reader r, boolean returnToPicker) {
    Settings s = new Settings(r, "More voice settings");
    int[] draft = {current(r)};
    s.label("Accent");
    s.choices(new String[] {"American", "British"}, draft[0] / 2,
        i -> draft[0] = 2 * i + draft[0] % 2);
    s.label("Voice");
    s.choices(new String[] {"Female", "Male"}, draft[0] % 2,
        i -> draft[0] = draft[0] / 2 * 2 + i);
    s.label("Applies to all books.");
    s.panel.addView(s.ui.pill("Save", null, true, () -> {
      int group = draft[0];
      int voice = r.prefs.getInt("voiceChoice" + group, VoiceCatalog.choices(group)[0]);
      if (group(voice) != group) voice = VoiceCatalog.choices(group)[0];
      if (group == current(r) && group(r.narrator) == group &&
          (r.narrator != GoogleVoices.ID || r.google.britishSelected())) voice = r.narrator;
      if (r.narrator != voice || !r.ai.isEmpty()) {
        r.stopForVoiceChange();
        Narration.selectLocal(r, voice);
      } else {
        SharedPreferences.Editor edit = r.prefs.edit();
        remember(edit, voice);
        edit.apply();
      }
      s.dismiss();
      if (returnToPicker) Settings.voices(r);
    }), -1, -2);
    s.show();
  }
}
