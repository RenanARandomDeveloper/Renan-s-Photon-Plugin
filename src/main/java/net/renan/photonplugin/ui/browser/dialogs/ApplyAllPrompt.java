package net.renan.photonplugin.ui.browser.dialogs;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.component.EdtSupport;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowListener;
import java.util.Arrays;

public final class ApplyAllPrompt {

    private static final int MIN_ITEMS = 2;
    private static final Answer CLOSED = new Answer(JOptionPane.CLOSED_OPTION, false);

    private ApplyAllPrompt() {
    }

    public static boolean offeredFor(int totalItems) {
        return totalItems >= MIN_ITEMS;
    }

    public static Answer ask(Component parent, String title, String message, Object[] options, boolean offerApplyAll) {
        return show(parent, title, message, options, offerApplyAll, false);
    }

    public static Answer askUndismissable(Component parent, String title, String message, Object[] options, boolean offerApplyAll) {
        return show(parent, title, message, options, offerApplyAll, true);
    }

    private static Answer show(Component parent, String title, String message, Object[] options,
                               boolean offerApplyAll, boolean undismissable) {
        Answer answer = EdtSupport.onEdt(() -> {
            JCheckBox applyAll = offerApplyAll ? new JCheckBox(L10N.t("plugin.photon.resourcemenu.overwrite.apply.to.all")) : null;
            Object content = applyAll != null ? new Object[]{message, applyAll} : message;
            int option = undismissable
                    ? showUndismissable(parent, title, content, options)
                    : JOptionPane.showOptionDialog(parent, content, title, JOptionPane.DEFAULT_OPTION,
                    JOptionPane.WARNING_MESSAGE, null, options, options[0]);
            return new Answer(option, applyAll != null && applyAll.isSelected());
        });
        return answer != null ? answer : CLOSED;
    }

    private static int showUndismissable(Component parent, String title, Object content, Object[] options) {
        JOptionPane pane = new JOptionPane(content, JOptionPane.WARNING_MESSAGE, JOptionPane.DEFAULT_OPTION, null, options, options[0]);
        JDialog dialog = pane.createDialog(parent, title);
        try {
            dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
            for (WindowListener listener : dialog.getWindowListeners()) {
                dialog.removeWindowListener(listener);
            }
            dialog.getRootPane().registerKeyboardAction(ev -> {
                    },
                    KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
            dialog.setVisible(true);
        } finally {
            dialog.dispose();
        }
        return Arrays.asList(options).indexOf(pane.getValue());
    }

    public record Answer(int option, boolean applyToAll) {
    }
}
