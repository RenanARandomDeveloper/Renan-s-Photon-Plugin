package net.renan.photonplugin.ui.workspace.dialogs;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.backup.BackupService;
import net.renan.photonplugin.backup.BackupService.BackupType;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.preferences.PhotonSettings;
import net.renan.photonplugin.ui.OnEdit;
import net.renan.photonplugin.ui.UiUtils;
import net.renan.photonplugin.ui.workspace.MenuBar;
import net.renan.photonplugin.ui.workspace.theme.PhotonTheme;
import net.renan.photonplugin.ui.workspace.util.DialogUtils;
import net.renan.photonplugin.ui.workspace.util.SwingWorkers;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;

import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.NEUTRAL;
import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.PRIMARY;

public final class SettingsDialog {
    private static final String KEY = "photon.settingsMenu";

    private SettingsDialog() {
    }

    public static void show(MCreator mcreator) {
        if (DialogUtils.reuse(mcreator, KEY)) {
            return;
        }
        String title = L10N.t("plugin.photon.workspacemenu.settings.title");
        JDialog dialog = new JDialog(mcreator, title, false);
        DialogUtils.closeWhenIdle(dialog);
        DialogUtils.track(mcreator, KEY, dialog);

        Form form = new Form(PhotonSettings.of(mcreator.getWorkspaceFolder()));
        JButton save = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.settings.save"), PRIMARY, () -> {
            if (form.validate()) {
                save(dialog, mcreator, title, form.read());
            }
        });
        JButton defaults = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.settings.defaults"), NEUTRAL, () -> form.load(PhotonSettings.DEFAULTS));
        JButton cancel = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.settings.cancel"), NEUTRAL, dialog::dispose);

        DialogUtils.present(dialog, mcreator, DialogUtils.withButtons(form.panel(), defaults, cancel, save), save,
                false);
    }

    private static void save(JDialog dialog, MCreator mcreator, String title, PhotonSettings next) {
        File workspace = mcreator.getWorkspaceFolder();
        if (next.equals(PhotonSettings.of(workspace))) {
            dialog.dispose();
            return;
        }
        Consumer<Exception> onFailure = ex -> DialogUtils.fail(dialog, title, reason -> L10N.t("plugin.photon.workspacemenu.settings.failure", reason),
                "Failed to save Photon settings.", ex);
        SwingWorkers.run(dialog, () -> backupsOverLimit(workspace, next), excess -> {
            if (excess > 0 && !PickerDialog.confirm(dialog, title, L10N.t("plugin.photon.workspacemenu.settings.backup.lower_limit_confirm", excess))) {
                return;
            }
            SwingWorkers.run(dialog, () -> {
                PhotonSettings.save(workspace, next);
                BackupService.forWorkspace(workspace).applySettings();
                return next;
            }, saved -> {
                PhotonLog.info("Photon settings saved: %s", saved);
                MenuBar.updateVisibility(mcreator);
                dialog.dispose();
            }, onFailure);
        }, onFailure);
    }

    private static int backupsOverLimit(File workspace, PhotonSettings next) {
        if (!next.backupEnabled()) {
            return 0;
        }
        BackupService backup = BackupService.forWorkspace(workspace);
        return excess(backup, BackupType.MANUAL, next.manualMaxBackups())
                + excess(backup, BackupType.AUTOMATIC, next.autoMaxBackups());
    }

    private static int excess(BackupService backup, BackupType type, int max) {
        return Math.max(0, backup.listAvailableBackups(type).size() - max);
    }

    private static final class Form {
        private final JCheckBox backupEnabled = check(L10N.t("plugin.photon.workspacemenu.settings.backup.enabled"));
        private final JCheckBox autoEnabled = check(L10N.t("plugin.photon.workspacemenu.settings.backup.auto_enabled"));
        private final Field manualMax = new Field();
        private final Field autoMax = new Field();
        private final List<Field> limits = List.of(manualMax, autoMax);

        Form(PhotonSettings settings) {
            backupEnabled.addActionListener(e -> syncEnabled());
            autoEnabled.addActionListener(e -> syncEnabled());
            load(settings);
        }

        private static JCheckBox check(String label) {
            JCheckBox box = new JCheckBox(label);
            box.setOpaque(false);
            return box;
        }

        private static JPanel column(JComponent... items) {
            JPanel panel = new JPanel();
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
            panel.setOpaque(false);
            panel.setAlignmentX(Component.LEFT_ALIGNMENT);
            for (JComponent item : items) {
                item.setAlignmentX(Component.LEFT_ALIGNMENT);
                panel.add(item);
            }
            return panel;
        }

        private static JPanel captioned(JCheckBox box, String caption) {
            return column(box, caption(caption, 26));
        }

        private static JPanel row(String label, Field field, String caption) {
            JPanel line = new JPanel(new BorderLayout(12, 0));
            line.setOpaque(false);
            line.add(new JLabel(label), BorderLayout.CENTER);
            line.add(field.spinner, BorderLayout.EAST);
            return column(line, caption(caption, 0), field.feedback);
        }

        private static JLabel caption(String caption, int indent) {
            String text = UiUtils.escapeHtml(caption);
            JLabel label = DialogUtils.mutedCaption();
            label.setText("<html><body style='width:330px'>" + text + "</body></html>");
            label.setBorder(BorderFactory.createEmptyBorder(2, indent, 0, 0));
            return label;
        }

        void load(PhotonSettings s) {
            backupEnabled.setSelected(s.backupEnabled());
            autoEnabled.setSelected(s.autoBackupEnabled());
            manualMax.set(s.manualMaxBackups());
            autoMax.set(s.autoMaxBackups());
            syncEnabled();
        }

        boolean validate() {
            var invalid = limits.stream().filter(field -> !field.isValid()).findFirst();
            invalid.ifPresent(Field::focus);
            return invalid.isEmpty();
        }

        PhotonSettings read() {
            return new PhotonSettings(backupEnabled.isSelected(), autoEnabled.isSelected(), manualMax.value(),
                    autoMax.value());
        }

        private void syncEnabled() {
            boolean backup = backupEnabled.isSelected();
            autoEnabled.setEnabled(backup);
            manualMax.enable(backup);
            autoMax.enable(backup && autoEnabled.isSelected());
        }

        JPanel panel() {
            JPanel body = new JPanel();
            body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
            body.setBorder(BorderFactory.createEmptyBorder(16, 16, 12, 16));
            body.add(PhotonTheme.card(L10N.t("plugin.photon.workspacemenu.settings.backup.section"),
                    captioned(backupEnabled, L10N.t("plugin.photon.workspacemenu.settings.backup.enabled.caption")),
                    captioned(autoEnabled, L10N.t("plugin.photon.workspacemenu.settings.backup.auto_enabled.caption")),
                    row(L10N.t("plugin.photon.workspacemenu.settings.backup.manual_max"), manualMax,
                            L10N.t("plugin.photon.workspacemenu.settings.backup.manual_max.caption")),
                    row(L10N.t("plugin.photon.workspacemenu.settings.backup.auto_max"), autoMax,
                            L10N.t("plugin.photon.workspacemenu.settings.backup.auto_max.caption"))));
            return body;
        }
    }

    private static final class Field {
        private static final int MIN = PhotonSettings.MIN_BACKUPS;
        private static final int MAX = PhotonSettings.MAX_BACKUPS;

        private final JSpinner spinner = new JSpinner(new SpinnerNumberModel(MIN, MIN, MAX, 1));
        private final JFormattedTextField text;
        private final JLabel feedback = DialogUtils.mutedCaption();

        private Field() {
            spinner.setEditor(new JSpinner.NumberEditor(spinner, "0"));
            Dimension size = new Dimension(90, spinner.getPreferredSize().height);
            spinner.setPreferredSize(size);
            spinner.setMaximumSize(size);
            text = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
            feedback.setBorder(BorderFactory.createEmptyBorder(2, 0, 0, 0));
            text.getDocument().addDocumentListener((OnEdit) this::refresh);
            refresh();
        }

        void set(int value) {
            spinner.setValue(value);
        }

        void enable(boolean enabled) {
            spinner.setEnabled(enabled);
            refresh();
        }

        void focus() {
            text.requestFocusInWindow();
        }

        boolean isValid() {
            return !spinner.isEnabled() || inRange(typed());
        }

        int value() {
            Integer typed = typed();
            return inRange(typed) ? typed : ((Number) spinner.getValue()).intValue();
        }

        private Integer typed() {
            try {
                return Integer.parseInt(text.getText().strip());
            } catch (NumberFormatException e) {
                return null;
            }
        }

        private boolean inRange(Integer n) {
            return n != null && n >= MIN && n <= MAX;
        }

        private void refresh() {
            Integer typed = typed();
            boolean enabled = spinner.isEnabled();
            feedback.setForeground(enabled && !inRange(typed) ? PhotonTheme.DANGER : PhotonTheme.WARNING);
            feedback.setText(!enabled ? " " : switch (typed) {
                case null -> L10N.t("plugin.photon.workspacemenu.settings.limit.invalid", MIN, MAX);
                case Integer n when n < MIN -> L10N.t("plugin.photon.workspacemenu.settings.limit.below_min", MIN);
                case Integer n when n > MAX -> L10N.t("plugin.photon.workspacemenu.settings.limit.above_max", MAX);
                case Integer n when n == MAX -> L10N.t("plugin.photon.workspacemenu.settings.limit.max_reached", MAX);
                case Integer n when n == MIN -> L10N.t("plugin.photon.workspacemenu.settings.limit.min_reached", MIN);
                default -> " ";
            });
        }
    }
}
