package app.booky;

import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.widget.*;

final class Style {
  final Reader r;
  final Typeface display, italic, garamond;
  final int terracotta;

  final boolean night;
  final int ink, error;
  final int accent, onAccent, soft, muted, surface, panel;

  Style(Reader reader) {
    r = reader;
    display = Typeface.createFromAsset(r.getAssets(), "type/Fraunces-600-normal.ttf");
    italic = Typeface.createFromAsset(r.getAssets(), "type/Fraunces-400-italic.ttf");
    garamond =
        new Typeface.Builder(r.getAssets(), "type/EBGaramond.ttf")
            .setFontVariationSettings("'wght' 470")
            .build();
    night = (r.getResources().getConfiguration().uiMode & 48) == 32;
    boolean dynamic = Build.VERSION.SDK_INT >= 31;
    int primary = night ? 0xffffb59b : 0xff96391f,
        on = night ? 0xff5b1905 : Color.WHITE,
        container = night ? 0xff76270d : 0xffffdbcf,
        secondary = night ? 0xffdfc1b7 : 0xff56433d,
        bg = night ? 0xff1b110f : 0xfffff8f6,
        card = night ? 0xff322420 : 0xfff5e5df,
        text = night ? 0xfff9e4dc : 0xff261915;
    if (Build.VERSION.SDK_INT >= 34) {
      primary =
          r.getColor(
              night ? android.R.color.system_primary_dark : android.R.color.system_primary_light);
      on =
          r.getColor(
              night
                  ? android.R.color.system_on_primary_dark
                  : android.R.color.system_on_primary_light);
      container =
          r.getColor(
              night
                  ? android.R.color.system_primary_container_dark
                  : android.R.color.system_primary_container_light);
      secondary =
          r.getColor(
              night
                  ? android.R.color.system_on_surface_variant_dark
                  : android.R.color.system_on_surface_variant_light);
      bg =
          r.getColor(
              night ? android.R.color.system_surface_dark : android.R.color.system_surface_light);
      card =
          r.getColor(
              night
                  ? android.R.color.system_surface_container_high_dark
                  : android.R.color.system_surface_container_high_light);
      text =
          r.getColor(
              night
                  ? android.R.color.system_on_surface_dark
                  : android.R.color.system_on_surface_light);
    } else if (dynamic) {
      primary =
          r.getColor(
              night ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
      on = night ? r.getColor(android.R.color.system_accent1_800) : Color.WHITE;
      container =
          r.getColor(
              night ? android.R.color.system_accent1_700 : android.R.color.system_accent1_100);
      secondary =
          r.getColor(
              night ? android.R.color.system_neutral2_200 : android.R.color.system_neutral2_700);
      bg =
          r.getColor(
              night ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_10);
      card =
          r.getColor(
              night ? android.R.color.system_neutral2_800 : android.R.color.system_neutral2_100);
      text =
          r.getColor(
              night ? android.R.color.system_neutral1_100 : android.R.color.system_neutral1_900);
    }
    accent = primary;
    onAccent = on;
    // Vivid phone palettes can place the primary container near mid-tone.
    // A low-chroma surface keeps secondary labels readable beside the play button.
    soft = blend(bg, container, .30f);
    muted = secondary;
    surface = bg;
    panel = card;
    ink = text;
    error = night ? 0xffffb4ab : 0xffba1a1a;
    terracotta = r.dark ? 0xffffb59b : 0xff96391f;
  }

  int primary() {
    return accent;
  }

  int tint() {
    return soft;
  }

  static int blend(int first, int second, float amount) {
    return Color.rgb(
        (int) (Color.red(first) * (1 - amount) + Color.red(second) * amount),
        (int) (Color.green(first) * (1 - amount) + Color.green(second) * amount),
        (int) (Color.blue(first) * (1 - amount) + Color.blue(second) * amount));
  }

  int foreground() {
    return onAccent;
  }

  GradientDrawable round(int color, int radius) {
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(color);
    bg.setCornerRadius(r.dp(radius));
    return bg;
  }

  void action(View v, int fill, int radius, Runnable click) {
    v.setBackground(
        new RippleDrawable(ColorStateList.valueOf(0x27898989), round(fill, radius), null));
    v.setOnClickListener(view -> click.run());
  }

  TextView text(String label, int size, int color, Typeface face) {
    TextView t = new TextView(r);
    t.setText(label);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setTypeface(face == Typeface.SERIF ? display : face);
    t.setIncludeFontPadding(false);
    return t;
  }

  static final Typeface medium = Typeface.create("sans-serif-medium", 0);

  TextView pill(String name, String icon, boolean filled, Runnable click) {
    int color = filled ? foreground() : primary();
    TextView t = text(name, 15, color, medium);
    t.setGravity(Gravity.CENTER);
    t.setMinHeight(r.dp(48));
    t.setPadding(r.dp(13), r.dp(6), r.dp(13), r.dp(6));
    if (icon != null) {
      t.setCompoundDrawablesRelativeWithIntrinsicBounds(symbol(icon, color, 20), null, null, null);
      t.setCompoundDrawablePadding(r.dp(7));
    }
    action(t, filled ? primary() : tint(), 28, click);
    return t;
  }

  ImageButton icon(String name, String label, boolean filled, Runnable click) {
    ImageButton v = new ImageButton(r);
    v.setContentDescription(label);
    v.setImageDrawable(symbol(name, filled ? foreground() : ink, 24));
    action(v, filled ? primary() : 0, 24, click);
    v.setPadding(r.dp(12), r.dp(12), r.dp(12), r.dp(12));
    return v;
  }

  Drawable symbol(String name, int color, int size) {
    return new Drawable() {
      final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

      public int getIntrinsicWidth() {
        return r.dp(size);
      }

      public int getIntrinsicHeight() {
        return r.dp(size);
      }

      public void setAlpha(int a) {
        p.setAlpha(a);
      }

      public void setColorFilter(ColorFilter filter) {
        p.setColorFilter(filter);
      }

      public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
      }

      public void draw(Canvas c) {
        Rect b = getBounds();
        c.save();
        c.translate(b.left, b.top);
        c.scale(b.width() / 24f, b.height() / 24f);
        p.setColor(color);
        p.setStrokeWidth(1.85f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        Path path = new Path();
        switch (name) {
          case "search":
            c.drawCircle(10, 10, 6.6f, p);
            c.drawLine(15, 15, 21, 21, p);
            break;
          case "add":
            c.drawLine(5, 12, 19, 12, p);
            c.drawLine(12, 5, 12, 19, p);
            break;
          case "delete":
            c.drawLine(4, 6, 20, 6, p);
            c.drawLine(9, 3, 15, 3, p);
            c.drawRoundRect(6, 6, 18, 21, 2, 2, p);
            c.drawLine(10, 10, 10, 17, p);
            c.drawLine(14, 10, 14, 17, p);
            break;
          case "close":
            c.drawLine(6, 6, 18, 18, p);
            c.drawLine(6, 18, 18, 6, p);
            break;
          case "back":
            c.drawLine(4, 12, 20, 12, p);
            c.drawLine(4, 12, 12, 4, p);
            c.drawLine(4, 12, 12, 20, p);
            break;
          case "more":
            p.setStyle(Paint.Style.FILL);
            for (int y = 5; y <= 19; y += 7) c.drawCircle(12, y, 1.7f, p);
            break;
          case "bookmark":
            path.moveTo(5, 4);
            path.lineTo(19, 4);
            path.lineTo(19, 21);
            path.lineTo(12, 16);
            path.lineTo(5, 21);
            path.close();
            c.drawPath(path, p);
            break;
          case "chapters":
            for (int y = 6; y <= 18; y += 6) {
              c.drawPoint(4, y, p);
              c.drawLine(9, y, 21, y, p);
            }
            break;
          case "listen":
            c.drawArc(3, 3, 21, 21, 180, 180, false, p);
            c.drawRoundRect(3, 12, 7, 20, 1, 1, p);
            c.drawRoundRect(17, 12, 21, 20, 1, 1, p);
            break;
          case "play":
            p.setStyle(Paint.Style.FILL);
            path.moveTo(6, 3);
            path.lineTo(20, 12);
            path.lineTo(6, 21);
            path.close();
            c.drawPath(path, p);
            break;
          case "pause":
            p.setStrokeWidth(4);
            c.drawLine(8, 5, 8, 19, p);
            c.drawLine(16, 5, 16, 19, p);
            break;
          case "book":
            path.moveTo(12, 6);
            path.quadTo(7, 3, 2, 5);
            path.lineTo(2, 19);
            path.quadTo(7, 17, 12, 20);
            path.quadTo(17, 17, 22, 19);
            path.lineTo(22, 5);
            path.quadTo(17, 3, 12, 6);
            path.lineTo(12, 20);
            c.drawPath(path, p);
            break;
          case "chevron":
            c.drawLine(7, 10, 12, 15, p);
            c.drawLine(12, 15, 17, 10, p);
            break;
        }
        c.restore();
      }
    };
  }
}
