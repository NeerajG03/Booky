package app.booky;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import com.k2fsa.sherpa.onnx.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.zip.*;

// Accessed serially on the reader's synthesis worker. No text leaves the device.
final class Neural {
  static final String[] NAMES = VoiceCatalog.NAMES;
  private static final int[] SPEAKERS = VoiceCatalog.SPEAKERS;
  static final Neural shared = new Neural();
  private OfflineTts engine;
  private final ScheduledExecutorService cleanup = Executors.newSingleThreadScheduledExecutor();
  private ScheduledFuture<?> release;

  // Cached audio can keep playing without retaining the model's working memory.
  private void releaseAfterIdle() {
    if (release != null) release.cancel(false);
    release = cleanup.schedule(this::close, 30, TimeUnit.SECONDS);
  }

  static File folder(Context app, String book, int speaker) {
    return new File(app.getNoBackupFilesDir(), "narration-v2/" + book + "/" + speaker);
  }

  static File audio(Context app, String book, int speaker, String text) throws Exception {
    return new File(
        folder(app, book, speaker), Cloud.hash(text.getBytes(StandardCharsets.UTF_8)) + ".wav");
  }

  private static synchronized String unpack(Context app) throws IOException {
    File root = new File(app.getNoBackupFilesDir(), "kokoro-v1");
    File complete = new File(root, "ready");
    if (!complete.exists()) {
      if (root.getParentFile().getUsableSpace() < 220000000L) throw new IOException("Low storage");
      try (ZipInputStream zip =
          new ZipInputStream(new BufferedInputStream(app.getAssets().open("kokoro.zip")))) {
        byte[] bytes = new byte[65536];
        ZipEntry entry;
        while ((entry = zip.getNextEntry()) != null) {
          if (entry.isDirectory()) continue;
          File file = new File(root, entry.getName());
          if (!file.getCanonicalPath().startsWith(root.getCanonicalPath() + "/"))
            throw new IOException();
          file.getParentFile().mkdirs();
          try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file))) {
            int n;
            while ((n = zip.read(bytes)) != -1) out.write(bytes, 0, n);
          }
        }
      }
      if (!complete.createNewFile()) throw new IOException();
    }
    return root.getAbsolutePath() + "/";
  }

  private void init(Context app) throws IOException {
    String root = unpack(app);
    OfflineTtsKokoroModelConfig kokoro = new OfflineTtsKokoroModelConfig();
    kokoro.setModel(root + "model.int8.onnx");
    kokoro.setVoices(root + "voices.bin");
    kokoro.setTokens(root + "tokens.txt");
    kokoro.setDataDir(root + "espeak-ng-data");
    kokoro.setLexicon(root + "lexicon-us-en.txt");
    kokoro.setLang("en-us");
    OfflineTtsModelConfig model = new OfflineTtsModelConfig();
    model.setKokoro(kokoro);
    model.setNumThreads(3);
    OfflineTtsConfig config = new OfflineTtsConfig();
    config.setModel(model);
    engine = new OfflineTts(null, config);
  }

  File render(Context app, String book, String text, int voice) throws Exception {
    long start = SystemClock.elapsedRealtime();
    File wav = audio(app, book, voice, text);
    if (wav.length() > 44) return wav;
    synchronized (this) {
      if (wav.length() > 44) return wav;
      File dir = wav.getParentFile();
      dir.mkdirs();
      if (dir.getUsableSpace() < 150000000L) throw new IOException("Low storage");
      if (engine == null) init(app);
      long loaded = SystemClock.elapsedRealtime();
      GeneratedAudio result;
      try {
        // Decorative chapter dividers need a pause, not a failed utterance.
        result =
            text.codePoints().anyMatch(Character::isLetterOrDigit)
                ? engine.generate(text, SPEAKERS[voice], 0.94f)
                : new GeneratedAudio(new float[12000], 24000);
      } finally {
        releaseAfterIdle();
      }
      if (result.getSamples().length == 0 || result.getSampleRate() <= 0) throw new IOException();
      File tmp = File.createTempFile("speech", ".wav", dir);
      try {
        if (!result.save(tmp.getPath()) || !tmp.renameTo(wav)) throw new IOException();
      } finally {
        tmp.delete();
      }
      Log.i(
          "BookyVoice",
          "load_ms="
              + (loaded - start)
              + " generate_ms="
              + (SystemClock.elapsedRealtime() - loaded)
              + " audio_ms="
              + (1000L * result.getSamples().length / result.getSampleRate()));
      return wav;
    }
  }

  synchronized void close() {
    if (engine != null) {
      engine.release();
      engine = null;
    }
  }
}
