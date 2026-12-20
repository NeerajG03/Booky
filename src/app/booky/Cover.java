package app.booky;

import android.graphics.*;
import android.text.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.*;

final class Cover extends ImageView {
  private static final LruCache<String, Bitmap> memory =
      new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        protected int sizeOf(String key, Bitmap value) {
          return value.getByteCount();
        }
      };
  private static final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final Reader r;
  private String bound;
  java.util.function.IntConsumer palette;
  private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);

  Cover(Reader reader) {
    super(reader);
    r = reader;
    setScaleType(ScaleType.FIT_XY);
    setElevation(r.dp(5));
    setOutlineSpotShadowColor(0x99000000);
    setOutlineProvider(
        new ViewOutlineProvider() {
          public void getOutline(View v, Outline o) {
            o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r.dp(4));
          }
        });
    setClipToOutline(true);
  }

  void bind(String id, TextView author) {
    bound = id;
    setImageDrawable(null);
    if (author != null) author.setText(writer(id));
    Bitmap saved = memory.get(id);
    if (saved != null) {
      display(saved);
      return;
    }
    worker.execute(
        () -> {
          Bitmap cached = memory.get(id);
          if (cached == null) {
            cached = load(id);
            memory.put(id, cached);
          }
          Bitmap result = cached;
          r.handler.post(
              () -> {
                if (!r.isDestroyed() && id.equals(bound)) {
                  display(result);
                  if (author != null) author.setText(writer(id));
                }
              });
        });
  }

  private void display(Bitmap b) {
    setImageBitmap(b);
    if (palette != null) {
      int red = 0, green = 0, blue = 0;
      for (int x = 0; x < 8; x++)
        for (int y = 0; y < 8; y++) {
          int pixel = b.getPixel(b.getWidth() * x / 8, b.getHeight() * y / 8);
          red += Color.red(pixel);
          green += Color.green(pixel);
          blue += Color.blue(pixel);
        }
      palette.accept(Color.rgb(red / 64, green / 64, blue / 64));
    }
    ViewGroup.LayoutParams lp = getLayoutParams();
    if (lp != null && lp.height > 0) {
      float ratio = (float) b.getWidth() / b.getHeight();
      lp.width = Math.min((int) (lp.height * .82f), Math.round(lp.height * ratio));
      setScaleType(ScaleType.FIT_CENTER);
      setLayoutParams(lp);
    }
  }

  private String writer(String id) {
    return id.equals("sample") ? "Lewis Carroll" : r.prefs.getString("author:" + id, "");
  }

  static void invalidate(Reader r, String id) {
    memory.remove(id);
    new File(r.getCacheDir(), "jacket-" + id + ".jpg").delete();
    worker.execute(
        () -> {
          memory.remove(id);
          new File(r.getCacheDir(), "jacket-" + id + ".jpg").delete();
        });
  }

  private static Bitmap decode(byte[] image, int limit) {
    if (image == null) return null;
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(image, 0, image.length, options);
    options.inJustDecodeBounds = false;
    options.inSampleSize = 1;
    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > limit)
      options.inSampleSize *= 2;
    return BitmapFactory.decodeByteArray(image, 0, image.length, options);
  }

  // The shelf cache can contain generated jackets. Prefer the real EPUB cover,
  // then the imported recording's embedded picture, for Android's media player.
  static void playback(Recording recording, java.util.function.Consumer<Bitmap> accept) {
    worker.execute(
        () -> {
          Bitmap bitmap = null;
          if (!Catalog.audio(recording.id)) {
            try {
              File epub = new File(recording.dir.getParentFile(), recording.id);
              bitmap = decode(new Jacket(epub).image, 512);
            } catch (Exception ignored) {
              // A missing or damaged jacket must never interrupt audio.
            }
          }
          if (bitmap == null) {
            File embedded = new File(recording.dir, "cover.jpg");
            if (embedded.isFile()) bitmap = BitmapFactory.decodeFile(embedded.getPath());
          }
          if (bitmap == null) return;
          int edge = Math.max(bitmap.getWidth(), bitmap.getHeight());
          if (edge > 512)
            bitmap =
                Bitmap.createScaledBitmap(
                    bitmap,
                    Math.max(1, bitmap.getWidth() * 512 / edge),
                    Math.max(1, bitmap.getHeight() * 512 / edge),
                    true);
          accept.accept(bitmap);
        });
  }

  private Bitmap load(String id) {
    File file = new File(r.getCacheDir(), "jacket-" + id + ".jpg");
    try {
      if (id.equals("sample")) {
        try (InputStream stream = r.getAssets().open("alice.jpg")) {
          return BitmapFactory.decodeStream(stream);
        }
      }
      if (file.isFile()) {
        Bitmap cached = BitmapFactory.decodeFile(file.getPath());
        if (cached != null) return cached;
      }
      if (Catalog.audio(id)) {
        org.json.JSONObject json = new org.json.JSONObject(r.prefs.getString("paired:" + id, ""));
        File artwork = new File(new File(r.getFilesDir(), json.getString("key")), "cover.jpg");
        Bitmap b = BitmapFactory.decodeFile(artwork.getPath());
        return b == null ? typeset(id) : b;
      }
      Jacket jacket = new Jacket(new File(r.getFilesDir(), id));
      if (!r.prefs.contains("author:" + id) && r.prefs.contains("title" + id))
        r.prefs.edit().putString("author:" + id, jacket.author).apply();
      Bitmap bitmap = decode(jacket.image, 1200);
      if (bitmap == null) bitmap = typeset(id);
      try (FileOutputStream out = new FileOutputStream(file)) {
        bitmap.compress(Bitmap.CompressFormat.JPEG, 91, out);
      } catch (IOException ignored) {
      }
      return bitmap;
    } catch (Exception e) {
      return typeset(id);
    }
  }

  private Bitmap typeset(String id) {
    String name = r.prefs.getString("title" + id, "Untitled");
    int seed = name.hashCode() & 0x7fffffff;
    int[] colors = {0xff96391f, 0xff993c2c, 0xff233957, 0xff593452, 0xff71512b, 0xff334f66};
    Bitmap b = Bitmap.createBitmap(480, 720, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    c.drawColor(colors[seed % colors.length]);
    TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(2);
    p.setColor(0xffe7be80);
    c.drawRect(24, 24, 456, 696, p);
    c.save();
    c.clipRect(25, 375, 455, 695);
    for (int i = 0; i < 18; i++) {
      float radius = 32 + i * 14;
      if (seed % 3 == 0) c.drawCircle(240, 670, radius, p);
      else if (seed % 3 == 1) c.drawOval(240 - radius, 407 + i * 6, 240 + radius, 650 + i * 6, p);
      else c.drawRoundRect(240 - radius, 410 + i * 10, 240 + radius, 800, radius, radius, p);
    }
    c.restore();
    p.setStyle(Paint.Style.FILL);
    p.setColor(0xffffefcc);
    p.setTypeface(Typeface.SERIF);
    p.setTextSize(name.length() < 20 ? 58 : 45);
    StaticLayout title =
        StaticLayout.Builder.obtain(name, 0, name.length(), p, 380)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(4)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build();
    c.save();
    c.translate(50, 173 - title.getHeight() / 2f);
    title.draw(c);
    c.restore();
    p.setTextSize(24);
    p.setTextAlign(Paint.Align.CENTER);
    c.drawText(
        TextUtils.ellipsize(writer(id), p, 382, TextUtils.TruncateAt.END).toString(), 240, 335, p);
    return b;
  }

  protected void onDraw(Canvas c) {
    super.onDraw(c);
    if (getDrawable() == null) return;
    float w = getWidth() * .085f;
    light.setShader(
        new LinearGradient(
            0,
            0,
            w,
            0,
            new int[] {0x58000000, 0x22ffffff, 0x30000000, 0},
            new float[] {0, .32f, .54f, 1},
            Shader.TileMode.CLAMP));
    c.drawRect(0, 0, w, getHeight(), light);
  }
}
