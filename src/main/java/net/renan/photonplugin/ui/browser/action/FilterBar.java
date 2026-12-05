package net.renan.photonplugin.ui.browser.action;

import net.mcreator.ui.component.util.ComponentUtils;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.OnEdit;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.FilterType;
import net.renan.photonplugin.ui.browser.component.Gfx;
import net.renan.photonplugin.ui.browser.component.Glyphs;
import net.renan.photonplugin.ui.browser.component.MenuTheme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;

public final class FilterBar {

    private static final int FILTER_DEBOUNCE_MILLIS = 150;
    private static final int BAR_HEIGHT = 28;
    private static final int BAR_MAX_WIDTH = 420;
    private static final int BAR_ARC = 10;
    private static final int SEARCH_ICON_AREA = 30;

    private FilterBar() {
    }

    public static JComponent buildFilterBarForBrowser(BrowserPanel browser) {
        final String placeholder = L10N.t("plugin.photon.resourcemenu.filter.placeholder");

        JTextField searchField = new JTextField() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (getText().isEmpty()) {
                    Gfx.paint(g, g2 -> {
                        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
                        g2.setColor(MenuTheme.foregroundColor(105));
                        g2.setFont(getFont());
                        FontMetrics fm = g2.getFontMetrics();
                        g2.drawString(placeholder, getInsets().left, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                    });
                }
            }
        };
        searchField.setOpaque(false);
        searchField.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 4));
        searchField.setForeground(MenuTheme.foregroundColor());
        searchField.setCaretColor(MenuTheme.foregroundColor());
        searchField.setSelectionColor(MenuTheme.accentColor(110));
        ComponentUtils.deriveFont(searchField, 12f);

        JPanel bar = new JPanel(new BorderLayout(4, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Gfx.crisp(g, g2 -> {
                    boolean focused = searchField.hasFocus();
                    RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, BAR_ARC, BAR_ARC);
                    g2.setColor(MenuTheme.foregroundColor(focused ? 22 : 14));
                    g2.fill(shape);
                    g2.setColor(focused ? MenuTheme.accentColor() : MenuTheme.foregroundColor(46));
                    g2.setStroke(new BasicStroke(focused ? 1.5f : 1f));
                    g2.draw(shape);
                    Glyphs.paint(g2, Glyphs.Kind.SEARCH, 10f, (getHeight() - 14f) / 2f, 14f,
                            focused ? MenuTheme.foregroundColor(200) : MenuTheme.foregroundColor(140));
                });
            }
        };
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createEmptyBorder(0, SEARCH_ICON_AREA, 0, 4));
        searchField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                bar.repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                bar.repaint();
            }
        });

        ClearButton clearButton = new ClearButton(() -> {
            searchField.setText("");
            searchField.requestFocusInWindow();
        });
        clearButton.setVisible(false);

        FilterChip chip = new FilterChip(L10N.t("plugin.photon.resourcemenu.filter.elements"),
                L10N.t("plugin.photon.resourcemenu.filter.option.all"));

        JPopupMenu popup = new JPopupMenu();
        ButtonGroup group = new ButtonGroup();
        for (FilterType type : FilterType.values()) {
            String label = switch (type) {
                case ALL -> L10N.t("plugin.photon.resourcemenu.filter.option.all");
                case FILE -> L10N.t("plugin.photon.resourcemenu.filter.option.file");
                case FOLDER -> L10N.t("plugin.photon.resourcemenu.filter.option.folder");
            };
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(label, type == FilterType.ALL);
            item.addActionListener(e -> {
                browser.setFilterType(type);
                chip.update(label, type != FilterType.ALL);
            });
            group.add(item);
            popup.add(item);
        }
        chip.setOnClick(() -> popup.show(chip, 0, chip.getHeight()));

        Timer filterDebounce = new Timer(FILTER_DEBOUNCE_MILLIS, e -> browser.setFilter(searchField.getText()));
        filterDebounce.setRepeats(false);
        searchField.getDocument().addDocumentListener((OnEdit) () -> {
            clearButton.setVisible(!searchField.getText().isEmpty());
            bar.revalidate();
            bar.repaint();
            filterDebounce.restart();
        });

        JPanel rightSide = new JPanel(new GridBagLayout());
        rightSide.setOpaque(false);
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = 0;
        constraints.insets = new Insets(0, 0, 0, 2);
        rightSide.add(clearButton, constraints);
        rightSide.add(chip, constraints);

        bar.add(searchField, BorderLayout.CENTER);
        bar.add(rightSide, BorderLayout.EAST);
        bar.setPreferredSize(new Dimension(300, BAR_HEIGHT));
        bar.setMaximumSize(new Dimension(BAR_MAX_WIDTH, BAR_HEIGHT));
        bar.setMinimumSize(new Dimension(190, BAR_HEIGHT));
        return bar;
    }

    private static final class ClearButton extends JComponent {

        private boolean over;

        ClearButton(Runnable onClick) {
            setPreferredSize(new Dimension(20, 20));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            Gfx.onHover(this, hovered -> over = hovered);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    onClick.run();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Gfx.crisp(g, g2 -> {
                if (over) {
                    g2.setColor(MenuTheme.foregroundColor(34));
                    g2.fill(new Ellipse2D.Float(1f, 1f, getWidth() - 2f, getHeight() - 2f));
                }
                Glyphs.paint(g2, Glyphs.Kind.CLEAR, (getWidth() - 12f) / 2f, (getHeight() - 12f) / 2f, 12f,
                        MenuTheme.foregroundColor(over ? 235 : 150));
            });
        }
    }

    private static final class FilterChip extends JComponent {

        private static final int HEIGHT = 22;
        private static final int PAD = 8;
        private static final int GAP = 5;
        private static final int ICON = 12;

        private String text;
        private boolean active;
        private boolean over;
        private Runnable onClick = () -> {
        };

        FilterChip(String tooltip, String text) {
            this.text = text;
            setToolTipText(tooltip);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            Gfx.onHover(this, hovered -> over = hovered);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    onClick.run();
                }
            });
        }

        void setOnClick(Runnable onClick) {
            this.onClick = onClick;
        }

        void update(String text, boolean active) {
            this.text = text;
            this.active = active;
            revalidate();
            repaint();
        }

        private Font chipFont() {
            return MenuTheme.baseFont().deriveFont(Font.PLAIN, 11.5f);
        }

        @Override
        public Dimension getPreferredSize() {
            int textWidth = getFontMetrics(chipFont()).stringWidth(text);
            return new Dimension(PAD + ICON + GAP + textWidth + GAP + 10 + PAD, HEIGHT);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Gfx.crisp(g, g2 -> {
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
                int w = getWidth(), h = getHeight();
                if (active) {
                    g2.setColor(MenuTheme.accentColor(over ? 80 : 60));
                    g2.fillRoundRect(0, 0, w, h, 8, 8);
                } else if (over) {
                    g2.setColor(MenuTheme.foregroundColor(26));
                    g2.fillRoundRect(0, 0, w, h, 8, 8);
                }
                Color content = active ? MenuTheme.accentColor() : MenuTheme.foregroundColor(over ? 235 : 195);
                Glyphs.paint(g2, Glyphs.Kind.FUNNEL, PAD, (h - ICON) / 2f, ICON, content);
                g2.setFont(chipFont());
                FontMetrics fm = g2.getFontMetrics();
                g2.setColor(content);
                g2.drawString(text, PAD + ICON + GAP, (h - fm.getHeight()) / 2 + fm.getAscent());
                Glyphs.paint(g2, Glyphs.Kind.CHEVRON_DOWN, w - PAD - 10f, (h - 10f) / 2f, 10f, content);
            });
        }
    }
}
