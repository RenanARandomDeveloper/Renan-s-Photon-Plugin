package net.renan.photonplugin.ui.browser.virtual;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.fs.FileOps;

import java.io.File;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

// Virtual folders over the real files, which are matched by name and never moved on disk. It's only a mapping from a
// virtual folder path to file names, saved as JSON in the workspace's .photon folder. A path is the folder names joined
// by SEP, and the empty path is the root. A file not assigned to any folder shows up at the root.
public final class VirtualFolderStore {

    // Separates the segments of a virtual path; sanitizeSegmentName strips it from the names the user types
    public static final String SEP = "\u0001";

    // A virtual folder is represented by a File with this made-up path; the NUL character can't be part of a real one
    private static final String V_PREFIX = "\0virt:";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final File storeFile;
    private final Supplier<List<File>> allFilesSupplier;
    private final LinkedHashMap<String, List<String>> data = new LinkedHashMap<>();

    public VirtualFolderStore(File workspaceFolder, VirtualResourceProfile profile,
                              Supplier<List<File>> allFilesSupplier) {
        this.allFilesSupplier = allFilesSupplier;
        File photonDir = new File(workspaceFolder, ".photon");
        photonDir.mkdirs();
        this.storeFile = new File(photonDir, profile.storeFileName());
        load();
    }

    public static String parentOf(String fullPath) {
        int idx = fullPath.lastIndexOf(SEP);
        return idx >= 0 ? fullPath.substring(0, idx) : "";
    }

    public static String lastSegmentOf(String fullPath) {
        int idx = fullPath.lastIndexOf(SEP);
        return idx >= 0 ? fullPath.substring(idx + 1) : fullPath;
    }

    public static String childPath(String parentPath, String childName) {
        return parentPath.isEmpty() ? childName : parentPath + SEP + childName;
    }

    private static boolean isDescendantOrSelf(String maybeAncestor, String path) {
        return path.equals(maybeAncestor) || path.startsWith(maybeAncestor + SEP);
    }

    public static String sanitizeSegmentName(String name) {
        return name == null ? "" : name.replace(SEP, "");
    }

    // Validates a path read from the store file: the root is fine, but a segment that is empty, '.', '..' or contains a
    // separator or NUL is not
    private static boolean isSafeKey(String key) {
        if (key == null) return false;
        if (key.isEmpty()) return true;
        for (String segment : key.split(SEP, -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) return false;
            if (segment.indexOf('/') >= 0 || segment.indexOf('\\') >= 0 || segment.indexOf('\0') >= 0) return false;
        }
        return true;
    }

    // Turns names into files, dropping the ones whose file no longer exists
    private static List<File> resolve(Collection<String> names, Map<String, File> byName) {
        return names.stream().map(byName::get).filter(Objects::nonNull).collect(Collectors.toCollection(ArrayList::new));
    }

    public boolean isVirtualDir(File f) {
        return f != null && f.getPath().startsWith(V_PREFIX);
    }

    public File virtualDirRef(String fullPath) {
        return new File(V_PREFIX + fullPath);
    }

    public String virtualDirName(File virtualDir) {
        return virtualDir.getPath().substring(V_PREFIX.length());
    }

    public String pathOf(File dir) {
        return isVirtualDir(dir) ? virtualDirName(dir) : "";
    }

    public synchronized List<File> listVirtualDirs(File currentDir) {
        String parent = pathOf(currentDir);
        return data.keySet().stream()
                .filter(k -> !k.isEmpty())
                .filter(k -> parentOf(k).equals(parent))
                .sorted()
                .map(this::virtualDirRef)
                .collect(Collectors.toList());
    }

    public synchronized boolean folderExists(String fullPath) {
        return data.containsKey(fullPath);
    }

    public synchronized List<File> getAllFilesInSubtree(File virtualDir) {
        return snapshotSubtree(virtualDir).values().stream()
                .flatMap(List::stream)
                .collect(Collectors.toList());
    }

    public synchronized boolean hasDescendantFolders(File virtualDir) {
        String path = virtualDirName(virtualDir);
        return data.keySet().stream().anyMatch(k -> !k.equals(path) && isDescendantOrSelf(path, k));
    }

