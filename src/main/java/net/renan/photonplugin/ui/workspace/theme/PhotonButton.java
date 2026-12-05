package net.renan.photonplugin.ui.workspace.theme;

import net.renan.photonplugin.ui.browser.component.Gfx;

import javax.swing.*;
import java.awt.*;

@SuppressWarnings("serial")
class PhotonButton extends JButton {
    private static final Color RING_ON_FILL = new Color(255, 255, 255, 215);
    private final Palette palette;

    PhotonButton(String text, PhotonTheme.ButtonVariant variant) {
        super(text);
        palette = switch (variant) {
            case PRIMARY -> filled(PhotonTheme.accent(), PhotonTheme.accentHover(), PhotonTheme.accentPressed());
            case DANGER -> filled(PhotonTheme.DANGER, PhotonTheme.DANGER_HOVER, PhotonTheme.DANGER_PRESSED);
            case NEUTRAL, TOOL -> new Palette(PhotonTheme.neutral(0.14), PhotonTheme.neutral(0.22),
                    PhotonTheme.neutral(0.30), PhotonTheme.textForeground(), PhotonTheme.cardBorder(),
                    PhotonTheme.badgeForeground());
        };
        boolean compact = variant == PhotonTheme.ButtonVariant.TOOL;
        setForeground(palette.foreground());
        setOpaque(false);
        setContentAreaFilled(false);
        setFocusPainted(false);
        setRolloverEnabled(true);
        setBorder(compact ? BorderFactory.createEmptyBorder(5, 10, 5, 10) : BorderFactory.createEmptyBorder(7, 16, 7, 16));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFont(getFont().deriveFont(Font.PLAIN, compact ? 12f : 12.5f));
    }

    private static Palette filled(Color base, Color hover, Color pressed) {
        return new Palette(base, hover, pressed, Color.WHITE, pressed, RING_ON_FILL);
    }

    @Override
    protected void paintComponent(Graphics g) {
        ButtonModel model = getModel();
        boolean enabled = isEnabled();
        Color fill = !enabled ? PhotonTheme.faded(palette.base())
                : model.isPressed() ? palette.pressed()
                : model.isRollover() ? palette.hover() : palette.base();
        int arc = PhotonTheme.BUTTON_ARC;
        int w = getWidth() - 1;
        int h = getHeight() - 1;

        Gfx.smooth(g, g2 -> {
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, w, h, arc, arc);
            g2.setColor(enabled ? palette.border() : PhotonTheme.faded(palette.border()));
            g2.drawRoundRect(0, 0, w, h, arc, arc);
            if (isFocusOwner()) { // without this, people navigating with Tab can't see where the focus is
                g2.setColor(palette.ring());
                g2.setStroke(new BasicStroke(2f));
                g2.drawRoundRect(2, 2, w - 4, h - 4, arc - 3, arc - 3);
            }
        });
        super.paintComponent(g);
    }

    private record Palette(Color base, Color hover, Color pressed, Color foreground, Color border, Color ring) {
    }
}
