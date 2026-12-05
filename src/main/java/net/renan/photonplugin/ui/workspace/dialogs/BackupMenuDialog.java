package net.renan.photonplugin.ui.workspace.dialogs;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.backup.BackupService;
import net.renan.photonplugin.backup.BackupService.BackupType;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.workspace.dialogs.PickerDialog.Mode;
import net.renan.photonplugin.ui.workspace.theme.PhotonTheme;
import net.renan.photonplugin.ui.workspace.util.DialogUtils;
import net.renan.photonplugin.ui.workspace.util.SwingWorkers;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiConsumer;

import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.NEUTRAL;
import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.PRIMARY;

public final class BackupMenuDialog {
    private static final String KEY = "photon.backupMenu";
    private static final int MIN_BUTTON_WIDTH = 220;
    private static final String MULTI_EXPORT_FILE_NAME = "photon_backups_export.zip";
    private static final DateTimeFormatter MANUAL_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss");
    private static final DateTimeFormatter AUTOMATIC_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    private BackupMenuDialog() {
    }

    public static void show(MCreator mcreator) {
        if (DialogUtils.reuse(mcreator, KEY)) {
            return;
        }
        String title = L10N.t("plugin.photon.workspacemenu.backup.title");
        File workspace = mcreator.getWorkspaceFolder();
        if (workspace == null) {
            warnNotFound(mcreator, title);
            return;
        }
        BackupService backup = BackupService.forWorkspace(workspace);

        JDialog dialog = new JDialog(mcreator, title, false);
        DialogUtils.closeWhenIdle(dialog);
        DialogUtils.track(mcreator, KEY, dialog);

        JButton backupNow = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.backup.now"), PRIMARY, () -> backupNow(dialog, backup, title));
        JButton export = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.backup.export"), NEUTRAL, () -> exportBackups(dialog, backup));
        JButton restore = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.backup.restore"), NEUTRAL, () -> restoreBackup(dialog, backup));
        JButton explore = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.backup.explore"), NEUTRAL, () -> exploreBackup(dialog, backup));
        JButton delete = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.backup.delete"), NEUTRAL, () -> deleteBackups(dialog, backup));
        JButton openFolder = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.backup.open_folder"), NEUTRAL,
                () -> openBackupsFolder(dialog, backup, title));
        JButton close = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.close"), NEUTRAL, dialog::dispose);

