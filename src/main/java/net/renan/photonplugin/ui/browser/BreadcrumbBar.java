package net.renan.photonplugin.ui.browser;

import net.mcreator.ui.component.util.ComponentUtils;
import net.renan.photonplugin.ui.browser.component.Gfx;
import net.renan.photonplugin.ui.browser.component.Glyphs;
import net.renan.photonplugin.ui.browser.component.MenuTheme;
import net.renan.photonplugin.ui.browser.transfer.FileDropSupport;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.List;

final class BreadcrumbBar extends JPanel {

    private final BrowserPanel owner;

    BreadcrumbBar(BrowserPanel owner) {
        super(new FlowLayout(FlowLayout.LEFT, 0, 0));
        this.owner = owner;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 0));
    }

    void show(List<BrowserPanel.Segment> segments) {
        removeAll();
        for (int i = 0; i < segments.size(); i++) {
            File segDir = segments.get(i).dir();
            String label = segments.get(i).label();
            boolean current = i == segments.size() - 1;

            Crumb crumb = new Crumb(label, current);
            if (current) {
                add(crumb);
                continue;
            }
            crumb.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1) owner.navigateDirect(segDir);
                }
            });
            FileDropSupport.install(crumb, owner, "breadcrumb '" + label + "'",
                    () -> segDir, null, () -> crumb.setDropTarget(true), () -> crumb.setDropTarget(false));
            add(crumb);
            JLabel separator = new JLabel(Glyphs.icon(Glyphs.Kind.CHEVRON_RIGHT, 10, MenuTheme.foregroundColor(95)));
            separator.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 1));
            add(separator);
        }
        revalidate();
        repaint();
    }

    private static final class Crumb extends JLabel {

        private final boolean clickable;
        private boolean over;
        private boolean dropTarget;

        Crumb(String text, boolean current) {
            super(text);
            putClientProperty("html.disable", Boolean.TRUE);
            this.clickable = !current;
            setBorder(BorderFactory.createEmptyBorder(3, 7, 3, 7));
            ComponentUtils.deriveFont(this, 11.5f);
            if (current) {
                setFont(getFont().deriveFont(Font.BOLD));
                setForeground(MenuTheme.foregroundColor());
            } else {
                setForeground(MenuTheme.foregroundColor(180));
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                Gfx.onHover(this, hovered -> {
                    over = hovered;
                    setForeground(hovered ? MenuTheme.foregroundColor() : MenuTheme.foregroundColor(180));
                });
            }
        }

        void setDropTarget(boolean value) {
            if (dropTarget != value) {
                dropTarget = value;
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (clickable && (over || dropTarget)) {
                Gfx.smooth(g, g2 -> {
                    g2.setColor(dropTarget ? MenuTheme.accentColor(80) : MenuTheme.foregroundColor(24));
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
                });
            }
            super.paintComponent(g);
        }
    }
}