    public synchronized LinkedHashMap<String, List<File>> snapshotSubtree(File virtualDir) {
        String rootPath = virtualDirName(virtualDir);
        Map<String, File> byName = filesByName();
        LinkedHashMap<String, List<File>> snapshot = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : data.entrySet()) {
            String key = entry.getKey();
            if (!isDescendantOrSelf(rootPath, key)) continue;
            String relative = key.equals(rootPath) ? "" : key.substring(rootPath.length() + SEP.length());
            snapshot.put(relative, resolve(entry.getValue(), byName));
        }
        return snapshot;
    }

    // A virtual folder lists its own files. The root lists the files assigned to it plus every file not assigned
    // anywhere
    public synchronized List<File> listFilesAt(File currentDir) {
        Map<String, File> byName = filesByName();
        if (isVirtualDir(currentDir)) {
            return resolve(data.getOrDefault(virtualDirName(currentDir), List.of()), byName);
        }
        List<String> rootNames = data.getOrDefault("", List.of());
        Set<String> claimed = getAllAssigned();
        claimed.addAll(rootNames);
        List<File> result = resolve(rootNames, byName);
        for (File f : byName.values()) {
            if (!claimed.contains(f.getName())) result.add(f);
        }
        return result;
    }

    public synchronized boolean createFolder(String fullPath) {
        String trimmed = fullPath == null ? "" : fullPath.trim();
        if (trimmed.isEmpty() || data.containsKey(trimmed)) return false;
        data.put(trimmed, new ArrayList<>());
        save();
        return true;
    }

    public synchronized boolean renameFolder(String oldFullPath, String newName) {
        String cleanName = sanitizeSegmentName(newName).trim();
        if (cleanName.isEmpty()) return false;
        String newFullPath = childPath(parentOf(oldFullPath), cleanName);
        if (newFullPath.equals(oldFullPath) || data.containsKey(newFullPath)) return false;
        reparentSubtree(oldFullPath, newFullPath);
        save();
        return true;
    }

    // Returns the name the folder got in its new parent (with _1, _2... added if that name is taken), or null if the
    // move is invalid: into itself or its own subfolder, or to the parent it already has
    public synchronized String moveFolderInto(String sourceFullPath, String destParentPath) {
        if (isDescendantOrSelf(sourceFullPath, destParentPath) || parentOf(sourceFullPath).equals(destParentPath)) {
            return null;
        }
        String name = lastSegmentOf(sourceFullPath);
        if (data.containsKey(childPath(destParentPath, name))) {
            name = uniqueChildName(destParentPath, name);
        }
        reparentSubtree(sourceFullPath, childPath(destParentPath, name));
        save();
        return name;
    }

    // Deletes only the folder: its own files go up to the parent and its subfolders are moved up with it
    public synchronized void deleteFolder(File virtualDir) {
        String path = virtualDirName(virtualDir);
        String parent = parentOf(path);

        List<String> ownFiles = data.remove(path);
        if (ownFiles != null && !ownFiles.isEmpty()) {
            data.computeIfAbsent(parent, k -> new ArrayList<>()).addAll(ownFiles);
        }

        data.keySet().stream()
                .filter(k -> parentOf(k).equals(path))
                .collect(Collectors.toList())
                .forEach(childKey -> reparentSubtree(childKey, childPath(parent, lastSegmentOf(childKey))));

        save();
    }

    // Forgets the folder, its subfolders and their assignments. The real files aren't touched here
    public synchronized void deleteFolderAndFiles(File virtualDir) {
        String path = virtualDirName(virtualDir);
        data.keySet().stream()
                .filter(k -> isDescendantOrSelf(path, k))
                .collect(Collectors.toList())
                .forEach(data::remove);
        save();
    }

    // A file is in one folder at most, so it's taken out of any other folder before being added to dest
    public synchronized void assignToVirtualDir(List<File> files, File dest) {
        if (files.isEmpty()) return;
        Set<String> names = files.stream().map(File::getName).collect(Collectors.toCollection(LinkedHashSet::new));
        data.values().forEach(l -> l.removeAll(names));
        data.computeIfAbsent(virtualDirName(dest), k -> new ArrayList<>()).addAll(names);
        save();
    }

    public synchronized void assignIfVirtual(List<File> files, File dest) {
        if (isVirtualDir(dest)) assignToVirtualDir(files, dest);
    }

    // Keeps the folder assignment when a file is renamed on disk
    public synchronized void renameFile(File oldFile, File newFile) {
        String old = oldFile.getName(), nw = newFile.getName();
        for (List<String> list : data.values()) {
            int i = list.indexOf(old);
            if (i >= 0) {
                list.set(i, nw);
                save();
                return;
            }
        }
    }

    // Forgets the assignment of files that were deleted from disk
    public synchronized void removeFiles(List<File> deleted) {
        if (deleted.isEmpty()) return;
        Set<String> names = deleted.stream().map(File::getName).collect(Collectors.toSet());
        boolean changed = false;
        for (List<String> list : data.values()) {
            changed |= list.removeAll(names);
        }
        if (changed) save();
    }

    private Map<String, File> filesByName() {
        Map<String, File> byName = new LinkedHashMap<>();
        for (File f : allFilesSupplier.get()) byName.put(f.getName(), f);
        return byName;
    }

    private Set<String> getAllAssigned() {
        return data.entrySet().stream().filter(e -> !e.getKey().isEmpty())
                .flatMap(e -> e.getValue().stream()).collect(Collectors.toCollection(HashSet::new));
    }

    // Moves a folder and everything below it to another path prefix, merging into a folder that already exists there
    private void reparentSubtree(String oldPrefix, String newPrefix) {
        if (oldPrefix.equals(newPrefix)) return;
        List<String> keys = data.keySet().stream()
                .filter(k -> isDescendantOrSelf(oldPrefix, k))
                .collect(Collectors.toList());
        for (String oldKey : keys) {
            String newKey = newPrefix + oldKey.substring(oldPrefix.length());
            List<String> files = data.remove(oldKey);
            data.merge(newKey, files, (a, b) -> {
                a.addAll(b);
                return a;
            });
        }
    }

    private String uniqueChildName(String parentPath, String baseName) {
        String candidate = baseName;
        int counter = 1;
        while (data.containsKey(childPath(parentPath, candidate))) {
            candidate = baseName + "_" + counter;
            counter++;
        }
        return candidate;
    }

    private void backupCorruptStore() {
        try {
            Path backup = new File(storeFile.getParentFile(), storeFile.getName() + ".corrupt-" + System.currentTimeMillis()).toPath();
            Files.copy(storeFile.toPath(), backup, StandardCopyOption.REPLACE_EXISTING);
            PhotonLog.warn("The virtual folder store could not be read; a copy was kept at " + backup);
        } catch (Exception ex) {
            PhotonLog.warn("Could not keep a copy of the unreadable virtual folder store: " + ex.getMessage());
        }
    }

    // A missing file is an empty store. Unsafe paths are skipped, and an unreadable file is copied aside first (see
    // backupCorruptStore) because the next save would overwrite it
    private void load() {
        if (!storeFile.exists()) return;
        try {
            String json = Files.readString(storeFile.toPath(), StandardCharsets.UTF_8);
            Type type = new TypeToken<LinkedHashMap<String, List<String>>>() {
            }.getType();
            LinkedHashMap<String, List<String>> loaded = GSON.fromJson(json, type);
            if (loaded == null) return;
            for (Map.Entry<String, List<String>> entry : loaded.entrySet()) {
                if (!isSafeKey(entry.getKey())) {
                    PhotonLog.warn("Ignoring unsafe virtual folder path in " + storeFile.getName());
                    continue;
                }
                List<String> names = entry.getValue() == null ? List.of() : entry.getValue();
                data.put(entry.getKey(), names.stream().filter(name -> name != null && !name.isBlank()).collect(Collectors.toCollection(ArrayList::new)));
            }
        } catch (Exception e) {
            PhotonLog.error("Failed to load virtual folder store from %s", storeFile.getAbsolutePath(), e);
            backupCorruptStore();
        }
    }

    // Written to a .tmp and then moved over the store, so an interrupted save doesn't leave a half-written file
    private void save() {
        Path target = storeFile.toPath();
        Path temp = new File(storeFile.getParentFile(), storeFile.getName() + ".tmp").toPath();
        try {
            Files.writeString(temp, GSON.toJson(data), StandardCharsets.UTF_8);
            FileOps.moveReplacing(temp, target);
        } catch (Exception e) {
            PhotonLog.error("Failed to save virtual folder store to %s", storeFile.getAbsolutePath(), e);
            try {
                Files.deleteIfExists(temp);
            } catch (Exception ignored) {
            }
        }
    }
}