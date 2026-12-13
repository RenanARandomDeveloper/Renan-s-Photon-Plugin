package net.renan.photonplugin.viewer.ui;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.viewer.common.sim.PreviewMotion;
import net.renan.photonplugin.viewer.common.sim.PreviewMotionAdvice;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ItemEvent;
import java.util.function.Consumer;

// The path picker for effects that only show while moving (trails, ribbons, beams). It is only visible for such
// effects; "updating" keeps showing the current path from counting as the user picking one. The beam target only
// appears when the effect has beams.
@SuppressWarnings("serial")
final class MotionBar extends JPanel {
    private static final float RADIUS = 2f;
    private static final float PERIOD_SECONDS = 3f;

    private final JComboBox<Option> shape = new JComboBox<>();
    private final JComboBox<Option> target = new JComboBox<>();
    private final JLabel targetLabel;
    private final Consumer<PreviewMotion> onPicked;
    private boolean updating;

    MotionBar(Consumer<PreviewMotion> onPicked) {
        super(new FlowLayout(FlowLayout.LEFT, 6, 0));
        this.onPicked = onPicked;
        setOpaque(true);
        setBackground(new Color(0x23262c));
        setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        JLabel label = new JLabel(text("plugin.photon.resourcemenu.fx.viewer.motion", "Movement"));
        label.setForeground(new Color(0xa8adb5));
        add(label);
        add(shape);
        shape.addItem(new Option(text("plugin.photon.resourcemenu.fx.viewer.motion_circle", "Circle"), PreviewMotion.Mode.CIRCLE));
        shape.addItem(new Option(text("plugin.photon.resourcemenu.fx.viewer.motion_line", "Line"), PreviewMotion.Mode.LINE));
        shape.addItem(new Option(text("plugin.photon.resourcemenu.fx.viewer.motion_eight", "Figure eight"), PreviewMotion.Mode.EIGHT));
        shape.addItem(new Option(text("plugin.photon.resourcemenu.fx.viewer.motion_none", "None"), PreviewMotion.Mode.NONE));
        targetLabel = new JLabel(text("plugin.photon.resourcemenu.fx.viewer.motion_target", "Moves"));
        targetLabel.setForeground(new Color(0xa8adb5));
        add(targetLabel);
        add(target);
        target.addItem(new Option(text("plugin.photon.resourcemenu.fx.viewer.motion_target_effect", "Whole effect"), PreviewMotion.Target.EFFECT));
        target.addItem(new Option(text("plugin.photon.resourcemenu.fx.viewer.motion_target_beam_ends", "Beam ends only"), PreviewMotion.Target.BEAM_ENDS));
        shape.setToolTipText(text("plugin.photon.resourcemenu.fx.viewer.motion_hint", "Trails and beams only show while they move"));
        shape.addItemListener(this::changed);
        target.addItemListener(this::changed);
        setVisible(false);
    }

    // Keys are passed in full, as literals, so the translation lookup sees them in the code. The fallback shows only if
    // the language files lack the key.
    static String text(String key, String fallback) {
        try {
            String t = L10N.t(key);
            return t == null || t.isBlank() || t.equals(key) ? fallback : t;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    // Shows the bar for an effect with a trail or a beam, with the path that is playing
    void show(PreviewMotionAdvice advice, PreviewMotion motion) {
        updating = true;
        try {
            selectMode(motion.active() ? motion.mode() : PreviewMotion.Mode.NONE);
            target.setSelectedIndex(motion.target() == PreviewMotion.Target.BEAM_ENDS ? 1 : 0);
            targetLabel.setVisible(advice.hasBeams());
            target.setVisible(advice.hasBeams());
        } finally {
            updating = false;
        }
        setVisible(advice.offersOptions());
        revalidate();
        repaint();
    }

    void hideBar() {
        if (isVisible()) {
            setVisible(false);
            revalidate();
            repaint();
        }
    }

    PreviewMotion current() {
        PreviewMotion.Mode mode = ((PreviewMotion.Mode) ((Option) shape.getSelectedItem()).value());
        PreviewMotion.Target which = (PreviewMotion.Target) ((Option) target.getSelectedItem()).value();
        if (mode == PreviewMotion.Mode.NONE) {
            return PreviewMotion.NONE;
        }
        return new PreviewMotion(mode, which, RADIUS, PERIOD_SECONDS);
    }

    private void selectMode(PreviewMotion.Mode mode) {
        for (int i = 0; i < shape.getItemCount(); i++) {
            if (shape.getItemAt(i).value() == mode) {
                shape.setSelectedIndex(i);
                return;
            }
        }
    }

    private void changed(ItemEvent e) {
        if (e.getStateChange() == ItemEvent.SELECTED && !updating) {
            onPicked.accept(current());
        }
    }

    private record Option(String label, Object value) {
        @Override
        public String toString() {
            return label;
        }
    }
}
