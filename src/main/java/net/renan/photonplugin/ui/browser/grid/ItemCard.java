package net.renan.photonplugin.ui.browser.grid;

import net.renan.photonplugin.ui.browser.component.Glyphs;
import net.renan.photonplugin.ui.browser.component.MenuTheme;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public abstract class ItemCard {
    protected static final int CARD_WIDTH = 96;
    protected static final int CARD_HEIGHT = 118;
    private static final int ICON_TOP = 10;
    private static final int LABEL_GAP = 7;
    private static final int LABEL_SIDE_PAD = 6;
    private static final float TILE_INSET = 2f;
    private static final float TILE_ARC = 12f;
    private static final float BADGE_RADIUS = 8f;
    private static final String ELLIPSIS = "\u2026";
    private static final Stroke DROP_STROKE = new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND,
            10f, new float[]{5f, 4f}, 0f);
    private static final Stroke SELECTED_STROKE = new BasicStroke(1.5f);
    private static final Stroke HOVER_STROKE = new BasicStroke(1f);
    private static final Map<FontKey, Font> FONTS = new ConcurrentHashMap<>();
    protected final File file;
    protected final int iconSize;
    public int index = -1;
    protected boolean hovered = false;
    protected boolean selected = false;
    protected boolean dropHighlight = false;
    private String[] labelLines;
    private String labelName;
    private int labelWidth;
    private Font labelFont;
    private boolean nameTruncated = false;

    ItemCard(File file, int iconSize) {
        this.file = file;
        this.iconSize = iconSize;
    }

    protected static Font cardFont(int style, float size) {
        return FONTS.computeIfAbsent(new FontKey(MenuTheme.baseFont(), style, size),
                key -> key.base().deriveFont(key.style(), key.size()));
    }

    private static String[] wrapLabel(FontMetrics fm, String text, int maxWidth) {
        if (text == null || text.isEmpty()) return new String[]{"", ""};
        if (fm.stringWidth(text) <= maxWidth) return new String[]{text, ""};
        int fit = text.length();
        while (fit > 1 && fm.stringWidth(text.substring(0, fit)) > maxWidth) {
            fit--;
        }
        int cut = breakIndex(text, fit);
        String first = text.substring(0, cut).stripTrailing();
        String rest = text.substring(cut).stripLeading();
        return new String[]{first, fm.stringWidth(rest) <= maxWidth ? rest : ellipsize(fm, rest, maxWidth)};
    }

    private static int breakIndex(String text, int fit) {
        int lowest = Math.max(2, fit / 2);
        for (int i = fit; i >= lowest; i--) {
            char before = text.charAt(i - 1);
            if (before == '_' || before == '-' || before == '.' || before == ' ') return i;
            if (i < text.length() && Character.isLowerCase(before) && Character.isUpperCase(text.charAt(i))) return i;
        }
        return fit > 1 && Character.isHighSurrogate(text.charAt(fit - 1)) ? fit - 1 : fit;
    }

    private static String ellipsize(FontMetrics fm, String text, int maxWidth) {
        String trimmed = text;
        while (trimmed.length() > 1 && fm.stringWidth(trimmed + ELLIPSIS) > maxWidth) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed + ELLIPSIS;
    }

    public File getFile() {
        return file;
    }

    public boolean updateSelected(boolean v) {
        if (selected == v) return false;
        selected = v;
        return true;
    }

    String tooltipText() {
        return nameTruncated ? labelName : null;
    }

    protected abstract void paintContent(Graphics2D g2, int w, int h, Component host);

    final void paint(Graphics2D g, int x, int y, Component host) {
        Graphics2D g2 = (Graphics2D) g.create(x, y, CARD_WIDTH, CARD_HEIGHT);
        try {
            paintTile(g2, CARD_WIDTH, CARD_HEIGHT);
            paintContent(g2, CARD_WIDTH, CARD_HEIGHT, host);
            if (selected) paintSelectionBadge(g2, CARD_WIDTH);
        } finally {
            g2.dispose();
        }
    }

    private void paintTile(Graphics2D g2, int w, int h) {
        if (!dropHighlight && !selected && !hovered) return;
        RoundRectangle2D tile = new RoundRectangle2D.Float(TILE_INSET + 0.5f, TILE_INSET + 0.5f,
                w - 2 * TILE_INSET - 1f, h - 2 * TILE_INSET - 1f, TILE_ARC, TILE_ARC);
        if (dropHighlight) {
            g2.setColor(MenuTheme.accentColor(70));
            g2.fill(tile);
            g2.setColor(MenuTheme.accentColor());
            g2.setStroke(DROP_STROKE);
            g2.draw(tile);
        } else if (selected) {
            g2.setColor(MenuTheme.accentColor(hovered ? 78 : 58));
            g2.fill(tile);
            g2.setColor(MenuTheme.accentColor(235));
            g2.setStroke(SELECTED_STROKE);
            g2.draw(tile);
        } else {
            g2.setColor(MenuTheme.foregroundColor(16));
            g2.fill(tile);
            g2.setColor(MenuTheme.foregroundColor(38));
            g2.setStroke(HOVER_STROKE);
            g2.draw(tile);
        }
    }

    private void paintSelectionBadge(Graphics2D g2, int w) {
        float cx = w - TILE_INSET - 13f;
        float cy = TILE_INSET + 13f;
        Color accent = MenuTheme.accentColor();
        g2.setColor(accent);
        g2.fill(new Ellipse2D.Float(cx - BADGE_RADIUS, cy - BADGE_RADIUS, 2 * BADGE_RADIUS, 2 * BADGE_RADIUS));
        Glyphs.paint(g2, Glyphs.Kind.CHECK, cx - 6f, cy - 6f, 12f, MenuTheme.contrastColor(accent));
    }

    protected final void paintIconAndLabel(Graphics2D g2, int w, Component host, Icon icon, String name, int fontStyle) {
        if (icon != null) {
            int ix = (w - icon.getIconWidth()) / 2;
            int iy = ICON_TOP + (iconSize - icon.getIconHeight()) / 2;
            icon.paintIcon(host, g2, ix, iy);
        }
        g2.setFont(cardFont(fontStyle, 11f));
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(MenuTheme.foregroundColor());
        int baseline = ICON_TOP + iconSize + LABEL_GAP + fm.getAscent();
        for (String line : labelLines(fm, name, w - 2 * LABEL_SIDE_PAD)) {
            if (line.isEmpty()) break;
            g2.drawString(line, Math.max(LABEL_SIDE_PAD / 2, (w - fm.stringWidth(line)) / 2), baseline);
            baseline += fm.getHeight() - 1;
        }
    }

    private String[] labelLines(FontMetrics fm, String name, int maxWidth) {
        Font font = fm.getFont();
        if (labelLines == null || !Objects.equals(labelName, name) || labelWidth != maxWidth || !font.equals(labelFont)) {
            labelLines = wrapLabel(fm, name, maxWidth);
            labelName = name;
            labelWidth = maxWidth;
            labelFont = font;
            nameTruncated = labelLines[1].endsWith(ELLIPSIS);
        }
        return labelLines;
    }

    private record FontKey(Font base, int style, float size) {
    }
}