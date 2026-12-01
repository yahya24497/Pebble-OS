package app.pebble.launcher;

import android.graphics.Color;

/** Colour sets for the launcher. Night and Dusk are dark, Day is light. */
final class Skin {
    final String name;
    final boolean light;
    final int skyTop, skyBottom;   // background gradient
    final int glow, glowA;         // soft light behind the pebble (rgb, alpha 0-255)
    final int ring, ringA;         // ripple lines (rgb, base alpha 0-255)
    final int text, mute;          // primary and secondary text
    final int glass, line;         // dock and search background, outline
    final int accent;              // the pebble

    private Skin(String name, boolean light, String top, String bottom, int glow, int glowA, int ring, int ringA,
                 String text, String mute, String glass, String line, String accent) {
        this.name = name;
        this.light = light;
        this.skyTop = Color.parseColor(top);
        this.skyBottom = Color.parseColor(bottom);
        this.glow = glow;
        this.glowA = glowA;
        this.ring = ring;
        this.ringA = ringA;
        this.text = Color.parseColor(text);
        this.mute = Color.parseColor(mute);
        this.glass = Color.parseColor(glass);
        this.line = Color.parseColor(line);
        this.accent = Color.parseColor(accent);
    }

    /** Same colour, different alpha (0-255). */
    static int alpha(int rgb, int a) {
        return Color.argb(a, Color.red(rgb), Color.green(rgb), Color.blue(rgb));
    }

    static final Skin[] ALL = {
            new Skin("Night", false, "#0d202a", "#060e13", 0xECC98D, 26, 0x8CC8D7, 72,
                    "#e8f0f2", "#93aab2", "#990a161c", "#27424d", "#ecc98d"),
            new Skin("Dusk", false, "#3a2466", "#120a26", 0xFF9A7A, 46, 0xD6B0F0, 72,
                    "#f1ebff", "#a99fcc", "#99140f26", "#3a2f66", "#ff9a7a"),
            new Skin("Day", true, "#dff5f8", "#8ecfdb", 0xFFFFFF, 128, 0x0C647D, 56,
                    "#0c2430", "#486873", "#aaf4fbfc", "#b7d6dd", "#0b7f8f")
    };
}
