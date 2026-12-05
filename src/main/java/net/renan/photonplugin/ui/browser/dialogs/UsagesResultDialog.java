package net.renan.photonplugin.ui.browser.dialogs;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.mcreator.ui.init.UIRES;
import net.mcreator.ui.modgui.ModElementGUI;
import net.mcreator.workspace.elements.ModElement;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.UiUtils;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.component.EdtSupport;
import net.renan.photonplugin.ui.browser.component.MenuTheme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Predicate;

public final class UsagesResultDialog {

    private static final Object NO_USAGES_ROW = new Object();

    private UsagesResultDialog() {
    }

    public static JButton searchButton(MCreator mcreator, BrowserPanel browser, String buttonKey, String noSelectionKey,
                                       String titleKey, Predicate<File> targetFilter, Function<List<File>, List<UsageGroup>> search) {
        JButton button = MenuToolbars.createToolbarButton(L10N.t(buttonKey), "16px_photon.search");
        button.addActionListener(e -> {
            List<File> targets = browser.getSelectedFiles().stream().filter(targetFilter).toList();
            if (targets.isEmpty()) {
                MenuDialogs.show(mcreator, L10N.t(noSelectionKey), L10N.t(titleKey), JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            // Stays null if the search fails, which must not look like "nothing uses this"
            AtomicReference<List<UsageGroup>> groups = new AtomicReference<>();
            EdtSupport.runFileTaskInBackground(mcreator, () -> groups.set(search.apply(targets)), () -> {
                if (groups.get() == null)
                    MenuDialogs.error(mcreator, L10N.t("plugin.photon.resourcemenu.search.usages.failed"));
                else show(mcreator, L10N.t(titleKey), groups.get());
            });
        });
        return button;
    }

    public static void show(MCreator mcreator, String title, List<UsageGroup> groups) {
        display(mcreator, title, null, null, groups);
    }

    // Same list as show(), but with Confirm / Cancel buttons. Returns true only if the user clicked the confirm button
    public static boolean confirm(MCreator mcreator, String title, String message, String confirmText, List<UsageGroup> groups) {
        return display(mcreator, title, message, confirmText, groups);
    }

    private static boolean display(MCreator mcreator, String title, String message, String confirmText, List<UsageGroup> groups) {
        boolean[] confirmed = {false};
        JDialog dialog = new JDialog(mcreator, title, true);
        dialog.setLayout(new BorderLayout());
        dialog.setSize(500, 380);
        dialog.setLocationRelativeTo(mcreator);
        dialog.setResizable(true);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        DefaultListModel<Object> listModel = new DefaultListModel<>();
        for (UsageGroup group : groups) {
            listModel.addElement(new UsagesHeaderRow(group.header()));
            if (group.usedBy().isEmpty()) {
                listModel.addElement(NO_USAGES_ROW);
            } else {
                group.usedBy().forEach(listModel::addElement);
            }
        }

        JList<Object> resultList = new JList<>(listModel);
        resultList.setCellRenderer(new ModElementResultRenderer());
        resultList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        resultList.setOpaque(false);
        resultList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2) return;
                if (!(resultList.getSelectedValue() instanceof ModElement me)) return;
                dialog.dispose();
                openModElementEditor(mcreator, me);
            }
        });

        if (message != null) {
            String text = UiUtils.escapeHtml(message);
            JLabel label = new JLabel("<html><body style='width: 440px'>" + text + "</body></html>");
            label.setBorder(BorderFactory.createEmptyBorder(8, 10, 2, 10));
            dialog.add(label, BorderLayout.NORTH);
        }

        JScrollPane scroll = new JScrollPane(resultList);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        dialog.add(scroll, BorderLayout.CENTER);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        btnPanel.setOpaque(false);
        if (confirmText != null) {
            JButton confirmBtn = new JButton(confirmText);
            confirmBtn.addActionListener(ev -> {
                confirmed[0] = true;
                dialog.dispose();
            });
            btnPanel.add(confirmBtn);
        }
        JButton closeBtn = new JButton(confirmText != null
                ? L10N.t("plugin.photon.resourcemenu.delete.folder.option.cancel") : L10N.t("common.close"));
        closeBtn.addActionListener(ev -> dialog.dispose());
        btnPanel.add(closeBtn);
        dialog.add(btnPanel, BorderLayout.SOUTH);

        try {
            dialog.setVisible(true);
        } finally {
            dialog.dispose();
        }
        return confirmed[0];
    }

    private static void openModElementEditor(MCreator mcreator, ModElement me) {
        try {
            ModElementGUI<?> gui = me.getType().getModElementGUI(mcreator, me, true);
            if (gui != null) gui.showView();
        } catch (Exception | LinkageError ex) {
            PhotonLog.error("Failed to open mod element editor for %s", me.getName(), ex);
        }
    }

    public record UsageGroup(String header, List<ModElement> usedBy) {
    }

    private record UsagesHeaderRow(String text) {
    }

    private static class ModElementResultRenderer extends DefaultListCellRenderer {

        ModElementResultRenderer() {
            putClientProperty("html.disable", Boolean.TRUE);
        }

        private static Icon resolveModElementIcon(ModElement me) {
            try {
                Icon icon = me.getType().getIcon();
                if (icon != null) return icon;
            } catch (Exception | LinkageError ignored) {
            }
            try {
                return UIRES.get("16px." + me.getType().getRegistryName());
            } catch (Exception | LinkageError ignored) {
            }
            return null;
        }

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value == NO_USAGES_ROW) {
                setText("    " + L10N.t("plugin.photon.resourcemenu.search.usages.no.usages"));
                setFont(getFont().deriveFont(Font.ITALIC, 11f));
                setIcon(null);
                setForeground(isSelected ? list.getSelectionForeground() : MenuTheme.foregroundColor(150));
                setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
            } else if (value instanceof UsagesHeaderRow(String text)) {
                setText(text);
                setFont(getFont().deriveFont(Font.BOLD, 12f));
                setIcon(null);
                setForeground(isSelected ? list.getSelectionForeground() : MenuTheme.foregroundColor());
                setBorder(BorderFactory.createEmptyBorder(8, 6, 3, 6));
            } else if (value instanceof ModElement me) {
                setText(me.getName());
                setFont(getFont().deriveFont(Font.PLAIN, 12f));
                setForeground(isSelected ? list.getSelectionForeground() : MenuTheme.accentColor());
                setBorder(BorderFactory.createEmptyBorder(2, 22, 2, 6));
                setIcon(resolveModElementIcon(me));
            }
            return this;
        }
    }
}