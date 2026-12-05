package net.renan.photonplugin.ui.browser.component;

import net.mcreator.ui.laf.themes.Theme;

import javax.swing.*;
import java.awt.*;
import java.util.function.Function;

public final class MenuTheme {

    private static final Color ACCENT = new Color(90, 165, 70);
    private static final Color BACKGROUND = new Color(45, 45, 45);
    private static final Color FOREGROUND = new Color(210, 210, 210);
    private static final Color DARK_CONTRAST = new Color(0x1E1E1E);
    private static final AlphaCache ACCENT_ALPHA = new AlphaCache();
    private static final AlphaCache FOREGROUND_ALPHA = new AlphaCache();

    private MenuTheme() {
    }

    private static Color themed(Function<Theme, Color> getter, Color fallback) {
        try {
            Color color = getter.apply(Theme.current());
            if (color != null) return color;
        } catch (RuntimeException | LinkageError ignored) {
        }
        return fallback;
    }

    public static Color accentColor() {
        return themed(theme -> theme.getInterfaceAccentColor(), ACCENT);
    }

    public static Color accentColor(int alpha) {
        return ACCENT_ALPHA.get(accentColor(), alpha);
    }

    public static Color backgroundColor() {
        return themed(theme -> theme.getBackgroundColor(), BACKGROUND);
    }

    public static Color foregroundColor() {
        return themed(theme -> theme.getForegroundColor(), FOREGROUND);
    }

    public static Color foregroundColor(int alpha) {
        return FOREGROUND_ALPHA.get(foregroundColor(), alpha);
    }

    public static Font baseFont() {
        Font font = UIManager.getFont("Label.font");
        return font != null ? font : new Font("Dialog", Font.PLAIN, 12);
    }

    public static Color contrastColor(Color background) {
        double luma = 0.299 * background.getRed() + 0.587 * background.getGreen() + 0.114 * background.getBlue();
        return luma > 150 ? DARK_CONTRAST : Color.WHITE;
    }

    public static Color shade(Color c, int amount) {
        return new Color(clamp(c.getRed() + amount), clamp(c.getGreen() + amount), clamp(c.getBlue() + amount), c.getAlpha());
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private record Variants(Color base, Color[] byAlpha) {
    }

    private static final class AlphaCache {
        private volatile Variants current = new Variants(null, null);

        Color get(Color base, int alpha) {
            Variants variants = current;
            if (!base.equals(variants.base())) {
                variants = new Variants(base, new Color[256]);
                current = variants;
            }
            int a = clamp(alpha);
            Color color = variants.byAlpha()[a];
            if (color == null) {
                color = new Color(base.getRed(), base.getGreen(), base.getBlue(), a);
                variants.byAlpha()[a] = color;
            }
            return color;
        }
    }
}
