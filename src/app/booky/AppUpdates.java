package app.booky;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class AppUpdates {
  private static final String REPO = "NeerajG03/Booky";
  private static final String AUTO = "automatic", LAST = "last", CODE = "available";
  private final Reader r;
  private final SharedPreferences prefs;
  private final long installed;
  private final TextView notice;

  AppUpdates(Reader reader) {
    r = reader;
    prefs = r.getSharedPreferences("updates", 0);
    try {
      installed = r.getPackageManager().getPackageInfo(r.getPackageName(), 0).getLongVersionCode();
    } catch (android.content.pm.PackageManager.NameNotFoundException impossible) {
      throw new IllegalStateException(impossible);
    }
    notice = r.ui.pill("Update available", null, false, this::show);
    refresh();
  }

  private void refresh() {
    notice.setVisibility(prefs.getInt(CODE, 0) > installed ? View.VISIBLE : View.GONE);
  }

  TextView banner() {
    long age = System.currentTimeMillis() - prefs.getLong(LAST, 0);
    if (prefs.getBoolean(AUTO, true) && (age < 0 || age >= 86400000L)) check(false);
    return notice;
  }

  void show() {
    Settings sheet = new Settings(r, "App updates");
    sheet.label("Installed · Booky 1." + (installed - 1));
    int code = prefs.getInt(CODE, 0);
    if (code > installed)
      sheet.item("Download Booky 1." + (code - 1), "add", () -> download(code));
    sheet.item("Check GitHub now", "more", () -> check(true));
    sheet.check("Check GitHub daily", prefs.getBoolean(AUTO, true),
        on -> prefs.edit().putBoolean(AUTO, on).apply());
    sheet.label("Downloads open in your browser. Android will ask before installing.");
    sheet.show();
  }

  private static String address(int code) {
    return "https://github.com/" + REPO + "/releases/download/v1." + (code - 1) + "/Booky.apk";
  }

  private void download(int code) {
    try {
      r.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address(code))));
    } catch (android.content.ActivityNotFoundException e) {
      message("Install a browser to download Booky");
    }
  }

  private void message(String text) {
    Toast.makeText(r, text, Toast.LENGTH_LONG).show();
  }

  private void check(boolean manual) {
    if (manual) message("Checking GitHub…");
    prefs.edit().putLong(LAST, System.currentTimeMillis()).apply();
    r.network.execute(() -> {
      try {
        int code = latest();
        prefs.edit().putInt(CODE, code).apply();
        r.runOnUiThread(() -> {
          if (r.isDestroyed() || r.isFinishing()) return;
          refresh();
          if (manual && notice.isAttachedToWindow()) {
            if (code > installed) show();
            else message("Booky is up to date");
          }
        });
      } catch (Exception unavailable) {
        if (manual) r.runOnUiThread(() -> {
          if (!r.isDestroyed()) message("Couldn’t check GitHub. Try again later.");
        });
      }
    });
  }

  private static int latest() throws Exception {
    HttpsURLConnection c = (HttpsURLConnection)
        new URL("https://api.github.com/repos/" + REPO + "/releases/latest").openConnection();
    c.setInstanceFollowRedirects(false);
    c.setRequestProperty("User-Agent", "Booky-Android");
    c.setConnectTimeout(6000);
    c.setReadTimeout(6000);
    try {
      if (c.getResponseCode() != 200) throw new IOException();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (InputStream input = c.getInputStream()) {
        byte[] buf = new byte[4096];
        for (int n; (n = input.read(buf)) != -1;) {
          if (out.size() + n > 262144) throw new IOException();
          out.write(buf, 0, n);
        }
      }
      JSONObject release = new JSONObject(out.toString("UTF-8"));
      String tag = release.getString("tag_name");
      if (release.getBoolean("prerelease") || release.getBoolean("draft")
          || !tag.matches("v1[.][1-9][0-9]{0,8}")) throw new IOException();
      int code = Integer.parseInt(tag.substring(3)) + 1;
      JSONArray assets = release.getJSONArray("assets");
      for (int i = 0; i < assets.length(); i++) {
        JSONObject a = assets.getJSONObject(i);
        if (address(code).equals(a.getString("browser_download_url"))
            && "uploaded".equals(a.getString("state")) && a.getLong("size") > 0) return code;
      }
      throw new IOException();
    } finally {
      c.disconnect();
    }
  }
}
