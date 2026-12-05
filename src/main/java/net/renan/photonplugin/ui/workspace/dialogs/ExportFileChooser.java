package net.renan.photonplugin.ui.workspace.dialogs;

import net.mcreator.ui.init.L10N;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;
import java.util.Locale;


public final class ExportFileChooser {

    private static File lastUsedDirectory;

    private ExportFileChooser() {
    }

    public static File chooseDestination(Window owner, String dialogTitle, String suggestedName, String extension) {
        boolean reusable = lastUsedDirectory != null && lastUsedDirectory.isDirectory();
        JFileChooser chooser = new JFileChooser(reusable ? lastUsedDirectory : null);
        chooser.setDialogTitle(dialogTitle);
        chooser.setSelectedFile(new File(suggestedName));
        chooser.setFileFilter(new FileNameExtensionFilter(extension.toUpperCase(Locale.ROOT), extension));
        if (chooser.showSaveDialog(owner) != JFileChooser.APPROVE_OPTION) {
            return null;
        }

        File selected = chooser.getSelectedFile();
        String suffix = "." + extension;
        boolean hasSuffix = selected.getName().toLowerCase(Locale.ROOT).endsWith(suffix.toLowerCase(Locale.ROOT));
        File destination = hasSuffix ? selected : new File(selected.getParentFile(), selected.getName() + suffix);
        lastUsedDirectory = destination.getParentFile();

        boolean overwrite = !destination.exists() || JOptionPane.showConfirmDialog(owner,
                L10N.t("plugin.photon.workspacemenu.export.overwrite_confirm", destination.getName()), dialogTitle, JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
        return overwrite ? destination : null;
    }
}
