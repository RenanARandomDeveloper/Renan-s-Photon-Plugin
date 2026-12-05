package net.renan.photonplugin.ui.workspace.dialogs;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.backup.BackupExplorer.ConflictHandler;
import net.renan.photonplugin.backup.BackupExplorer.Decision;
import net.renan.photonplugin.backup.BackupExplorer.Entry;
import net.renan.photonplugin.backup.BackupService;
import net.renan.photonplugin.ui.OnEdit;
import net.renan.photonplugin.ui.browser.dialogs.ApplyAllPrompt;
import net.renan.photonplugin.ui.workspace.theme.PhotonTheme;
import net.renan.photonplugin.ui.workspace.util.DialogUtils;
import net.renan.photonplugin.ui.workspace.util.SwingWorkers;

import javax.swing.*;
import javax.swing.tree.*;
import java.awt.*;
import java.io.File;
import java.util.*;
import java.util.List;

import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.NEUTRAL;
import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.PRIMARY;

// Read-only tree of a backup's folders and files. Selecting a folder selects everything shown under it.
// "Restore selected" puts only the selection back where it came from, asking about every file that already exists.
final class BackupExplorerDialog {
    private static final int MAX_AUTO_EXPANDED_ROWS = 1000;
    private static final int FILTER_DELAY_MILLIS = 200;

    private BackupExplorerDialog() {
    }

    // Reads the backup and builds its tree off the event thread (both grow with the number of files), then shows it.
    static void open(JDialog owner, BackupService backup, File file) {
        SwingWorkers.run(owner, () -> {
                    List<Entry> entries = backup.listEntries(file);
                    return new Loaded(entries, model(entries, ""));
                }, loaded -> show(owner, backup, file, loaded),
                ex -> DialogUtils.fail(owner, L10N.t("plugin.photon.workspacemenu.backup.explore.title"),
                        reason -> L10N.t("plugin.photon.workspacemenu.backup.explore.load_failure", reason), "Failed to read backup.", ex));
    }

    private static void show(Window owner, BackupService backup, File file, Loaded loaded) {
        List<Entry> entries = loaded.entries();
        String title = L10N.t("plugin.photon.workspacemenu.backup.explore.window_title", file.getName());
        if (entries.isEmpty()) {
            JOptionPane.showMessageDialog(owner, L10N.t("plugin.photon.workspacemenu.backup.explore.empty"), title, JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        JDialog dialog = new JDialog(owner, title, Dialog.ModalityType.DOCUMENT_MODAL);
        DialogUtils.closeWhenIdle(dialog);

        JTree tree = new JTree(loaded.model());
        tree.setRowHeight(tree.getFontMetrics(tree.getFont()).getHeight() + 6); // fixed: the UI doesn't measure every row
        tree.setLargeModel(true);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setOpaque(false); // the rounded background comes from roundedScrollPane
        tree.setCellRenderer(new EntryRenderer());
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
        expandTopLevel(tree);

        long totalFiles = entries.stream().filter(entry -> !entry.directory()).count();
        JLabel count = DialogUtils.mutedCaption();
        JButton restore = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.backup.explore.restore"), PRIMARY,
                () -> restore(dialog, backup, file, selected(tree), title));
        JButton close = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.close"), NEUTRAL, dialog::dispose);
        Runnable refresh = () -> {
            List<Entry> selected = selected(tree);
            restore.setEnabled(!selected.isEmpty());
            count.setText(L10N.t("plugin.photon.workspacemenu.list.selection_count",
                    selected.stream().filter(entry -> !entry.directory()).count(), totalFiles));
        };
        tree.addTreeSelectionListener(e -> refresh.run());
        refresh.run();

        JTextField filter = new JTextField();
        filter.putClientProperty("JTextField.placeholderText", L10N.t("plugin.photon.workspacemenu.backup.explore.filter"));
        javax.swing.Timer debounce = new javax.swing.Timer(FILTER_DELAY_MILLIS, e -> {
            tree.setModel(model(entries, filter.getText()));
            if (filter.getText().isBlank()) expandTopLevel(tree);
            else for (int row = 0; row < tree.getRowCount() && row < MAX_AUTO_EXPANDED_ROWS; row++) tree.expandRow(row);
            refresh.run();
        });
        debounce.setRepeats(false);
        filter.getDocument().addDocumentListener((OnEdit) debounce::restart);

        JLabel hint = DialogUtils.mutedCaption();
        hint.setText(L10N.t("plugin.photon.workspacemenu.backup.explore.hint"));
        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.setOpaque(false);
        top.add(filter, BorderLayout.NORTH);
        top.add(hint, BorderLayout.SOUTH);

        JScrollPane scroll = PhotonTheme.roundedScrollPane(tree);
        scroll.setPreferredSize(new Dimension(520, 360));
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);
        footer.add(count, BorderLayout.WEST);
        footer.add(DialogUtils.bottomButtonRow(close, restore), BorderLayout.CENTER);

        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        content.add(top, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);

        DialogUtils.present(dialog, owner, content, close, true);
    }

