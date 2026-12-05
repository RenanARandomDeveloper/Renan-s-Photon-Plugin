package net.renan.photonplugin.ui.browser.fs;

import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// The temporary files the browser creates next to the user's files while renaming, copying and replacing, and the
// recovery of what an interrupted operation (crash, kill, power loss) left behind. Every such name starts with
// ".photon_".
final class TemporaryArtifacts {

    private static final String OWN_PREFIX = ".photon_";
    // A case-only rename goes through a temporary name that embeds the original one, so recover() can undo it
    private static final String RENAME_PREFIX = ".photon_rename_tmp_";
    private static final String COPY_PREFIX = ".photon_copy_tmp_";
    // The destination of a replace is moved aside to this name first; its token (digits + original name) pairs it with
    // its marker
    private static final String REPLACE_BACKUP_PREFIX = ".photon_replace_bak_";
    // Marker created just before a finished replace deletes its backup, so recover() deletes a leftover backup instead
    // of restoring it over the new content
    private static final String REPLACE_DONE_PREFIX = ".photon_replace_done_";
    // Longest name (in UTF-8 bytes) that is embedded in a temporary name, to keep the result within the file system
    // limit. Longer ones get a plain unique name, and that backup can't be recovered automatically
    private static final int MAX_EMBEDDED_NAME_BYTES = 150;
    // A copy temporary younger than this may belong to a copy still running, so recover() only deletes older ones
    private static final long STALE_TEMP_AGE_MILLIS = 3_600_000L;
    private static final Pattern RENAME_PATTERN = Pattern.compile("^\\.photon_rename_tmp_-?\\d+__(.+)$");
    private static final Pattern COPY_PATTERN = Pattern.compile("^\\.photon_copy_tmp_-?\\d+_\\d+$");
    private static final Pattern REPLACE_BACKUP_PATTERN = Pattern.compile("^\\.photon_replace_bak_(-?\\d+__(.+))$");
    private static final Pattern REPLACE_DONE_PATTERN = Pattern.compile("^\\.photon_replace_done_(-?\\d+__.+)$");
    // Tokens of the replaces running right now in this process; recover() must not touch their backups
    private static final Set<String> ACTIVE_REPLACEMENTS = ConcurrentHashMap.newKeySet();

    private TemporaryArtifacts() {
    }

    static boolean isOwnName(String fileName) {
        return fileName.startsWith(OWN_PREFIX);
    }

    static File renameTempFor(File src) {
        return embeddedNameSibling(src, RENAME_PREFIX, src.getName());
    }

    static File copyTempFor(File dest) {
        return uniqueSibling(dest, COPY_PREFIX);
    }

    // Moves dest aside as a backup before the new content is put in place. Returns null if it couldn't be moved. The
    // caller then ends with endReplace, plus commitBackup if it worked or restoreBackup if it didn't
    static File beginReplace(File dest) {
        File backup = backupFor(dest);
        if (!dest.renameTo(backup)) return null;
        String token = replaceToken(backup);
        if (token != null) ACTIVE_REPLACEMENTS.add(token);
        return backup;
    }

    static void endReplace(File backup) {
        String token = replaceToken(backup);
        if (token != null) ACTIVE_REPLACEMENTS.remove(token);
    }

    // Deletes the backup after a successful replace. The marker is created first, so even a crash in the middle of the
    // deletion won't make recover() restore the old content over the new one
    static void commitBackup(File backup) {
        String token = replaceToken(backup);
        File marker = token != null ? new File(backup.getParentFile(), REPLACE_DONE_PREFIX + token) : null;
        boolean marked = false;
        if (marker != null) {
            try {
                marked = marker.createNewFile();
            } catch (IOException ignored) {
            }
        }
        if (!FileOps.deleteRecursively(backup)) {
            PhotonLog.warn("Could not remove temporary backup '" + backup.getAbsolutePath() + "'"
                    + (marked ? "; it will be removed on the next menu activation" : ""));
            return;
        }
        if (marked) marker.delete();
    }

    // Puts the backup back in dest's place after a failed replace, discarding whatever is there now
    static void restoreBackup(File dest, File backup) {
        if (dest.exists()) FileOps.deleteRecursively(dest);
        if (!backup.renameTo(dest)) {
            PhotonLog.error("Could not restore '%s' from '%s' after a failed replace", dest.getAbsolutePath(), backup.getAbsolutePath());
        }
    }

    // Walks dir and fixes what interrupted operations left behind. The visitor, if not null, receives every file that
    // isn't temporary. Returns how many items were recovered
    static int recover(File dir, Consumer<File> fileVisitor) {
        return recover(dir, new HashSet<>(), fileVisitor);
    }

