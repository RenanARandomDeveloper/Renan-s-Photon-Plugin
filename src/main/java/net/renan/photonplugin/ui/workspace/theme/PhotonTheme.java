package net.renan.photonplugin.ui.workspace.theme;

import net.renan.photonplugin.ui.browser.component.Gfx;

import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.border.Border;
import java.awt.*;
import java.util.List;
import java.util.Objects;

public final class PhotonTheme {

    public static final Color DANGER = new Color(0xE5484D);
    public static final Color DANGER_HOVER = new Color(0xD03B40);
    public static final Color DANGER_PRESSED = new Color(0xB22E33);
    public static final Color WARNING = new Color(0xF5A524);
    public static final int BUTTON_ARC = 10;
    public static final int CARD_ARC = 14;
    public static final int LIST_CONTAINER_ARC = 12;
    public static final int LIST_ROW_ARC = 8;
    private static final Color ACCENT_FALLBACK = new Color(0x3D7BFF);
    private static final Color WINDOW_FALLBACK = new Color(0x3C3F41);
    private static final Color TEXT_FALLBACK = new Color(0xBBBBBB);
    private static final double MIN_TEXT_CONTRAST = 4.5;

    private PhotonTheme() {
    }

    public static Color accent() {
        return uiColor("Component.accentColor", ACCENT_FALLBACK);
    }

    public static Color accentHover() {
        return darken(accent(), 0.12);
    }

    public static Color accentPressed() {
        return darken(accent(), 0.24);
    }

    public static Color windowBackground() {
        return uiColor("Panel.background", WINDOW_FALLBACK);
    }

    public static Color textForeground() {
        return uiColor("Label.foreground", TEXT_FALLBACK);
    }

    // The faintest text color that still meets the minimum contrast on every surface.
    public static Color mutedForeground() {
        Color text = textForeground();
        List<Color> surfaces = List.of(windowBackground(), cardBackground(), listBackground(), zebraStripe());
        for (int percent = 45; percent > 0; percent -= 5) {
            Color candidate = mix(text, windowBackground(), percent / 100.0);
            if (surfaces.stream().allMatch(surface -> contrastRatio(candidate, surface) >= MIN_TEXT_CONTRAST)) {
                return candidate;
            }
        }
        return text;
    }

    static double contrastRatio(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(Color c) {
        return 0.2126 * linear(c.getRed()) + 0.7152 * linear(c.getGreen()) + 0.0722 * linear(c.getBlue());
    }

    private static double linear(int channel) {
        double s = channel / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    public static Color cardBackground() {
        return lighten(windowBackground(), 0.08);
    }

    public static Color cardBorder() {
        return lighten(windowBackground(), 0.22);
    }

    public static Color listBackground() {
        return uiColor("List.background", windowBackground());
    }

    public static Color zebraStripe() {
        return lighten(listBackground(), 0.06);
    }

    public static Color badgeForeground() {
        return lighten(accent(), 0.25);
    }

    static Color neutral(double amount) {
        return lighten(windowBackground(), amount);
    }

    static Color faded(Color c) {
        return mix(c, windowBackground(), 0.6);
    }

    private static Color uiColor(String key, Color fallback) {
        return Objects.requireNonNullElse(UIManager.getColor(key), fallback);
    }

    private static Color lighten(Color c, double amount) {
        return mix(c, Color.WHITE, amount);
    }

    private static Color darken(Color c, double amount) {
        return mix(c, Color.BLACK, amount);
    }

    private static Color mix(Color a, Color b, double ratio) {
        double t = Math.clamp(ratio, 0.0, 1.0);
        return new Color(
                (int) Math.round(a.getRed() * (1 - t) + b.getRed() * t),
                (int) Math.round(a.getGreen() * (1 - t) + b.getGreen() * t),
                (int) Math.round(a.getBlue() * (1 - t) + b.getBlue() * t));
    }

    private static void fillRounded(Graphics g, Component c, Color color, int arc) {
        Gfx.smooth(g, g2 -> {
            g2.setColor(color);
            g2.fillRoundRect(0, 0, c.getWidth() - 1, c.getHeight() - 1, arc, arc);
        });
    }

    public static Border roundedLineBorder(Color color, int thickness, int arc) {
        return new AbstractBorder() {
            @Override
            public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
                Gfx.smooth(g, g2 -> {
                    g2.setColor(c.isEnabled() ? color : faded(color));
                    g2.setStroke(new BasicStroke(thickness));
                    int inset = Math.max(1, thickness) / 2;
                    g2.drawRoundRect(x + inset, y + inset, width - thickness, height - thickness, arc, arc);
                });
            }

            @Override
            public Insets getBorderInsets(Component c, Insets insets) {
                insets.set(thickness, thickness, thickness, thickness);
                return insets;
            }
        };
    }

    public static void paintRoundedCellBackground(Graphics g, JComponent cell, Color background) {
        Gfx.smooth(g, g2 -> {
            g2.setColor(background);
            g2.fillRoundRect(1, 0, Math.max(0, cell.getWidth() - 2), cell.getHeight(), LIST_ROW_ARC, LIST_ROW_ARC);
        });
    }

    public static JPanel roundedPanel(int arc) {
        JPanel panel = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                fillRounded(g, this, getBackground(), arc);
            }
        };
        panel.setOpaque(false);
        return panel;
    }

    public static JButton button(String text, ButtonVariant variant) {
        return new PhotonButton(text, variant);
    }

    public static JButton button(String text, ButtonVariant variant, Runnable onClick) {
        JButton button = button(text, variant);
        button.addActionListener(e -> onClick.run());
        return button;
    }

    public static JScrollPane roundedScrollPane(Component view) {
        JScrollPane scroll = new JScrollPane(view) {
            @Override
            protected void paintComponent(Graphics g) {
                fillRounded(g, this, listBackground(), LIST_CONTAINER_ARC);
            }
        };
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(roundedLineBorder(cardBorder(), 1, LIST_CONTAINER_ARC));
        return scroll;
    }

    public static JPanel card() {
        return card(16, 18);
    }

    public static JPanel card(int vertical, int horizontal) {
        JPanel panel = roundedPanel(CARD_ARC);
        panel.setBackground(cardBackground());
        panel.setBorder(BorderFactory.createCompoundBorder(
                roundedLineBorder(cardBorder(), 1, CARD_ARC),
                BorderFactory.createEmptyBorder(vertical, horizontal, vertical, horizontal)));
        return panel;
    }

    // Vertical card with a title and well-spaced rows (each row's caption stays right next to its control).
    public static JPanel card(String title, JComponent... rows) {
        JPanel panel = card();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(heading(title));
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) {
                panel.add(Box.createVerticalStrut(12));
            }
            panel.add(rows[i]);
        }
        return panel;
    }

    public static JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 13.5f));
        label.setForeground(textForeground());
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
        return label;
    }

    public enum ButtonVariant {
        PRIMARY, NEUTRAL, DANGER, TOOL
    }
}
