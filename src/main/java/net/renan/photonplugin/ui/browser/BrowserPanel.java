package net.renan.photonplugin.ui.browser;

import net.mcreator.ui.component.util.ComponentUtils;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.component.EdtSupport;
import net.renan.photonplugin.ui.browser.component.FlatButton;
import net.renan.photonplugin.ui.browser.component.Glyphs;
import net.renan.photonplugin.ui.browser.component.MenuTheme;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.conflict.ImportBatch;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.fs.DirectoryListing;
import net.renan.photonplugin.ui.browser.fs.FileOps;
import net.renan.photonplugin.ui.browser.grid.*;
import net.renan.photonplugin.ui.browser.transfer.FileDropSupport;
import net.renan.photonplugin.ui.browser.transfer.TransferOperations;
import net.renan.photonplugin.ui.browser.watch.MutationGate;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.*;

// A grid of cards for the folders and the files with a given extension inside a folder, with navigation history,
// selection and filters. The folder is read off the event thread by scan(); subclasses override exists() and scan() to
// show virtual content.
public class BrowserPanel extends JPanel {

    // Folders are read on these two daemon threads, which exit after 30 seconds without work
    private static final ThreadPoolExecutor SCANNER = newScanner();
    public final Set<File> selectedFiles = new LinkedHashSet<>();
    public final Set<File> selectedFolders = new LinkedHashSet<>();
    public final CardGrid grid;
    public final List<ItemCard> allCards = new ArrayList<>();
    protected final String extension;
    protected final Function<File, Icon> iconProvider;
    private final File root;
    // The folders left by navigate(), most recent first. navigateUp() pops from it
    private final Deque<File> navHistory = new ArrayDeque<>();
    private final JButton btnUp;
    private final JLabel statusLabel;
    private final BreadcrumbBar breadcrumbBar;
    private final DirectoryListing listing;
    private final GridSelection selection = new GridSelection(this);
    private final TransferOperations transfers = new TransferOperations(this);
    private final MutationGate mutations = new MutationGate();
    public ItemCard lastSelected = null;
    protected File currentDir;
    protected String filterText = "";
    protected FilterType filterType = FilterType.ALL;
    private boolean viewBuilt;
    private long shownSignature;
    private boolean loading;
    // Only one scan runs at a time. A refresh requested meanwhile queues a single new scan that starts when the current
    // one ends
    private boolean scanInFlight;
    private boolean rescanQueued;
    private File shownDir;
    private boolean dragAndDropEnabled = true;
    private BiConsumer<File, File> postMoveHook = null;
    private Consumer<List<File>> selectionListener = null;

    public BrowserPanel(Supplier<File> rootSupplier, String extension, Function<File, Icon> iconProvider) {
        this(rootSupplier, extension, extension != null ? Set.of(extension) : null, iconProvider);
    }

    public BrowserPanel(Supplier<File> rootSupplier, String extension, Set<String> displayExtensions,
                        Function<File, Icon> iconProvider) {
        super(new BorderLayout(0, 0));
        this.root = rootSupplier.get();
        this.currentDir = root;
        this.extension = extension;
        this.iconProvider = iconProvider;
        this.listing = new DirectoryListing(displayExtensions != null ? new LinkedHashSet<>(displayExtensions) : null);
        setOpaque(false);

        btnUp = createUpButton();
        breadcrumbBar = new BreadcrumbBar(this);
        grid = new CardGrid(this);
        statusLabel = createStatusLabel();

        JPanel navBar = new JPanel(new BorderLayout(6, 0));
        navBar.setOpaque(false);
        navBar.setBorder(BorderFactory.createEmptyBorder(6, 6, 2, 6));
        navBar.add(btnUp, BorderLayout.WEST);
        navBar.add(breadcrumbBar, BorderLayout.CENTER);
        FileDropSupport.install(btnUp, this, "the 'up' navigation button",
                () -> navHistory.peek(), () -> !navHistory.isEmpty(), null, null);

        add(navBar, BorderLayout.NORTH);
        add(createScrollArea(), BorderLayout.CENTER);
        add(statusLabel, BorderLayout.SOUTH);
        selection.installKeyBindings();
        // Deferred: subclasses (e.g. VirtualBrowserPanel) only finish initializing after super() returns
        SwingUtilities.invokeLater(this::refresh);
    }

