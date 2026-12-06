package net.renan.photonplugin.ui.workspace.dialogs;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.workspace.theme.PhotonTheme;
import net.renan.photonplugin.ui.workspace.util.DialogUtils;
import net.renan.photonplugin.ui.workspace.util.SwingWorkers;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.Function;

import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.*;

final class PickerDialog {
    private PickerDialog() {
    }

    static void show(Window owner, Mode mode, String title, String noneFound, Picker picker, String confirmLabel,
                     BiConsumer<JDialog, List<File>> onConfirm) {
        if (picker.isEmpty()) {
            JOptionPane.showMessageDialog(owner, noneFound, title, JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        JDialog dialog = new JDialog(owner, title, Dialog.ModalityType.DOCUMENT_MODAL);
        DialogUtils.closeWhenIdle(dialog);

        JButton confirm = PhotonTheme.button(confirmLabel, mode.variant, () -> {
            List<File> files = picker.selected();
            if (!files.isEmpty() && !SwingWorkers.isBusy(dialog)) {
                onConfirm.accept(dialog, files);
            }
        });
        JButton cancel = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.close"), NEUTRAL, dialog::dispose);

        Runnable refresh = () -> confirm.setEnabled(!picker.selected().isEmpty());
        picker.onSelectionChange(refresh);
        refresh.run();

        picker.onDoubleClick(file -> {
            if (!SwingWorkers.isBusy(dialog)) {
                onConfirm.accept(dialog, List.of(file));
            }
        });
        if (mode.deleteKeys) {
            Runnable deleteSelected = () -> {
                if (confirm.isEnabled()) {
                    confirm.doClick();
                }
            };
            for (int key : new int[]{KeyEvent.VK_DELETE, KeyEvent.VK_BACK_SPACE}) {
                DialogUtils.bindShortcut(picker.component(), KeyStroke.getKeyStroke(key, 0), deleteSelected);
            }
        }

        DialogUtils.present(dialog, owner, content(picker, cancel, confirm), mode.enterConfirms ? confirm : cancel,
                true);
    }

    static JPanel content(Picker picker, JButton cancel, JButton confirm) {
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        content.add(picker.component(), BorderLayout.CENTER);
        content.add(DialogUtils.bottomButtonRow(cancel, confirm), BorderLayout.SOUTH);
        return content;
    }

    static boolean confirm(Component parent, String title, String message) {
        return JOptionPane.showConfirmDialog(parent, message, title, JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    static <T> void execute(JDialog dialog, String title, Callable<T> task, Function<T, String> successMessage,
                            Function<String, String> failureMessage, String failureLog) {
        SwingWorkers.run(dialog, task, result -> {
            JOptionPane.showMessageDialog(dialog, successMessage.apply(result), title,
                    JOptionPane.INFORMATION_MESSAGE);
            dialog.dispose();
        }, ex -> DialogUtils.fail(dialog, title, failureMessage, failureLog, ex));
    }

    enum Mode {
        ADD(PRIMARY, true, false, true),
        EXPORT(PRIMARY, true, false, true),
        RESTORE(PRIMARY, false, false, false),
        EXPLORE(PRIMARY, true, false, false), // read-only, so Enter can open it
        DELETE(DANGER, false, true, true);

        private final PhotonTheme.ButtonVariant variant;
        private final boolean enterConfirms;
        private final boolean deleteKeys;
        private final boolean multi;

        Mode(PhotonTheme.ButtonVariant variant, boolean enterConfirms, boolean deleteKeys, boolean multi) {
            this.variant = variant;
            this.enterConfirms = enterConfirms;
            this.deleteKeys = deleteKeys;
            this.multi = multi;
        }

        // Whether the picker lets the user select several backups.
        boolean multi() {
            return multi;
        }
    }
}