    private static int recover(File dir, Set<Path> visited, Consumer<File> fileVisitor) {
        if (dir == null || !dir.isDirectory()) return 0;
        try {
            // Real paths, so a symlink loop is only walked once
            if (!visited.add(dir.toPath().toRealPath())) return 0;
        } catch (IOException | RuntimeException ex) {
            return 0;
        }
        File[] children = dir.listFiles();
        if (children == null) return 0;
        int recovered = 0;
        for (File child : children) {
            File current = child;
            String name = child.getName();
            if (isOwnName(name)) {
                Matcher renameTemp = RENAME_PATTERN.matcher(name);
                Matcher replaceBackup = REPLACE_BACKUP_PATTERN.matcher(name);
                Matcher replaceDone = REPLACE_DONE_PATTERN.matcher(name);
                if (renameTemp.matches()) {
                    File original = new File(dir, renameTemp.group(1));
                    // Never overwrites: if the original name is taken again, the leftover stays where it is
                    if (original.exists()) {
                        PhotonLog.warn("Found leftover '" + child.getAbsolutePath() + "' but '" + original.getName() + "' already exists; leaving it untouched");
                    } else if (child.renameTo(original)) {
                        PhotonLog.info("Recovered '" + original.getAbsolutePath() + "' from an interrupted case-only rename");
                        recovered++;
                        current = original;
                    } else {
                        PhotonLog.warn("Could not recover '" + child.getAbsolutePath() + "'");
                    }
                } else if (replaceBackup.matches()) {
                    current = recoverReplaceBackup(dir, child, replaceBackup.group(1), replaceBackup.group(2));
                    if (current != null) recovered++;
                } else if (replaceDone.matches()) {
                    discardOrphanMarker(dir, child, replaceDone.group(1));
                    continue;
                } else if (COPY_PATTERN.matcher(name).matches() && child.isFile()) {
                    // A copy temporary is never recovered, only deleted once it's old enough
                    if (System.currentTimeMillis() - child.lastModified() > STALE_TEMP_AGE_MILLIS && !child.delete()) {
                        PhotonLog.warn("Could not remove stale temporary file '" + child.getAbsolutePath() + "'");
                    }
                    continue;
                }
            }
            if (current == null) continue;
            if (current.isDirectory()) {
                recovered += recover(current, visited, isOwnName(current.getName()) ? null : fileVisitor);
            } else if (fileVisitor != null && !isOwnName(current.getName())) {
                fileVisitor.accept(current);
            }
        }
        return recovered;
    }

    // Decides what to do with a backup found on disk: ignore it (its replace is still running), delete it (the replace
    // had finished), put it back (the original is gone) or keep it as <name>_recovered (something new is already there).
    // Returns the recovered file, or null if there's nothing left to visit
    private static File recoverReplaceBackup(File dir, File backup, String token, String originalName) {
        // '.' and '..' would resolve outside this folder
        if (ACTIVE_REPLACEMENTS.contains(token) || ".".equals(originalName) || "..".equals(originalName)) return null;
        File marker = new File(dir, REPLACE_DONE_PREFIX + token);
        if (marker.exists()) {
            if (FileOps.deleteRecursively(backup)) {
                marker.delete();
                PhotonLog.info("Removed '" + backup.getAbsolutePath() + "' left over from a completed folder replacement");
            } else {
                PhotonLog.warn("Could not remove leftover backup '" + backup.getAbsolutePath() + "'");
            }
            return null;
        }
        File original = new File(dir, originalName);
        if (!original.exists()) {
            if (backup.renameTo(original)) {
                PhotonLog.info("Recovered '" + original.getAbsolutePath() + "' from an interrupted folder replacement");
                return original;
            }
            PhotonLog.warn("Could not recover '" + backup.getAbsolutePath() + "'");
            return null;
        }
        File kept = uniqueNamed(dir, originalName + "_recovered");
        if (backup.renameTo(kept)) {
            PhotonLog.warn("A folder replacement of '" + original.getAbsolutePath()
                    + "' was interrupted; its previous content was kept as '" + kept.getName() + "'");
            return kept;
        }
        PhotonLog.warn("Could not recover '" + backup.getAbsolutePath() + "'");
        return null;
    }

    // A marker whose backup is gone has nothing left to protect, so it's deleted (unless its replace is still running)
    private static void discardOrphanMarker(File dir, File marker, String token) {
        if (ACTIVE_REPLACEMENTS.contains(token) || new File(dir, REPLACE_BACKUP_PREFIX + token).exists()) return;
        if (marker.exists() && !marker.delete()) {
            PhotonLog.warn("Could not remove stale marker '" + marker.getAbsolutePath() + "'");
        }
    }

    private static File backupFor(File dest) {
        String name = dest.getName();
        if (name.getBytes(StandardCharsets.UTF_8).length > MAX_EMBEDDED_NAME_BYTES) {
            return uniqueSibling(dest, REPLACE_BACKUP_PREFIX);
        }
        return embeddedNameSibling(dest, REPLACE_BACKUP_PREFIX, name);
    }

    private static File embeddedNameSibling(File target, String prefix, String name) {
        File candidate;
        do {
            candidate = new File(target.getParentFile(), prefix + System.nanoTime() + "__" + name);
        } while (candidate.exists());
        return candidate;
    }

    private static String replaceToken(File backup) {
        Matcher matcher = REPLACE_BACKUP_PATTERN.matcher(backup.getName());
        return matcher.matches() ? matcher.group(1) : null;
    }

    private static File uniqueSibling(File target, String prefix) {
        File parent = target.getParentFile();
        File candidate;
        int attempt = 0;
        do {
            candidate = new File(parent, prefix + System.nanoTime() + "_" + (attempt++));
        } while (candidate.exists());
        return candidate;
    }

    private static File uniqueNamed(File dir, String name) {
        File candidate = new File(dir, name);
        for (int i = 2; candidate.exists(); i++) {
            candidate = new File(dir, name + "_" + i);
        }
        return candidate;
    }
}