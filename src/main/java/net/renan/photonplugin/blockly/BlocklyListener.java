package net.renan.photonplugin.blockly;

import net.mcreator.plugin.JavaPlugin;
import net.mcreator.plugin.MCREventListener;
import net.mcreator.ui.MCreator;
import net.renan.photonplugin.io.PhotonLog;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

public final class BlocklyListener {

    private static final String EVENT_PKG = "net.mcreator.plugin.events.ui.";
    private static final String BRIDGE_NAME = "photon_fx";
    // One bridge per panel. Weak keys so it goes away with the panel.
    private static final Map<Object, Object> BRIDGES = Collections.synchronizedMap(new WeakHashMap<>());
    // Tracks WebEngines that already have a reload listener to avoid registering it twice.
    private static final Set<Object> HOOKED_ENGINES = Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));

    private BlocklyListener() {
    }

    // Newer MCreator versions use BlocklyPanelRegisterDOMData, older ones use BlocklyPanelRegisterJSObjects.
    // We hook into whichever event exists (the modern one wins if both do).
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void register(JavaPlugin plugin) {
        Class<?> domEvent = findEvent("BlocklyPanelRegisterDOMData");
        Class<?> jsEvent = findEvent("BlocklyPanelRegisterJSObjects");
        if (domEvent == null && jsEvent == null) {
            PhotonLog.error("Blockly event classes not found; FX selector will not be registered.");
            return;
        }
        boolean modern = domEvent != null;

        MCREventListener listener = event -> {
            try {
                onEvent(event, modern, jsEvent != null);
            } catch (RuntimeException | LinkageError e) { // a plugin must not break the host's event dispatch
                PhotonLog.error("photon_fx: failed to handle " + event.getClass().getName(), e);
            }
        };
        plugin.addListener((Class) (modern ? domEvent : jsEvent), listener);
        PhotonLog.info("Blockly listener registered (%s API)", modern ? "modern" : "legacy");
    }

    private static void onEvent(Object event, boolean modern, boolean legacy) {
        Object panel = call(event, "getBlocklyPanel");
        if (panel == null) return;

        Object owner = call(panel, "getMCreator");
        if (!(owner instanceof MCreator mcreator)) {
            if (owner != null)
                PhotonLog.error("getMCreator() returned an unexpected type: " + owner.getClass().getName());
            return;
        }
        Object bridge = BRIDGES.computeIfAbsent(panel, p -> new BlocklyJS(mcreator, modern).getBridgeObject());

        if (modern) {
            // First try on the current thread without logging. If that fails, retry on the FX thread (or inline without JavaFX) with logging.
            if (!attach(event, panel, bridge, true, legacy, false)) {
                FXCompat.runOnFx(() -> attach(event, panel, bridge, true, legacy, true));
            }
        } else {
            FXCompat.runOnFx(() -> {
                attach(event, panel, bridge, false, true, true);
                hookReload(panel, bridge);
            });
        }
    }

    // Order of attempts: the modern API's DOM bridge first, then (if the legacy API is available) direct injection into the WebEngine, and finally the DOM window.
    private static boolean attach(Object event, Object panel, Object bridge, boolean modern, boolean legacy, boolean log) {
        boolean ok = (modern && addDomBridge(event, bridge, log))
                || (legacy && (injectIntoEngine(panel, bridge) || putDomWindow(event, bridge, log)));
        if (!ok && log) PhotonLog.error("Failed to register 'photon_fx' bridge. FX selector will be unavailable.");
        return ok;
    }

    private static boolean addDomBridge(Object event, Object bridge, boolean log) {
        try {
            event.getClass().getMethod("addJavaScriptBridge", String.class, Object.class).invoke(event, BRIDGE_NAME, bridge);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (log) PhotonLog.error("addJavaScriptBridge failed.", e);
            return false;
        }
    }

    private static boolean injectIntoEngine(Object panel, Object bridge) {
        return FXCompat.setWindowMember(FXCompat.findWebEngine(panel), BRIDGE_NAME, bridge);
    }

    private static boolean putDomWindow(Object event, Object bridge, boolean log) {
        try {
            Object window = event.getClass().getMethod("getDOMWindow").invoke(event);
            if (window == null) {
                if (log) PhotonLog.warn("getDOMWindow() returned null; DOM window not ready yet.");
                return false;
            }
            window.getClass().getMethod("put", Object.class, Object.class).invoke(window, BRIDGE_NAME, bridge);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (log) PhotonLog.error("getDOMWindow().put failed.", e);
            return false;
        }
    }

    // Re-injects the bridge after every successful page load, since the recreated window loses 'photon_fx'.
    private static void hookReload(Object panel, Object bridge) {
        Object engine = FXCompat.findWebEngine(panel);
        if (engine == null) {
            PhotonLog.warn("Could not locate WebEngine; legacy bridge relies on the initial injection only.");
        } else if (HOOKED_ENGINES.add(engine)
                && !FXCompat.onLoadSucceeded(engine, () -> FXCompat.setWindowMember(engine, BRIDGE_NAME, bridge))) {
            HOOKED_ENGINES.remove(engine);
            PhotonLog.warn("Could not attach WebEngine load listener; legacy bridge relies on the initial injection only.");
        }
    }

    // Getters are called through reflection because the event and panel classes differ between MCreator versions.
    private static Object call(Object target, String method) {
        try {
            return target.getClass().getMethod(method).invoke(target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            PhotonLog.error(method + "() failed on " + target.getClass().getName(), e);
            return null;
        }
    }

    // Checks for the .class before loading it. A missing event is expected on versions that don't have it, so it's not an error.
    private static Class<?> findEvent(String simpleName) {
        ClassLoader loader = BlocklyListener.class.getClassLoader();
        String name = EVENT_PKG + simpleName;
        if (loader.getResource(name.replace('.', '/') + ".class") == null) return null;
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException | LinkageError e) { // the .class exists but won't load, which is a real error
            PhotonLog.error("Failed to load " + name, e);
            return null;
        }
    }
}