        DialogUtils.present(dialog, mcreator, content(backupNow, export, restore, explore, delete, openFolder, close), close,
                false);
    }

    static JPanel content(JButton backupNow, JButton export, JButton restore, JButton explore, JButton delete,
                          JButton openFolder, JButton close) {
        equalizeWidths(backupNow, export, restore, explore, delete, openFolder);

        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(16, 16, 8, 16));
        body.add(PhotonTheme.card(L10N.t("plugin.photon.workspacemenu.backup.section.create"), captioned(backupNow, L10N.t("plugin.photon.workspacemenu.backup.now.caption"))));
        body.add(Box.createVerticalStrut(14));
        body.add(PhotonTheme.card(L10N.t("plugin.photon.workspacemenu.backup.section.manage"),
                captioned(export, L10N.t("plugin.photon.workspacemenu.backup.export.caption")),
                captioned(restore, L10N.t("plugin.photon.workspacemenu.backup.restore.caption")),
                captioned(explore, L10N.t("plugin.photon.workspacemenu.backup.explore.caption")),
                captioned(delete, L10N.t("plugin.photon.workspacemenu.backup.delete.caption")),
                captioned(openFolder, L10N.t("plugin.photon.workspacemenu.backup.open_folder.caption"))));
        return DialogUtils.withButtons(body, close);
    }

    private static void backupNow(JDialog dialog, BackupService backup, String title) {
        SwingWorkers.run(dialog, backup::createManualBackup,
                created -> JOptionPane.showMessageDialog(dialog,
                        L10N.t("plugin.photon.workspacemenu.backup.now.success", created != null ? created.getAbsolutePath() : ""),
                        title, JOptionPane.INFORMATION_MESSAGE),
                ex -> DialogUtils.fail(dialog, title, reason -> L10N.t("plugin.photon.workspacemenu.backup.now.failure", reason),
                        "Failed to create manual backup.", ex));
    }

    private static void openBackupsFolder(JDialog dialog, BackupService backup, String title) {
        File root = backup.getBackupsRootFolder();
        if (root == null) {
            warnNotFound(dialog, title);
            return;
        }
        DialogUtils.openFolder(dialog, root, title,
                reason -> L10N.t("plugin.photon.workspacemenu.backup.open_folder.failure", reason));
    }

    private static void exportBackups(JDialog owner, BackupService backup) {
        String title = L10N.t("plugin.photon.workspacemenu.backup.export.title");
        pick(owner, backup, Mode.EXPORT, title, "plugin.photon.workspacemenu.backup.export.none_found",
                "plugin.photon.workspacemenu.backup.export.confirm", (dialog, files) -> {
                    String suggested = files.size() == 1
                            ? files.get(0).getName().replaceAll("(?i)\\.zip$", "") + ".zip"
                            : MULTI_EXPORT_FILE_NAME;
                    File destination = ExportFileChooser.chooseDestination(dialog,
                            L10N.t("plugin.photon.workspacemenu.backup.export.choose_destination"), suggested, "zip");
                    if (destination == null) {
                        return;
                    }
                    PickerDialog.execute(dialog, title, () -> {
                        for (File file : files) {
                            // exporting over the backup itself would truncate it before it gets read
                            if (sameFile(file, destination)) {
                                throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.export.dest_is_source", file.getName()));
                            }
                        }
                        backup.exportBackups(files, destination);
                        return destination;
                    }, exported -> {
                        PhotonLog.info("Exported %d backup(s) to %s", files.size(), exported.getAbsolutePath());
                        return L10N.t("plugin.photon.workspacemenu.backup.export.success", exported.getAbsolutePath());
                    }, reason -> L10N.t("plugin.photon.workspacemenu.backup.export.failure", reason), "Failed to export backup.");
                });
    }

    private static void restoreBackup(JDialog owner, BackupService backup) {
        String title = L10N.t("plugin.photon.workspacemenu.backup.restore");
        pick(owner, backup, Mode.RESTORE, title, "plugin.photon.workspacemenu.backup.restore.none_found",
                "plugin.photon.workspacemenu.backup.restore.confirm", (dialog, files) -> {
                    File selected = files.get(0);
                    if (!PickerDialog.confirm(dialog, title, L10N.t("plugin.photon.workspacemenu.backup.restore.confirm_message", selected.getName()))) {
                        return;
                    }
                    PickerDialog.execute(dialog, title, () -> {
                        backup.restoreBackup(selected);
                        return selected;
                    }, restored -> L10N.t("plugin.photon.workspacemenu.backup.restore.success"), reason -> L10N.t("plugin.photon.workspacemenu.backup.restore.failure", reason), "Failed to restore backup.");
                });
    }

    // Opens a backup as a tree, to restore only some of its folders and files.
    private static void exploreBackup(JDialog owner, BackupService backup) {
        String title = L10N.t("plugin.photon.workspacemenu.backup.explore.title");
        pick(owner, backup, Mode.EXPLORE, title, "plugin.photon.workspacemenu.backup.explore.none_found",
                "plugin.photon.workspacemenu.backup.explore.confirm",
                (dialog, files) -> BackupExplorerDialog.open(dialog, backup, files.get(0)));
    }

    private static void deleteBackups(JDialog owner, BackupService backup) {
        String title = L10N.t("plugin.photon.workspacemenu.backup.delete.title");
        pick(owner, backup, Mode.DELETE, title, "plugin.photon.workspacemenu.backup.delete.none_found",
                "plugin.photon.workspacemenu.backup.delete.confirm", (dialog, files) -> {
                    if (!PickerDialog.confirm(dialog, title, L10N.t("plugin.photon.workspacemenu.backup.delete.confirm_message", files.size()))) {
                        return;
                    }
                    PickerDialog.execute(dialog, title, () -> backup.deleteBackups(files), count -> {
                        PhotonLog.info("Deleted %d backup(s) via the Photon menu.", count);
                        return L10N.t("plugin.photon.workspacemenu.backup.delete.success", count);
                    }, reason -> L10N.t("plugin.photon.workspacemenu.backup.delete.failure", reason), "Failed to delete backup.");
                });
    }

    // Lists the backups off the event thread (that reads the disk) and then shows them in the picker.
    private static void pick(JDialog owner, BackupService backup, Mode mode, String title, String noneFoundKey,
                             String confirmKey, BiConsumer<JDialog, List<File>> onConfirm) {
        SwingWorkers.run(owner, () -> sections(backup),
                sections -> PickerDialog.show(owner, mode, title, L10N.t(noneFoundKey), new Picker(mode.multi(), sections),
                        L10N.t(confirmKey), onConfirm),
                ex -> DialogUtils.fail(owner, title, reason -> L10N.t("plugin.photon.workspacemenu.backup.list.failure", reason),
                        "Failed to list the backups.", ex));
    }

    private static List<Picker.Section> sections(BackupService backup) {
        return List.of(
                section(backup, BackupType.MANUAL, L10N.t("plugin.photon.workspacemenu.backup.export.type_manual"), MANUAL_DATE),
                section(backup, BackupType.AUTOMATIC, L10N.t("plugin.photon.workspacemenu.backup.export.type_automatic"), AUTOMATIC_DATE));
    }

    private static Picker.Section section(BackupService backup, BackupType type, String title,
                                          DateTimeFormatter format) {
        List<Picker.Row> rows = backup.listAvailableBackups(type).stream()
                .filter(File::exists)
                .map(file -> new Picker.Row(file, file.getName(), created(file, format)))
                .toList();
        return new Picker.Section(title, rows);
    }

    private static String created(File file, DateTimeFormatter format) {
        try {
            return BackupService.getBackupCreationDate(file).format(format);
        } catch (Exception ex) {
            return "--";
        }
    }

    private static boolean sameFile(File a, File b) {
        try {
            return b.exists() && Files.isSameFile(a.toPath(), b.toPath());
        } catch (IOException ex) {
            return false;
        }
    }

    private static void warnNotFound(Component parent, String title) {
        JOptionPane.showMessageDialog(parent, L10N.t("plugin.photon.workspacemenu.backup.open_folder.not_found"), title, JOptionPane.WARNING_MESSAGE);
    }

    private static JPanel captioned(JButton button, String caption) {
        return DialogUtils.withCaption(button, caption);
    }

    private static void equalizeWidths(JButton... buttons) {
        int widest = Arrays.stream(buttons).mapToInt(button -> button.getPreferredSize().width).max().orElse(0);
        int width = Math.max(MIN_BUTTON_WIDTH, widest);
        for (JButton button : buttons) {
            int height = button.getPreferredSize().height;
            button.setPreferredSize(new Dimension(width, height));
            button.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        }
    }
}
