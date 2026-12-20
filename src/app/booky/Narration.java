package app.booky;

import android.app.AlertDialog;
import android.content.*;
import android.os.Build;
import android.speech.tts.Voice;
import android.view.*;
import android.widget.EditText;
import java.io.File;
import java.util.*;

final class Narration {
  static void menu(Reader r) {
    r.stopForVoiceChange();
    boolean local = r.ai.isEmpty();
    List<String> options =
        new ArrayList<>(
            Arrays.asList(
                (local ? "✓  " : "") + "Local · no uploads",
                (local ? "" : "✓  ") + "Cloud · OpenAI, paid"));
    boolean busy = !Preparation.active.isEmpty();
    String state = Preparation.summary(r);
    if (busy) options.add("Pause background preparation");
    else if (local && r.narrator >= 0) {
      if (!state.startsWith("Ready"))
        options.add(state.isEmpty() ? "Prepare audiobook offline" : "Resume preparation");
      if (Neural.folder(r, r.book, r.narrator).exists())
        options.add("Remove saved audio for this voice");
    }
    options.add("Android speech settings");
    r.choices(
        "Narration" + (state.isEmpty() || !local ? "" : "\n" + state),
        options,
        index -> {
          if (index == 0) Settings.voices(r);
          else if (index == 1) cloud(r);
          else if (index == options.size() - 1) device(r);
          else if (busy) {
            Preparation.pause = true;
            r.message("Stopping after the current passage.");
          } else if (options.get(index).startsWith("Remove")) remove(r);
          else prepare(r);
        });
  }

  static void selectLocal(Reader r, int index) {
    r.key = r.ai = "";
    r.narrator = index;
    SharedPreferences.Editor edit = r.prefs.edit().remove("cloudVoice").putInt("narrator", index);
    VoiceDefaults.remember(edit, index);
    edit.apply();
    r.refresh();
  }

  private static void device(Reader r) {
    List<String> names =
        new ArrayList<>(
            Arrays.asList(
                "Pace · " + r.prefs.getFloat("speed", 0.8f) + "×", "Android speech settings"));
    for (Voice v : r.installed) names.add(v.getLocale().getDisplayName() + "\n" + v.getName());
    r.choices(
        "Android voices",
        names,
        i -> {
          if (i == 0)
            r.choices(
                "Device pace",
                Arrays.asList("0.7×", "0.8×", "0.9×", "1×", "1.2×"),
                j -> {
                  float speed = new float[] {0.7f, 0.8f, 0.9f, 1f, 1.2f}[j];
                  r.prefs.edit().putFloat("speed", speed).apply();
                  r.speech.setSpeechRate(speed);
                });
          else if (i == 1) {
            try {
              r.startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
            } catch (Exception e) {
              r.message("Find text-to-speech in Android settings.");
            }
          } else {
            Voice voice = r.installed.get(i - 2);
            r.ready = r.speech.setVoice(voice) == 0;
            if (!r.ready) {
              r.message("This voice isn’t installed.");
              return;
            }
            r.prefs.edit().putString("voice", voice.getName()).apply();
            selectLocal(r, -1);
          }
        });
  }

  static void cloud(Reader r) {
    r.choices(
        "Cloud · OpenAI",
        Arrays.asList("Cedar", "Marin", "Coral", "Onyx", "Forget key and use Local"),
        i -> {
          if (i == 4) {
            selectLocal(r, Math.max(0, r.narrator));
            return;
          }
          EditText input = new EditText(r);
          input.setInputType(129);
          input.setHint("OpenAI API key · memory only");
          input.setSaveEnabled(false);
          input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
          AlertDialog dialog =
              new AlertDialog.Builder(r)
                  .setTitle("Enable paid cloud narration?")
                  .setMessage(
                      "When you play, Booky sends this passage and one ahead to OpenAI. API charges"
                          + " apply. Audio is cached privately. Your choice is saved across books."
                          + " The key stays in memory until you close the reader or choose Local.")
                  .setView(input)
                  .setNegativeButton("Cancel", null)
                  .setPositiveButton(
                      "Enable",
                      (d, w) -> {
                        String value = input.getText().toString().trim();
                        if (value.isEmpty()) {
                          r.message("A key is required. No change made.");
                          return;
                        }
                        r.key = value;
                        r.ai = new String[] {"cedar", "marin", "coral", "onyx"}[i];
                        r.prefs.edit().putString("cloudVoice", r.ai).apply();
                        r.refresh();
                      })
                  .create();
          dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
          dialog.show();
        });
  }

  private static void prepare(Reader r) {
    int voice = r.narrator;
    String book = r.book;
    new AlertDialog.Builder(r)
        .setTitle("Prepare with " + Neural.NAMES[voice] + "?")
        .setMessage(
            "Booky will keep working in the background. Long books may take hours. Allow about 175"
                + " MB per hour of audio. You can listen as it prepares or pause from Voice."
                + " Nothing is uploaded.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Prepare",
            (d, w) -> {
              if (Build.VERSION.SDK_INT >= 33
                  && r.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0)
                r.requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 12);
              r.startForegroundService(
                  new Intent(r, Preparation.class)
                      .putExtra("book", book)
                      .putExtra("speaker", voice));
              r.message("Preparing locally. Check progress under Voice.");
            })
        .show();
  }

  private static void remove(Reader r) {
    String book = r.book;
    int speaker = r.narrator;
    new AlertDialog.Builder(r)
        .setTitle("Remove saved audio?")
        .setMessage("Only this book and voice will be affected. Booky can generate it again.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Remove",
            (d, w) ->
                r.network.execute(
                    () -> {
                      synchronized (Neural.shared) {
                        File dir = Neural.folder(r, book, speaker);
                        File[] files = dir.listFiles();
                        if (files != null) for (File file : files) file.delete();
                        dir.delete();
                        r.prefs.edit().remove(Preparation.id(book, speaker)).apply();
                        r.runOnUiThread(
                            () -> {
                              r.refresh();
                              r.message(
                                  dir.exists()
                                      ? "Some audio could not be removed."
                                      : "Saved audio removed.");
                            });
                      }
                    }))
        .show();
  }
}
