package net.renan.photonplugin.ui.browser.grid;

import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.component.Glyphs;
import net.renan.photonplugin.ui.browser.component.MenuTheme;

import java.awt.*;

public final class EmptyStatePainter {

    private static final int ICON_SIZE = 56;

    private EmptyStatePainter() {
    }

    public static void paint(Graphics2D g2, Dimension size, boolean filtered) {
        String title = filtered
                ? MenuMessages.tOr("plugin.photon.resourcemenu.empty.filtered.title", "No matching items")
                : MenuMessages.tOr("plugin.photon.resourcemenu.empty.title", "This folder is empty");
        String hint = filtered
                ? MenuMessages.tOr("plugin.photon.resourcemenu.empty.filtered.hint", "Try a different search or filter")
                : MenuMessages.tOr("plugin.photon.resourcemenu.empty.hint", "Drop files here or use Import");

        Font base = MenuTheme.baseFont();
        Font titleFont = base.deriveFont(Font.BOLD, 13f);
        Font hintFont = base.deriveFont(Font.PLAIN, 11.5f);
        FontMetrics titleMetrics = g2.getFontMetrics(titleFont);
        FontMetrics hintMetrics = g2.getFontMetrics(hintFont);

        int blockHeight = ICON_SIZE + 14 + titleMetrics.getHeight() + 4 + hintMetrics.getHeight();
        int top = Math.max(12, (int) (size.height * 0.42) - blockHeight / 2);
        int centerX = size.width / 2;

        Composite previous = g2.getComposite();
        g2.setComposite(AlphaComposite.SrcOver.derive(0.32f));
        if (filtered) {
            Glyphs.paint(g2, Glyphs.Kind.SEARCH, centerX - ICON_SIZE / 2f, top, ICON_SIZE, MenuTheme.foregroundColor());
        } else {
            new FolderIcon(ICON_SIZE).paintIcon(null, g2, centerX - ICON_SIZE / 2, top);
        }
        g2.setComposite(previous);

        int y = top + ICON_SIZE + 14 + titleMetrics.getAscent();
        g2.setFont(titleFont);
        g2.setColor(MenuTheme.foregroundColor(185));
        g2.drawString(title, centerX - titleMetrics.stringWidth(title) / 2, y);
        y += titleMetrics.getDescent() + 4 + hintMetrics.getAscent();
        g2.setFont(hintFont);
        g2.setColor(MenuTheme.foregroundColor(120));
        g2.drawString(hint, centerX - hintMetrics.stringWidth(hint) / 2, y);
    }
}
