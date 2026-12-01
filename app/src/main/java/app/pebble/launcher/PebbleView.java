package app.pebble.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

import java.util.Random;

/**
 * The wallpaper: a still pond seen from above, with ripples around a pebble.
 * It is drawn straight to the screen and never animates, so it costs nothing
 * while idle (the GPU only redraws it when the skin or the size changes).
 */
final class PebbleView extends View {
    private Skin skin = Skin.ALL[0];
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    PebbleView(Context c) {
        super(c);
    }

    void setSkin(Skin s) {
        skin = s;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float d = getResources().getDisplayMetrics().density;

        // sky
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, 0, 0, h, skin.skyTop, skin.skyBottom, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);

        float cx = w * 0.5f, cy = h * 0.6f;
        float far = (float) Math.hypot(Math.max(cx, w - cx), Math.max(cy, h - cy)) * 1.02f;

        // glow around the pebble
        p.setShader(new RadialGradient(cx, cy, far * 0.55f,
                Skin.alpha(skin.glow, skin.glowA), Skin.alpha(skin.glow, 0), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // ripples, slightly wobbly and squashed like water seen at an angle
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, d * 0.8f));
        int n = 26;
        float sp = far / n;
        for (int i = 1; i <= n; i++) {
            float r = i * sp;
            float al = (float) Math.pow(1f - r / far, 1.7) * (skin.ringA / 255f) * Math.min(1f, r / (sp * 2.2f));
            if (al < 0.01f) continue;
            path.reset();
            for (int k = 0; k <= 72; k++) {
                double a = k * (Math.PI * 2 / 72);
                double wob = 1 + 0.03 * Math.sin(a * 3 + r * 0.02) + 0.018 * Math.sin(a * 5 - r * 0.01);
                float x = (float) (cx + Math.cos(a) * r * wob);
                float y = (float) (cy + Math.sin(a) * r * wob * 0.8);
                if (k == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            path.close();
            p.setColor(Skin.alpha(skin.ring, Math.min(255, (int) (al * 255))));
            c.drawPath(path, p);
        }

        // sparkles on the water (fixed positions, so it looks the same every time)
        p.setStyle(Paint.Style.FILL);
        Random rnd = new Random(7);
        int cnt = Math.min(140, (int) (w * h / (9000f * d * d)));
        for (int i = 0; i < cnt; i++) {
            float x = rnd.nextFloat() * w, y = rnd.nextFloat() * h;
            float s = (0.6f + rnd.nextFloat() * 1.1f) * d;
            int a = (int) ((0.25f + rnd.nextFloat() * 0.55f) * 255 * (skin.light ? 1f : 0.9f));
            p.setColor(Skin.alpha(skin.light ? 0xFFFFFF : 0xBEE1F0, Math.min(255, a)));
            c.drawRect(x, y, x + s * 2.2f, y + s * 0.9f, p);
        }

        // the pebble
        p.setShader(new RadialGradient(cx, cy, 34 * d,
                Skin.alpha(skin.accent, 107), Skin.alpha(skin.accent, 0), Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, 34 * d, p);
        p.setShader(null);
        p.setColor(Skin.alpha(skin.accent, 245));
        c.drawOval(cx - 7 * d, cy - 5.2f * d, cx + 7 * d, cy + 5.2f * d, p);
        p.setColor(Color.argb(115, 255, 255, 255));
        c.drawOval(cx - 4.6f * d, cy - 3f * d, cx - 0.6f * d, cy - 0.4f * d, p);
    }
}
