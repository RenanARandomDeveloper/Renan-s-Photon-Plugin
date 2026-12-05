package net.renan.photonplugin.ui.browser.transfer;

import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.BrowserPanel;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class FileDropSupport {

    private FileDropSupport() {
    }

    public static void install(Component target, BrowserPanel browser, String targetDescription,
                               Supplier<File> destinationSupplier, BooleanSupplier extraCondition,
                               Runnable onDragEnter, Runnable onDragExit) {
        new DropTarget(target, DnDConstants.ACTION_COPY_OR_MOVE, new DropTargetAdapter() {
            @Override
            public void dragEnter(DropTargetDragEvent dtde) {
                if (canAccept(browser, dtde) && conditionHolds()) {
                    dtde.acceptDrag(chooseAction(dtde.getSourceActions()));
                    if (onDragEnter != null) onDragEnter.run();
                } else {
                    dtde.rejectDrag();
                }
            }

            @Override
            public void dragExit(DropTargetEvent dte) {
                if (onDragExit != null) onDragExit.run();
            }

            @Override
            public void dragOver(DropTargetDragEvent dtde) {
                if (canAccept(browser, dtde) && conditionHolds())
                    dtde.acceptDrag(chooseAction(dtde.getSourceActions()));
            }

            @Override
            public void drop(DropTargetDropEvent dtde) {
                if (onDragExit != null) onDragExit.run();
                File dest = browser.isDragAndDropEnabled() && conditionHolds() ? destinationSupplier.get() : null;
                complete(browser, dtde, dest, targetDescription);
            }

            private boolean conditionHolds() {
                return extraCondition == null || extraCondition.getAsBoolean();
            }
        });
    }

    public static int chooseAction(int sourceActions) {
        return (sourceActions & DnDConstants.ACTION_COPY) != 0 ? DnDConstants.ACTION_COPY : DnDConstants.ACTION_MOVE;
    }

    public static boolean canAccept(BrowserPanel browser, DropTargetDragEvent dtde) {
        return browser.isDragAndDropEnabled() && dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
    }

    @SuppressWarnings("unchecked")
    public static void complete(BrowserPanel browser, DropTargetDropEvent dtde, File dest, String targetDescription) {
        if (dest == null) {
            dtde.rejectDrop();
            return;
        }
        List<File> internal = new ArrayList<>();
        List<File> external = new ArrayList<>();
        try {
            dtde.acceptDrop(chooseAction(dtde.getSourceActions()));
            for (File file : (List<File>) dtde.getTransferable().getTransferData(DataFlavor.javaFileListFlavor)) {
                (browser.isInternalDragItem(file) ? internal : external).add(file);
            }
            dtde.dropComplete(true);
        } catch (Exception ex) {
            PhotonLog.warn("Drag-and-drop onto " + targetDescription + " failed: " + ex.getMessage());
            dtde.dropComplete(false);
            return;
        }
        SwingUtilities.invokeLater(() -> {
            if (!internal.isEmpty()) browser.performMoveWithFeedback(internal, dest);
            if (!external.isEmpty()) browser.performExternalDropWithFeedback(external, dest);
        });
    }
}