    private static ThreadPoolExecutor newScanner() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 2, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                Thread.ofPlatform().name("Photon-DirectoryScan").daemon().factory());
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    private static JLabel createStatusLabel() {
        JLabel label = new JLabel(" ");
        label.setForeground(MenuTheme.foregroundColor(135));
        label.setBorder(BorderFactory.createEmptyBorder(3, 12, 5, 12));
        ComponentUtils.deriveFont(label, 11f);
        return label;
    }

    private JButton createUpButton() {
        JButton button = new FlatButton(L10N.t("plugin.photon.resourcemenu.action.back"));
        button.setIcon(Glyphs.icon(Glyphs.Kind.CHEVRON_LEFT, 12, MenuTheme.foregroundColor(210)));
        button.setDisabledIcon(Glyphs.icon(Glyphs.Kind.CHEVRON_LEFT, 12, MenuTheme.foregroundColor(70)));
        button.setForeground(MenuTheme.foregroundColor());
        button.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 10));
        button.setFocusable(false);
        button.setEnabled(false);
        ComponentUtils.deriveFont(button, 11.5f);
        button.addActionListener(e -> navigateUp());
        return button;
    }

    private JScrollPane createScrollArea() {
        JScrollPane scroll = new JScrollPane(grid);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(8, 0));
        scroll.setWheelScrollingEnabled(false);
        scroll.addMouseWheelListener(e -> {
            int rotation = e.getWheelRotation();
            if (rotation == 0) return;
            e.consume();
            selection.move(rotation < 0 ? 1 : -1, 0);
        });
        return scroll;
    }

    public void setPostMoveHook(BiConsumer<File, File> hook) {
        this.postMoveHook = hook;
    }

    public void setSelectionListener(Consumer<List<File>> listener) {
        this.selectionListener = listener;
    }

    public void fireSelectionChanged() {
        updateStatus();
        if (selectionListener != null) {
            selectionListener.accept(new ArrayList<>(selectedFiles));
        }
    }

    public boolean isDragAndDropEnabled() {
        return dragAndDropEnabled;
    }

    public void setDragAndDropEnabled(boolean enabled) {
        this.dragAndDropEnabled = enabled;
    }

    public void beginInternalMutation() {
        mutations.begin();
    }

    public void endInternalMutation() {
        mutations.end();
    }

    public boolean isWatcherRefreshSuppressed() {
        return mutations.isSuppressed();
    }

    public String getExtension() {
        return extension;
    }

    public JPanel getGrid() {
        return grid;
    }

    public void selectInBand(Rectangle bandInGrid, boolean additive) {
        selection.applyBand(bandInGrid, additive);
    }

    public File importTarget(File rootDir) {
        File dir = currentDir.isDirectory() ? currentDir : rootDir;
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public String getFolderName(File dir) {
        return dir != null ? dir.getName() : "";
    }

    public void navigate(File dir) {
        navHistory.push(currentDir);
        currentDir = dir;
        clearSelection();
        refresh();
    }

    public void navigateUp() {
        if (navHistory.isEmpty()) return;
        currentDir = navHistory.pop();
        clearSelection();
        refresh();
    }

    // Jumps to a folder of the current path (history plus current folder), dropping the ones after it from the history.
    // A folder that isn't on that path is a normal navigate()
    public void navigateDirect(File target) {
        if (Objects.equals(target, currentDir)) return;
        List<File> path = new ArrayList<>(navHistory);
        Collections.reverse(path);
        path.add(currentDir);
        int index = path.indexOf(target);
        if (index < 0) {
            navigate(target);
            return;
        }
        navHistory.clear();
        path.subList(0, index).forEach(navHistory::push);
        currentDir = target;
        clearSelection();
        refresh();
    }

    public void handleCardClick(ItemCard card, MouseEvent e) {
        selection.click(card, e);
    }

    public void clearSelection() {
        selection.clearQuietly();
        fireSelectionChanged();
    }

    public boolean isCurrent(ItemCard card) {
        return card != null && card.index >= 0 && card.index < allCards.size() && allCards.get(card.index) == card;
    }

    public File getCurrentDir() {
        return currentDir;
    }

    public List<File> getSelectedFiles() {
        return new ArrayList<>(selectedFiles);
    }

    public List<File> getSelectedFolders() {
        return new ArrayList<>(selectedFolders);
    }

    public List<File> getSelectedDirectories() {
        return selectedFolders.stream().filter(File::isDirectory).toList();
    }

    public List<File> getSelectedItems() {
        List<File> items = new ArrayList<>(selectedFiles);
        items.addAll(selectedFolders);
        return items;
    }

    public void setFilter(String text) {
        filterText = (text == null) ? "" : text.trim().toLowerCase(Locale.ROOT);
        rebuildView(false);
    }

    public void setFilterType(FilterType type) {
        filterType = (type == null) ? FilterType.ALL : type;
        rebuildView(false);
    }

    public boolean isFolderItem(File f) {
        return f != null && f.isDirectory();
    }

    public boolean isFileItem(File f) {
        return f != null && f.isFile();
    }

    public int performMove(List<File> filesToMove, File destDir, BulkConflictResolver resolver) {
        return transfers.move(filesToMove, destDir, resolver, postMoveHook);
    }

    public boolean isInternalDragItem(File file) {
        return FileOps.isInside(file, root);
    }

    public File externalImportTarget(File destDir) {
        return destDir != null && destDir.isDirectory() ? destDir : null;
    }

    public void afterExternalImport(List<File> imported, File destDir) {
    }

    public void runImport(Component parent, ImportBatch batch, Consumer<List<File>> onImported,
                          BiFunction<List<File>, String, String> successMessage) {
        beginInternalMutation();
        EdtSupport.runFileTaskInBackground(parent, batch::run, () -> {
            try {
                List<File> imported = batch.imported();
                if (!imported.isEmpty()) {
                    onImported.accept(imported);
                    refresh();
                }
                String failures = MenuMessages.buildFailureSummary(batch.failed());
                if (!imported.isEmpty()) {
                    MenuDialogs.info(parent, successMessage.apply(imported, batch.autoRenameNotice() + failures));
                } else if (!batch.failed().isEmpty()) {
                    MenuDialogs.error(parent, L10N.t("plugin.photon.resourcemenu.import.failed") + failures);
                } else {
                    MenuDialogs.canceled(parent);
                }
            } finally {
                endInternalMutation();
            }
        });
    }

    public void performExternalDropWithFeedback(List<File> dropped, File destDir) {
        transfers.importDropped(dropped, destDir);
    }

    public void performMoveWithFeedback(List<File> filesToMove, File destDir) {
        transfers.moveWithFeedback(filesToMove, destDir);
    }

    public boolean matchesDisplayExtension(File file) {
        return listing.accepts(file);
    }

    public void refresh() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::refresh);
            return;
        }
        rebuildView(true);
    }

    // Is this a folder we can browse? Panels with virtual folders override this.
    protected boolean exists(File dir) {
        return dir.isDirectory();
    }

    // Reads the folder (runs off the EDT). Panels with virtual content override this.
    protected DirectoryListing.Snapshot scan(File dir) {
        return listing.scan(dir);
    }

    // The current folder is gone: go to the nearest existing parent inside the root (or to the root) and drop the
    // folders that no longer exist from the history
    private void recoverMissingCurrentDir() {
        File candidate = currentDir.getParentFile();
        while (candidate != null && !candidate.isDirectory()) {
            candidate = candidate.getParentFile();
        }
        currentDir = FileOps.isInside(candidate, root) ? candidate : root;
        navHistory.removeIf(dir -> !exists(dir));
    }

    // With relist the folder is read again (in the background). Without it, only the filter is applied to the last
    // snapshot
    private void rebuildView(boolean relist) {
        if (!relist) {
            // While loading, the snapshot still belongs to the previous folder; finishScan applies the filter afterwards
            if (!loading) apply(listing.read(currentDir, filterText, this::getFolderName));
            return;
        }
        if (!exists(currentDir)) recoverMissingCurrentDir();
        if (!currentDir.equals(shownDir)) showLoading();
        if (scanInFlight) {
            rescanQueued = true;
            return;
        }
        startScan();
    }

    // Clears the view when a different folder is shown, since the items of the previous one would be wrong meanwhile
    private void showLoading() {
        loading = true;
        viewBuilt = false;
        shownDir = currentDir;
        selectedFiles.clear();
        selectedFolders.clear();
        lastSelected = null;
        allCards.clear();
        grid.contentChanged();
        updateNavBar();
        updateStatus();
    }

    private void startScan() {
        scanInFlight = true;
        rescanQueued = false;
        File dir = currentDir;
        SCANNER.execute(() -> {
            DirectoryListing.Snapshot snapshot;
            try {
                snapshot = scan(dir);
            } catch (RuntimeException ex) {
                PhotonLog.error("Could not scan '%s'", dir.getAbsolutePath(), ex);
                snapshot = new DirectoryListing.Snapshot(dir, List.of(), List.of(), 0L);
            }
            DirectoryListing.Snapshot result = snapshot;
            SwingUtilities.invokeLater(() -> finishScan(dir, result));
        });
    }

    // The result of a folder the user already left is discarded. If a refresh was requested during the scan, it scans
    // again
    private void finishScan(File dir, DirectoryListing.Snapshot snapshot) {
        scanInFlight = false;
        if (Objects.equals(dir, currentDir)) {
            listing.install(snapshot);
            apply(listing.read(currentDir, filterText, this::getFolderName));
        }
        if (rescanQueued) {
            startScan();
        }
    }

    // The view is only rebuilt when something visible changed: a signature of the entries (plus the type filter and the
    // history depth) is compared with the one that is shown
    private void apply(DirectoryListing.Entries entries) {
        long signature = entries.signature() * 961 + filterType.ordinal() * 31L + navHistory.size();
        shownDir = currentDir;
        if (viewBuilt && signature == shownSignature && !loading) {
            return;
        }
        viewBuilt = true;
        shownSignature = signature;
        showItems(entries.dirs(), entries.files());
    }

    // The selection is kept for the items that are still there, and the listener is told if it changed
    private void showItems(List<File> dirs, List<File> files) {
        if (filterType == FilterType.FILE) dirs.clear();
        else if (filterType == FilterType.FOLDER) files.clear();

        Set<File> prevFiles = new HashSet<>(selectedFiles);
        Set<File> prevFolders = new HashSet<>(selectedFolders);
        selectedFiles.clear();
        selectedFolders.clear();
        lastSelected = null;
        allCards.clear();
        loading = false;

        for (File dir : dirs) {
            addCard(new FolderCard(dir, getFolderName(dir)), prevFolders.contains(dir), selectedFolders);
        }
        for (File file : files) {
            addCard(new FileCard(file, iconProvider), prevFiles.contains(file), selectedFiles);
        }

        grid.contentChanged();
        updateNavBar();
        updateStatus();
        if (!prevFiles.equals(selectedFiles) || !prevFolders.equals(selectedFolders)) {
            fireSelectionChanged();
        }
    }

    private void addCard(ItemCard card, boolean wasSelected, Set<File> selected) {
        card.index = allCards.size();
        if (wasSelected) {
            card.updateSelected(true);
            selected.add(card.getFile());
            lastSelected = card;
        }
        allCards.add(card);
    }

    private void updateNavBar() {
        btnUp.setEnabled(!navHistory.isEmpty());
        breadcrumbBar.show(breadcrumbSegments());
    }

    protected List<Segment> breadcrumbSegments() {
        Deque<Segment> segments = new ArrayDeque<>();
        for (File dir = currentDir; dir != null; dir = dir.getParentFile()) {
            segments.addFirst(new Segment(dir, getFolderName(dir)));
            if (dir.equals(root)) return List.copyOf(segments);
        }
        return List.of(new Segment(currentDir, getFolderName(currentDir)));
    }

    private void updateStatus() {
        int total = allCards.size();
        int selectedCount = selectedFiles.size() + selectedFolders.size();
        String text;
        if (total == 0) {
            text = " ";
        } else if (selectedCount > 0) {
            text = MenuMessages.tOr("plugin.photon.resourcemenu.status.selected", "{0} of {1} selected", selectedCount, total);
        } else {
            text = MenuMessages.tOr("plugin.photon.resourcemenu.status.items", "{0} item(s)", total);
        }
        statusLabel.setText(text);
    }

    public void paintEmptyState(Graphics2D g2, Dimension size) {
        if (allCards.isEmpty() && !loading) {
            EmptyStatePainter.paint(g2, size, !filterText.isEmpty() || filterType != FilterType.ALL);
        }
    }

    public record Segment(File dir, String label) {
    }
}