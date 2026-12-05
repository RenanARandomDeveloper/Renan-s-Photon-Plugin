package net.renan.photonplugin.blockly;

import net.mcreator.minecraft.DataListEntry;
import net.mcreator.ui.MCreator;
import net.mcreator.ui.dialogs.DataListSelectorDialog;
import net.mcreator.ui.init.L10N;
import net.mcreator.workspace.Workspace;
import net.renan.photonplugin.blockly.effectlist.FXListManager;
import net.renan.photonplugin.io.PhotonLog;

import javax.swing.*;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

// Java <-> JS bridge for Blockly: opens the FX selector (Swing) from a block and hands {name, readable name} back to the JS.
// IN_LOOP is static because the JavaFX nested loop is shared by every instance.
public final class BlocklyJS {
    private static final AtomicBoolean IN_LOOP = new AtomicBoolean();
    private final WeakReference<MCreator> mcreator;
    private final boolean modernApi;
    private final AtomicBoolean busy = new AtomicBoolean();

    public BlocklyJS(MCreator mcreator, boolean modernApi) {
        this.mcreator = new WeakReference<>(Objects.requireNonNull(mcreator));
        this.modernApi = modernApi;
        PhotonLog.info("bridge initialized (Using New API: %b)", modernApi);
    }

    public static String readableName(String name) {
        return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static void deliver(Consumer<String[]> reply, String[] result) {
        if (reply == null) return;
        try {
            reply.accept(result);
        } catch (Exception e) { // a broken callback must not leak into the EDT's global handler
            PhotonLog.error("FX selector callback failed", e);
        }
    }

    // Returns the {value, label} pair passed to JavaScript when the selection is canceled, the window closes, or an error occurs.
    private static String[] noEntry() {
        return new String[]{"", L10N.t("blockly.extension.data_list_selector.no_entry")};
    }

    // Mutable on purpose (Collectors.toList) since the dialog may sort or filter it in place.
    private static List<DataListEntry> fxEntries(Workspace workspace) {
        return FXListManager.getEntries(workspace.getWorkspaceFolder()).stream()
                .map(BlocklyJS::entry)
                .collect(Collectors.toList());
    }

    private static DataListEntry entry(String name) {
        return new DataListEntry.Dummy(name) {
            @Override
            public String getReadableName() {
                return readableName(getName());
            }
        };
    }

    // The modern API hands over the callback as a Consumer. The legacy one gets a JSObject from the WebView and needs adapting.
    public Object getBridgeObject() {
        return modernApi ? new NewBridge() : new BridgeLegacy();
    }

    // Schedules the dialog on the EDT. Returns false (without calling reply) if one is already open.
    // Once scheduled, reply is always called at the end.
    private boolean open(Consumer<String[]> reply) {
        // IN_LOOP: a reentrant request inside another one's nested loop that hasn't unwound yet. Accepting it would break the LIFO order of the loops
        if (IN_LOOP.get() || !busy.compareAndSet(false, true)) {
            PhotonLog.warn("FX selector is already open - duplicate request ignored.");
            return false;
        }
        SwingUtilities.invokeLater(() -> {
            String[] result = noEntry();
            try {
                result = selectEntry();
            } finally { // even on an Error: release the lock and unblock the nested loop
                busy.set(false);
                deliver(reply, result);
            }
        });
        return true;
    }

    private String[] selectEntry() {
        MCreator mc = mcreator.get();
        if (mc == null) return noEntry(); // window already closed
        try {
            mc.toFront();
            mc.requestFocus();
            DataListEntry picked = DataListSelectorDialog.openSelectorDialog(mc, BlocklyJS::fxEntries,
                    L10N.t("dialog.selector.title"), L10N.t("dialog.selector.photon_fx.message"));
            if (picked != null) {
                PhotonLog.info("FX selected: %s", picked.getName());
                return new String[]{picked.getName(), picked.getReadableName()};
            }
        } catch (Exception | LinkageError e) { // LinkageError: a MCreator signature changed between versions
            PhotonLog.error("FX selector failed", e);
        }
        return noEntry();
    }

    public final class NewBridge {
        @SuppressWarnings("unused") // called from JS
        public void openDataListEntrySelector(Consumer<String[]> callback) {
            if (!open(callback)) deliver(callback, noEntry());
        }
    }

    // The old JS expects a synchronous return, so when possible this blocks with a JavaFX nested loop until the dialog closes.
    public final class BridgeLegacy {
        @SuppressWarnings("unused") // called from JS
        public void openDataListEntrySelector(Object jsCallback) {
            Consumer<String[]> reply = r -> FXCompat.callJs(jsCallback, "callback", r[0], r[1]);
            Object loop = new Object();
            AtomicBoolean blocking = new AtomicBoolean(); // only changes on the FX thread, the same one the task below runs on

            // The result always comes back through the FX thread. With a nested loop active it ends the loop, otherwise it replies directly.
            if (!open(r -> FXCompat.runOnFx(() -> {
                if (blocking.get()) FXCompat.exitNestedLoop(loop, r);
                else reply.accept(r);
            }))) {
                reply.accept(noEntry());
                return;
            }
            if (!FXCompat.isFxThread()) return; // can't block the JS here, so the answer arrives asynchronously

            // Blocks the JS (nested loop, like MCreator itself does) while the Swing dialog runs on the EDT.
            blocking.set(true);
            IN_LOOP.set(true);
            Object result;
            try {
                result = FXCompat.enterNestedLoop(loop);
            } finally {
                IN_LOOP.set(false);
                blocking.set(false);
            }
            // result == null: the loop never actually opened. The dialog stays on screen and the answer arrives asynchronously.
            if (result instanceof String[] picked) reply.accept(picked);
        }
    }
}
