package net.renan.photonplugin.viewer.ui;

import javax.swing.*;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Supplier;

// Keeps the divider of a browser / preview split pane as a share of its width, so it follows the window when it is
// resized. The share is kept in the PreviewSettings of the workspace and is the same in every menu. The preview can
// also be maximized, which hides the other side.
final class PreviewSplit {
    static final double DEFAULT_SHARE = 0.50;
    private static final double MIN_SHARE = 0.10;
    private static final double MAX_SHARE = 0.90;
    private static final String PROPERTY = "photon.preview.split";

    private final JSplitPane split;
    private PreviewSettings settings;
    private boolean bound;
    private boolean proportional;
    private boolean userMoved;
    private boolean maximized;
    private Double pendingShare;
    private double shareBeforeMaximize = DEFAULT_SHARE;
    private int dividerSizeBeforeMaximize;
    private Component hiddenSide;

    private PreviewSplit(JSplitPane split) {
        this.split = split;
        if (split.getUI() instanceof BasicSplitPaneUI ui && ui.getDivider() != null) {
            ui.getDivider().addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (!maximized) {
                        userMoved = true;
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!maximized) {
                        SwingUtilities.invokeLater(PreviewSplit.this::saveCurrentShare);
                    }
                }
            });
        }
        split.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                onResized();
            }
        });
    }

    static PreviewSplit of(JSplitPane split) {
        if (split.getClientProperty(PROPERTY) instanceof PreviewSplit existing) {
            return existing;
        }
        PreviewSplit created = new PreviewSplit(split);
        split.putClientProperty(PROPERTY, created);
        return created;
    }

    static void proportional(JSplitPane split) {
        of(split).proportional = true;
        split.setResizeWeight(DEFAULT_SHARE);
    }

    static boolean isValidShare(double share) {
        return share >= MIN_SHARE && share <= MAX_SHARE;
    }

    void bind(Supplier<PreviewSettings> source) {
        if (!bound) {
            bound = true;
            settings = source.get();
            if (settings != null) {
                settings.join(this);
            }
        }
        if (settings != null && settings.share() != null) {
            adopt(settings.share());
        }
    }

    boolean isMaximized() {
        return maximized;
    }

    void restore() {
        if (maximized) {
            return;
        }
        adopt(null);
        if (settings != null) {
            settings.publish(this, null);
        }
    }

    // Takes a share (the default one for null). A pane that has no width yet applies it on its first resize.
    void adopt(Double share) {
        double value = share == null ? DEFAULT_SHARE : share;
        userMoved = share != null;
        pendingShare = null;
        if (maximized) {
            shareBeforeMaximize = value;
        } else if (split.getWidth() > 0) {
            apply(value);
        } else {
            pendingShare = value;
        }
    }

    void setMaximized(boolean value, Component previewSide) {
        if (value == maximized) {
            return;
        }
        if (value) {
            Component other = previewSide == split.getLeftComponent() ? split.getRightComponent() : split.getLeftComponent();
            if (other == null) {
                return;
            }
            shareBeforeMaximize = currentShare();
            dividerSizeBeforeMaximize = split.getDividerSize();
            hiddenSide = other;
            maximized = true;
            other.setVisible(false);
            split.setDividerSize(0);
        } else {
            maximized = false;
            hiddenSide.setVisible(true);
            hiddenSide = null;
            split.setDividerSize(dividerSizeBeforeMaximize);
            apply(shareBeforeMaximize);
        }
        split.revalidate();
        split.repaint();
    }

    // Until the user moves the divider, a proportional pane goes back to the default share when it is resized.
    private void onResized() {
        if (maximized || split.getWidth() <= 0) {
            return;
        }
        if (pendingShare != null) {
            apply(pendingShare);
            pendingShare = null;
        } else if (proportional && !userMoved) {
            apply(DEFAULT_SHARE);
        }
    }

    private void apply(double share) {
        if (split.getWidth() > 0) {
            split.setDividerLocation((int) Math.round((split.getWidth() - split.getDividerSize()) * share));
        }
    }

    private double currentShare() {
        int available = split.getWidth() - split.getDividerSize();
        return available > 0 ? (double) split.getDividerLocation() / available : DEFAULT_SHARE;
    }

    private void saveCurrentShare() {
        double share = currentShare();
        if (settings != null && isValidShare(share)) {
            settings.publish(this, share);
        }
    }
}
