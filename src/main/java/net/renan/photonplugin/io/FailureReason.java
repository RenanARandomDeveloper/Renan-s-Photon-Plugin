package net.renan.photonplugin.io;

import net.mcreator.ui.init.L10N;

import java.nio.file.*;
import java.util.Objects;

// The part of a failure worth showing the user. NIO exceptions carry only the path in getMessage(), so what is shown
// is their reason, or their kind when they have none.
public final class FailureReason {
    private FailureReason() {
    }

    public static String of(Throwable cause) {
        return switch (cause) {
            case FileSystemException e when e.getReason() != null -> e.getReason();
            case FileAlreadyExistsException ignored -> L10N.t("plugin.photon.workspacemenu.error.fs.exists");
            case NoSuchFileException ignored -> L10N.t("plugin.photon.workspacemenu.error.fs.not_found");
            case AccessDeniedException ignored -> L10N.t("plugin.photon.workspacemenu.error.fs.access_denied");
            case DirectoryNotEmptyException ignored -> L10N.t("plugin.photon.workspacemenu.error.fs.not_empty");
            case NotDirectoryException ignored -> L10N.t("plugin.photon.workspacemenu.error.fs.not_directory");
            case FileSystemException e -> e.getClass().getSimpleName();
            default -> Objects.requireNonNullElse(cause.getMessage(), cause.toString());
        };
    }
}