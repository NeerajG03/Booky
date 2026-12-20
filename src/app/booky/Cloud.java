package app.booky;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.*;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

final class Cloud {
  static String hash(byte[] bytes) throws Exception {
    StringBuilder hex = new StringBuilder();
    for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes))
      hex.append(String.format(Locale.US, "%02x", b));
    return hex.toString();
  }

  static File fetch(File dir, String voice, String key, String text) throws Exception {
    byte[] body =
        new JSONObject()
            .put("model", "gpt-4o-mini-tts")
            .put("voice", voice)
            .put("input", text)
            .put(
                "instructions",
                "Read this audiobook faithfully. Use warm intimate narration, expressive but subtle"
                    + " character voices, a relaxed pace and natural pauses. Speak only the"
                    + " supplied text.")
            .toString()
            .getBytes(UTF_8);
    File file = new File(dir, hash(body) + ".mp3");
    if (file.isFile()) {
      file.setLastModified(System.currentTimeMillis());
      return file;
    }
    HttpsURLConnection c =
        (HttpsURLConnection) new URL("https://api.openai.com/v1/audio/speech").openConnection();
    c.setInstanceFollowRedirects(false);
    c.setConnectTimeout(10000);
    c.setReadTimeout(45000);
    c.setDoOutput(true);
    c.setRequestProperty("Content-Type", "application/json");
    c.setRequestProperty("Authorization", "Bearer " + key);
    File tmp = File.createTempFile("voice", ".part", dir);
    try {
      try (OutputStream out = c.getOutputStream()) {
        out.write(body);
      }
      if (c.getResponseCode() != 200)
        throw new IOException("Speech request failed (" + c.getResponseCode() + ")");
      try (InputStream in = c.getInputStream();
          FileOutputStream out = new FileOutputStream(tmp)) {
        byte[] buf = new byte[8192];
        int n, total = 0;
        while ((n = in.read(buf)) != -1) {
          if ((total += n) > 5000000) throw new IOException();
          out.write(buf, 0, n);
        }
      }
      if (tmp.length() < 100 || !tmp.renameTo(file)) throw new IOException();
      File[] all = dir.listFiles((d, name) -> name.endsWith(".mp3"));
      if (all != null) {
        Arrays.sort(all, Comparator.comparingLong(File::lastModified).reversed());
        long size = 0;
        for (File f : all) if ((size += f.length()) > 100000000) f.delete();
      }
      return file;
    } finally {
      c.disconnect();
      tmp.delete();
    }
  }
}
