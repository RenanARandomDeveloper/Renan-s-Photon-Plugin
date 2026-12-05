package net.renan.photonplugin.foldercreators;

import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;

final class FolderCreator {

    private FolderCreator() {
    }

    static void buildStructure(File workspaceRoot, String base, String... folders) {
        if (workspaceRoot == null || !workspaceRoot.isDirectory()) {
            PhotonLog.error("Invalid workspace root, skipping folder creation: " + workspaceRoot);
            return;
        }

        Path baseDir = workspaceRoot.toPath().resolve(base);

        for (String folder : folders) {
            Path target = baseDir.resolve(folder);

            if (Files.isDirectory(target)) {
                continue;
            }

            try {
                Files.createDirectories(target);
                PhotonLog.info("Created: %s", target);
            } catch (FileAlreadyExistsException e) {
                PhotonLog.warn("Path already exists but is not a directory, skipping: %s", target);
            } catch (IOException e) {
                PhotonLog.error("Failed to create directory '" + target + "'", e);
            }
        }
    }
}