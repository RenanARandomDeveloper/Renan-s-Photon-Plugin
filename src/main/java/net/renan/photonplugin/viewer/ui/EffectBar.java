package net.renan.photonplugin.viewer.ui;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.viewer.neo.pack.FxPackArchive;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ItemEvent;
import java.util.List;
import java.util.function.Consumer;

// The list of the effects inside an fxpack; it is only visible while the previewed file is one. "updating" keeps the
// list being refilled from counting as the user choosing an effect.
@SuppressWarnings("serial")
final class EffectBar extends JPanel {
    private final JComboBox<FxPackArchive.Effect> selector = new JComboBox<>();
    private boolean updating;

    EffectBar(Consumer<FxPackArchive.Effect> onSelected) {
        super(new BorderLayout(6, 0));
        setOpaque(true);
        setBackground(new Color(0x23262c));
        setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        JLabel label = new JLabel(L10N.t("plugin.photon.resourcemenu.fx.viewer.pack_effect"));
        label.setForeground(new Color(0xa8adb5));
        add(label, BorderLayout.WEST);
        add(selector, BorderLayout.CENTER);
        selector.addItemListener(e -> {
            if (e.getStateChange() == ItemEvent.SELECTED && !updating
                    && selector.getSelectedItem() instanceof FxPackArchive.Effect effect) {
                onSelected.accept(effect);
            }
        });
        setVisible(false);
    }

    void setEffects(List<FxPackArchive.Effect> effects) {
        swap(effects.toArray(FxPackArchive.Effect[]::new), true);
    }

    void clear() {
        if (isVisible()) {
            swap(new FxPackArchive.Effect[0], false);
        }
    }

    private void swap(FxPackArchive.Effect[] effects, boolean visible) {
        updating = true;
        try {
            selector.setModel(new DefaultComboBoxModel<>(effects));
            if (visible) {
                selector.setSelectedIndex(0);
            }
        } finally {
            updating = false;
        }
        setVisible(visible);
        revalidate();
        repaint();
    }
}
