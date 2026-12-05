package net.renan.photonplugin.ui.browser.dialogs;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.component.EdtSupport;

import javax.swing.*;
import java.awt.*;
import java.util.List;

public final class MenuDialogs {

    private MenuDialogs() {
    }

    public static void show(Component parent, String message, String title, int type) {
        EdtSupport.onEdtVoid(() -> JOptionPane.showMessageDialog(parent, message, title, type));
    }

    public static void info(Component parent, String message) {
        EdtSupport.onEdtVoid(() -> JOptionPane.showMessageDialog(parent, message));
    }

    public static void error(Component parent, String message) {
        show(parent, message, errorTitle(), JOptionPane.ERROR_MESSAGE);
    }

    public static void warning(Component parent, String message) {
        show(parent, message, errorTitle(), JOptionPane.WARNING_MESSAGE);
    }

    public static void notice(Component parent, String message) {
        show(parent, message, errorTitle(), JOptionPane.INFORMATION_MESSAGE);
    }

    public static void nothingSelected(Component parent) {
        notice(parent, L10N.t("plugin.photon.resourcemenu.operation.nothing.selected"));
    }

    public static int confirmWarning(Component parent, Object message) {
        return JOptionPane.showConfirmDialog(parent, message, L10N.t("plugin.photon.resourcemenu.operation.warning"),
                JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
    }

    public static boolean requireSelection(Component parent, List<?> files, List<?> folders) {
        boolean selected = !files.isEmpty() || !folders.isEmpty();
        if (!selected) nothingSelected(parent);
        return selected;
    }

    public static void canceled(Component parent) {
        info(parent, L10N.t("plugin.photon.resourcemenu.operation.canceled"));
    }

    public static String ask(Component parent, String message, String initialValue) {
        String input = EdtSupport.onEdt(() -> JOptionPane.showInputDialog(parent, message, initialValue));
        return input == null ? null : input.trim();
    }

    private static String errorTitle() {
        return L10N.t("plugin.photon.resourcemenu.operation.error");
    }
}
