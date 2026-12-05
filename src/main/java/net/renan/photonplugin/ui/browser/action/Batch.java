package net.renan.photonplugin.ui.browser.action;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.component.EdtSupport;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.conflict.ConflictResolution;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.naming.InvalidNameResolver;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class Batch {

    public final Component parent;
    public final BulkConflictResolver conflicts;
    public final InvalidNameResolver names;
    public final List<String> failed = new CopyOnWriteArrayList<>();
    private final BrowserPanel browser;
    private final int total;
    public int files;
    public int folders;
    public int unchanged;
    public boolean cancelled;
    private int position;

    public Batch(Component parent, BrowserPanel browser, int total) {
        this(parent, browser, total, new BulkConflictResolver(total));
    }

    public Batch(Component parent, BrowserPanel browser, int total, BulkConflictResolver conflicts) {
        this.parent = parent;
        this.browser = browser;
        this.total = total;
        this.conflicts = conflicts;
        this.names = new InvalidNameResolver(total);
    }

    public int done() {
        return files + folders;
    }

    public String progress() {
        return "(" + ++position + " / " + total + ")";
    }

    public String summary(String doneKey) {
        return MenuMessages.summary(files, folders, doneKey);
    }

    public File resolve(File dest) {
        ConflictResolution resolution = conflicts.resolve(parent, dest);
        cancelled |= resolution.action() == ConflictResolution.Action.CANCEL;
        return resolution.action() == ConflictResolution.Action.PROCEED ? resolution.targetFile() : null;
    }

    public Boolean askRecursive(File folder, String messageKey, String folderName) {
        File[] children = folder.listFiles();
        if (children == null || Arrays.stream(children).noneMatch(File::isDirectory)) return true;
        int choice = EdtSupport.onEdtChoice(() -> JOptionPane.showConfirmDialog(parent,
                L10N.t(messageKey, folderName), L10N.t("plugin.photon.resourcemenu.operation.question"),
                JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE));
        if (choice == JOptionPane.YES_OPTION || choice == JOptionPane.NO_OPTION)
            return choice == JOptionPane.YES_OPTION;
        cancelled = true;
        return null;
    }

    public void alert(String progress, String logMessage, Exception cause) {
        PhotonLog.error("%s", logMessage, cause);
        MenuDialogs.error(parent, progress + " " + L10N.t("plugin.photon.resourcemenu.import.failed") + MenuMessages.messageOf(cause));
    }

    public void run(Runnable work, Runnable onDone) {
        if (browser != null) browser.beginInternalMutation();
        EdtSupport.runFileTaskInBackground(parent, work, () -> {
            try {
                onDone.run();
            } finally {
                if (browser != null) browser.endInternalMutation();
            }
        });
    }

    public void report(String success, String failure, boolean canceledNotice) {
        if (done() > 0) {
            if (browser != null) browser.refresh();
            MenuDialogs.info(parent, success);
        } else if (!failed.isEmpty()) {
            MenuDialogs.error(parent, failure);
        } else if (canceledNotice) {
            MenuDialogs.canceled(parent);
        }
    }
}
