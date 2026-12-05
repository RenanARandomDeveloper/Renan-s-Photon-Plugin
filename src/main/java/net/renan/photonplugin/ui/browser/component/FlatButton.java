package net.renan.photonplugin.ui.browser.component;

import javax.swing.*;
import java.awt.*;

public class FlatButton extends JButton {

    private static final int ARC = 10;

    public FlatButton(String text) {
        super(text);
        setRolloverEnabled(true);
        setContentAreaFilled(false);
        setOpaque(false);
        setFocusPainted(false);
        setIconTextGap(6);
    }

    @Override
    protected void paintComponent(Graphics g) {
        ButtonModel model = getModel();
        if (isEnabled() && (model.isPressed() || model.isRollover())) {
            Gfx.smooth(g, g2 -> {
                g2.setColor(MenuTheme.foregroundColor(model.isPressed() ? 42 : 24));
                g2.fillRoundRect(0, 1, getWidth(), getHeight() - 2, ARC, ARC);
            });
        }
        super.paintComponent(g);
    }
}
