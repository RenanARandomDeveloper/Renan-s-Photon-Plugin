package net.renan.photonplugin.ui.workspace.dialogs;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.preferences.PhotonSettings;
import net.renan.photonplugin.preload.PreloadCatalog;
import net.renan.photonplugin.ui.UiUtils;
import net.renan.photonplugin.ui.workspace.theme.PhotonTheme;
import net.renan.photonplugin.ui.workspace.util.DialogUtils;
import net.renan.photonplugin.ui.workspace.util.SwingWorkers;

import javax.swing.*;
import javax.swing.border.Border;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.TOOL;

final class PreloadSection {
    private static final int VISIBLE_ROWS = 6;

    private final MCreator mcreator;
    private final JDialog dialog;
    private final JCheckBox enabled = SettingsDialog.Form.check(L10N.t("plugin.photon.workspacemenu.settings.preload.enabled"));
    private final DefaultListModel<String> model = new DefaultListModel<>();
    private final JList<String> list = new JList<>(model);
    private final JLabel count = DialogUtils.mutedCaption();
    private final JButton add = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.settings.preload.add"), TOOL, this::chooseFiles);
    private final JButton remove = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.settings.preload.remove"), TOOL, this::removeSelected);

    PreloadSection(MCreator mcreator, JDialog dialog) {
        this.mcreator = mcreator;
        this.dialog = dialog;
        list.setOpaque(false);
        list.setVisibleRowCount(VISIBLE_ROWS);
        list.setPrototypeCellValue("xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx" + PreloadCatalog.PACK_EXTENSION);
        list.setBorder(BorderFactory.createEmptyBorder(3, 3, 3, 3));
        list.setSelectionBackground(PhotonTheme.accent());
        list.setSelectionForeground(Color.WHITE);
        list.setCellRenderer(new Cell());
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "photon.preload.remove");
        list.getActionMap().put("photon.preload.remove", UiUtils.action(this::removeSelected));
        list.addListSelectionListener(e -> syncButtons());
        UiUtils.wheelSelection(list, e -> true);
        enabled.addActionListener(e -> syncButtons());
    }

    JPanel card() {
        Box buttons = Box.createHorizontalBox();
        buttons.add(add);
        buttons.add(Box.createHorizontalStrut(6));
        buttons.add(remove);
        JPanel bar = new JPanel(new BorderLayout(12, 0));
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        bar.add(buttons, BorderLayout.WEST);
        bar.add(count, BorderLayout.EAST);

        JPanel files = SettingsDialog.Form.column(PhotonTheme.roundedScrollPane(list), bar);
        JPanel intro = SettingsDialog.Form.captioned(enabled, L10N.t("plugin.photon.workspacemenu.settings.preload.enabled.caption"));
        return PhotonTheme.card(L10N.t("plugin.photon.workspacemenu.settings.preload.section"), intro,
                SettingsDialog.Form.caption(L10N.t("plugin.photon.workspacemenu.settings.preload.list.caption"), 0), files);
    }

    void load(PhotonSettings settings) {
        enabled.setSelected(settings.preloadEnabled());
        model.clear();
        settings.preloadFiles().forEach(model::addElement);
        sync();
    }

    boolean enabled() {
        return enabled.isSelected();
    }

    List<String> files() {
        return List.copyOf(Collections.list(model.elements()));
    }

    private void sync() {
        syncButtons();
        syncCount();
    }

    // Runs on every selection change, so it must stay free of text formatting.
    private void syncButtons() {
        boolean on = enabled.isSelected();
        list.setEnabled(on);
        add.setEnabled(on);
        remove.setEnabled(on && !list.isSelectionEmpty());
    }

    private void syncCount() {
        count.setText(model.isEmpty() ? L10N.t("plugin.photon.workspacemenu.settings.preload.empty")
                : L10N.t("plugin.photon.workspacemenu.settings.preload.count", model.size()));
    }

    private void removeSelected() {
        if (!list.isEnabled()) {
            return;
        }
        int[] selected = list.getSelectedIndices();
        for (int i = selected.length - 1; i >= 0; i--) {
            model.remove(selected[i]);
        }
        syncCount();
    }

    private void chooseFiles() {
        String title = L10N.t("plugin.photon.workspacemenu.settings.preload.add.title");
        Set<String> listed = new HashSet<>(files());
        SwingWorkers.run(dialog, () -> List.of(
                        section("plugin.photon.resourcemenu.tab.fx", PreloadCatalog.FX_EXTENSION, listed),
                        section("plugin.photon.resourcemenu.tab.fxpack", PreloadCatalog.PACK_EXTENSION, listed)), sections ->
                        PickerDialog.show(dialog, PickerDialog.Mode.ADD, title,
                                L10N.t("plugin.photon.workspacemenu.settings.preload.add.none_found"), new Picker(true, sections, true),
                                L10N.t("plugin.photon.workspacemenu.settings.preload.add.confirm"), (pickDialog, picked) -> {
                                    picked.stream().map(File::getName).filter(name -> !model.contains(name)).forEach(model::addElement);
                                    syncCount();
                                    pickDialog.dispose();
                                }),
                ex -> DialogUtils.fail(dialog, title, reason -> L10N.t("plugin.photon.workspacemenu.settings.failure", reason),
                        "Failed to list the FX files for the preload.", ex));
    }

    private Picker.Section section(String titleKey, String extension, Set<String> listed) {
        List<Picker.Row> rows = PreloadCatalog.available(mcreator.getWorkspaceFolder(), extension).stream()
                .filter(file -> !listed.contains(file.getName()))
                .map(file -> new Picker.Row(file, file.getName(), Math.max(1, file.length() / 1024) + " KB")).toList();
        return new Picker.Section(L10N.t(titleKey), rows, L10N.t("plugin.photon.workspacemenu.settings.preload.add.empty"));
    }

    @SuppressWarnings("serial")
    private static final class Cell extends DefaultListCellRenderer {
        private static final Border PADDING = BorderFactory.createEmptyBorder(4, 8, 4, 8);

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                      boolean focused) {
            super.getListCellRendererComponent(list, value, index, selected, false);
            putClientProperty("html.disable", Boolean.TRUE);
            setOpaque(selected);
            setBorder(PADDING);
            setForeground(selected ? list.getSelectionForeground() : list.isEnabled() ? PhotonTheme.textForeground()
                    : PhotonTheme.mutedForeground());
            setBackground(list.getSelectionBackground());
            return this;
        }
    }
}