    private static void restore(JDialog dialog, BackupService backup, File file, List<Entry> selected, String title) {
        if (selected.isEmpty()) return; // the busy lock re-enables the button even if the selection changed meanwhile
        List<String> paths = selected.stream().map(Entry::path).toList();
        SwingWorkers.run(dialog, () -> backup.restoreEntries(file, paths, new ConflictPrompt(dialog)), result -> {
            if (result.cancelled()) {
                JOptionPane.showMessageDialog(dialog, L10N.t("plugin.photon.workspacemenu.backup.explore.canceled"), title, JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            String message = L10N.t("plugin.photon.workspacemenu.backup.explore.success", result.restored(), result.renamed(), result.skipped(), result.failed());
            if (!result.errors().isEmpty()) message += "\n\n" + String.join("\n", result.errors());
            JOptionPane.showMessageDialog(dialog, message, title,
                    result.failed() > 0 ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
        }, ex -> DialogUtils.fail(dialog, title, reason -> L10N.t("plugin.photon.workspacemenu.backup.explore.failure", reason),
                "Failed to restore the selected backup entries.", ex));
    }

    // Everything under a selected folder comes with it, but only what the tree shows (a filter may hide part of it).
    private static List<Entry> selected(JTree tree) {
        Map<String, Entry> selected = new LinkedHashMap<>();
        for (TreePath path : Objects.requireNonNullElse(tree.getSelectionPaths(), new TreePath[0])) {
            ((DefaultMutableTreeNode) path.getLastPathComponent()).preorderEnumeration().asIterator()
                    .forEachRemaining(node -> selected.putIfAbsent(entry(node).path(), entry(node)));
        }
        return List.copyOf(selected.values());
    }

    // Entries arrive with parents before children; a non-blank filter keeps the matches plus the folders leading to them.
    private static DefaultTreeModel model(List<Entry> entries, String filter) {
        String needle = filter.strip().toLowerCase(Locale.ROOT);
        Set<String> visible = new HashSet<>();
        for (Entry entry : entries) {
            if (!needle.isEmpty() && !entry.path().toLowerCase(Locale.ROOT).contains(needle)) continue;
            // Stops at the first ancestor that is already visible: everything above it is too.
            String path = entry.path();
            while (!path.isEmpty() && visible.add(path)) path = path.substring(0, Math.max(0, path.lastIndexOf('/')));
        }
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        Map<String, DefaultMutableTreeNode> nodes = new HashMap<>();
        for (Entry entry : entries) {
            if (!visible.contains(entry.path())) continue;
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(entry, entry.directory());
            nodes.getOrDefault(entry.path().substring(0, Math.max(0, entry.path().lastIndexOf('/'))), root).add(node);
            nodes.put(entry.path(), node);
        }
        sort(root);
        return new DefaultTreeModel(root, true);
    }

    // Folders first, then by name.
    private static void sort(DefaultMutableTreeNode parent) {
        List<DefaultMutableTreeNode> children = new ArrayList<>();
        parent.children().asIterator().forEachRemaining(child -> children.add((DefaultMutableTreeNode) child));
        children.sort(Comparator.comparing((DefaultMutableTreeNode node) -> !entry(node).directory())
                .thenComparing(node -> name(entry(node)), String.CASE_INSENSITIVE_ORDER));
        parent.removeAllChildren();
        for (DefaultMutableTreeNode child : children) {
            parent.add(child);
            sort(child);
        }
    }

    private static void expandTopLevel(JTree tree) {
        for (int row = tree.getRowCount() - 1; row >= 0; row--) tree.expandRow(row);
    }

    private static Entry entry(Object node) {
        return (Entry) ((DefaultMutableTreeNode) node).getUserObject();
    }

    private static String name(Entry entry) {
        return entry.path().substring(entry.path().lastIndexOf('/') + 1);
    }

    private static String formatSize(long bytes) {
        int unit = Math.min(3, (63 - Long.numberOfLeadingZeros(Math.max(bytes, 1))) / 10);
        return unit == 0 ? bytes + " B" : "%.1f %cB".formatted(bytes / Math.pow(1024, unit), "KMG".charAt(unit - 1));
    }

    private record Loaded(List<Entry> entries, DefaultTreeModel model) {
    }

    // Runs on the worker thread: each question is shown on the event thread and the restore waits for the answer.
    // "Keep both" comes first so that it is the default button: pressing Enter never overwrites anything.
    private static final class ConflictPrompt implements ConflictHandler {
        private final Component parent;
        private Decision remembered;

        private ConflictPrompt(Component parent) {
            this.parent = parent;
        }

        @Override
        public Decision decide(String path, int totalConflicts) {
            if (remembered != null) return remembered;
            Object[] options = {L10N.t("plugin.photon.workspacemenu.backup.explore.conflict.keep_both"), L10N.t("plugin.photon.resourcemenu.overwrite.replace"),
                    L10N.t("plugin.photon.resourcemenu.overwrite.skip"), L10N.t("plugin.photon.resourcemenu.operation.cancel.button")};
            ApplyAllPrompt.Answer answer = ApplyAllPrompt.ask(parent, L10N.t("plugin.photon.workspacemenu.backup.explore.conflict.title"),
                    L10N.t("plugin.photon.workspacemenu.backup.explore.conflict.message", path), options, ApplyAllPrompt.offeredFor(totalConflicts));
            Decision decision = switch (answer.option()) {
                case 0 -> Decision.KEEP_BOTH;
                case 1 -> Decision.REPLACE;
                case 2 -> Decision.SKIP;
                default -> Decision.CANCEL; // the cancel button, or the dialog was closed
            };
            if (answer.applyToAll() && decision != Decision.CANCEL) remembered = decision;
            return decision;
        }
    }

    @SuppressWarnings("serial")
    private static final class EntryRenderer extends DefaultTreeCellRenderer {
        private EntryRenderer() {
            // A file name must never be treated as HTML: a file called "<html>..." would render tags (even a remote <img>).
            putClientProperty("html.disable", Boolean.TRUE);
            setBackgroundSelectionColor(PhotonTheme.accent());
            setTextSelectionColor(Color.WHITE);
            setTextNonSelectionColor(PhotonTheme.textForeground());
        }

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                                                      boolean leaf, int row, boolean focused) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focused);
            Entry entry = entry(value);
            setText(entry.directory() ? name(entry) : name(entry) + "  ·  " + formatSize(entry.size()));
            return this;
        }
    }
}
