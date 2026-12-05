package net.renan.photonplugin.ui.browser.dialogs;

import com.formdev.flatlaf.util.SystemFileChooser;
import net.mcreator.preferences.PreferencesManager;
import net.renan.photonplugin.io.PhotonLog;

import javax.swing.*;
import java.awt.*;
import java.io.File;

public final class DirectoryDialogs {

    private static volatile boolean nativeUnavailable;
    private static File lastDir = new File(System.getProperty("user.home"));

    private DirectoryDialogs() {
    }

    public static File chooseDirectory(Window parent) {
        File selected;
        if (nativePreferred()) {
            try {
                selected = chooseNative(parent);
            } catch (LinkageError unavailable) {
                nativeUnavailable = true;
                PhotonLog.info("Native directory chooser is not available in this MCreator version; using the Swing chooser");
                selected = chooseSwing(parent);
            }
        } else {
            selected = chooseSwing(parent);
        }
        if (selected != null) {
            lastDir = selected.getParentFile() != null ? selected.getParentFile() : selected;
        }
        return selected;
    }

    private static boolean nativePreferred() {
        if (nativeUnavailable) return false;
        try {
            return PreferencesManager.PREFERENCES.ui.nativeFileChooser.get();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static File chooseNative(Window parent) {
        SystemFileChooser chooser = new SystemFileChooser();
        chooser.setFileSelectionMode(SystemFileChooser.DIRECTORIES_ONLY);
        if (lastDir != null && lastDir.isDirectory()) {
            chooser.setCurrentDirectory(lastDir);
        }
        return chooser.showOpenDialog(parent) == SystemFileChooser.APPROVE_OPTION ? chooser.getSelectedFile() : null;
    }

    private static File chooseSwing(Window parent) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (lastDir != null && lastDir.isDirectory()) {
            chooser.setCurrentDirectory(lastDir);
        }
        return chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile() : null;
    }
}
