package net.renan.photonplugin.ui.browser.virtual;

import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.component.IconScaler;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.fs.DirectoryListing;
import net.renan.photonplugin.ui.browser.fs.FileOps;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

public class VirtualBrowserPanel extends BrowserPanel {

    private static final int ICON_SIZE = 64;

    private final Supplier<File> rootDirGetter;
    private final VirtualResourceProfile profile;
    private final VirtualFolderStore store;

    public VirtualBrowserPanel(File workspaceFolder, Supplier<File> rootDirGetter, VirtualResourceProfile profile) {
        super(rootDirGetter, profile.extension(), file -> IconScaler.loadScaled(profile.iconKey(), ICON_SIZE));
        this.rootDirGetter = rootDirGetter;
        this.profile = profile;
        this.store = new VirtualFolderStore(workspaceFolder, profile,
                () -> listFlatFilesByExtension(rootDirGetter.get(), profile.extension()));
    }

    private static List<File> listFlatFilesByExtension(File dir, String extension) {
        File[] files = dir != null && dir.isDirectory()
                ? dir.listFiles(f -> FileNameRules.hasExtension(f, extension) && !FileOps.isOwnTemporary(f) && f.isFile())
                : null;
        List<File> result = new ArrayList<>(files == null ? List.of() : Arrays.asList(files));
        result.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    public VirtualFolderStore getStore() {
        return store;
    }

    public VirtualResourceProfile getProfile() {
        return profile;
    }

    public File getRootDir() {
        return rootDirGetter.get();
    }

    public List<File> getSelectedVirtualFolders() {
        return getSelectedFolders().stream().filter(store::isVirtualDir).toList();
    }

    @Override
    public String getFolderName(File dir) {
        return store.isVirtualDir(dir) ? VirtualFolderStore.lastSegmentOf(store.virtualDirName(dir)) : super.getFolderName(dir);
    }

    @Override
    protected boolean exists(File dir) {
        return store.isVirtualDir(dir) ? store.folderExists(store.virtualDirName(dir)) : super.exists(dir);
    }

    @Override
    protected DirectoryListing.Snapshot scan(File dir) {
        return DirectoryListing.snapshotOf(dir, store.listVirtualDirs(dir), store.listFilesAt(dir));
    }

    @Override
    protected List<Segment> breadcrumbSegments() {
        File root = rootDirGetter.get();
        List<Segment> segments = new ArrayList<>();
        segments.add(new Segment(root, getFolderName(root)));
        if (store.isVirtualDir(currentDir)) {
            String accumulated = "";
            for (String name : store.virtualDirName(currentDir).split(VirtualFolderStore.SEP)) {
                accumulated = VirtualFolderStore.childPath(accumulated, name);
                segments.add(new Segment(store.virtualDirRef(accumulated), name));
            }
        }
        return segments;
    }

    @Override
    public boolean isInternalDragItem(File file) {
        return store.isVirtualDir(file) || super.isInternalDragItem(file);
    }

    @Override
    public File externalImportTarget(File destDir) {
        return rootDirGetter.get();
    }

    @Override
    public void afterExternalImport(List<File> imported, File destDir) {
        store.assignIfVirtual(imported, destDir);
    }

    @Override
    public boolean isFolderItem(File f) {
        return store.isVirtualDir(f) || super.isFolderItem(f);
    }

    @Override
    public int performMove(List<File> items, File destDir, BulkConflictResolver resolver) {
        List<File> realFiles = new ArrayList<>();
        List<File> virtualFolders = new ArrayList<>();
        for (File item : items) {
            (store.isVirtualDir(item) ? virtualFolders : realFiles).add(item);
        }

        int moved = moveFiles(realFiles, destDir, resolver);
        for (File folder : virtualFolders) {
            if (!folder.equals(destDir) && moveFolder(folder, destDir, resolver)) moved++;
        }
        return moved;
    }

    private int moveFiles(List<File> files, File destDir, BulkConflictResolver resolver) {
        if (files.isEmpty()) return 0;
        if (store.isVirtualDir(destDir)) {
            store.assignToVirtualDir(files, destDir);
            return files.size();
        }
        if (destDir.equals(rootDirGetter.get())) {
            store.removeFiles(files);
            return files.size();
        }
        return super.performMove(files, destDir, resolver);
    }

    private boolean moveFolder(File folder, File destDir, BulkConflictResolver resolver) {
        String path = store.virtualDirName(folder);
        String originalName = VirtualFolderStore.lastSegmentOf(path);
        String finalName = store.moveFolderInto(path, store.pathOf(destDir));
        if (finalName == null) return false;
        if (!finalName.equals(originalName)) resolver.noteAutoRename(originalName, finalName);
        return true;
    }
}
