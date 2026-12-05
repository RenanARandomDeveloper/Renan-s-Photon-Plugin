package net.renan.photonplugin.blockly;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.io.PhotonLog;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

// JavaFX is only touched through reflection so the plugin still loads without it (null API = calls return their fallback; runOnFx runs the task inline).
final class FXCompat {

    private static final Api API = resolve();

    private FXCompat() {
    }

    static boolean isFxThread() {
        return guarded("Platform.isFxApplicationThread", false, () -> (Boolean) API.isFxThread().invoke(null));
    }

    // Without JavaFX (or if runLater fails), just run the task inline.
    static void runOnFx(Runnable task) {
        boolean queued = guarded("Platform.runLater", false, () -> {
            API.runLater().invoke(null, task);
            return true;
        });
        if (!queued) task.run();
    }

    // Blocks the FX thread (while it keeps processing events) until exitNestedLoop(key, value) is called, then returns that value. Null on failure.
    static Object enterNestedLoop(Object key) {
        return guarded("Platform.enterNestedEventLoop", null, () -> API.enterLoop().invoke(null, key));
    }

    static void exitNestedLoop(Object key, Object value) {
        guarded("Platform.exitNestedEventLoop", null, () -> API.exitLoop().invoke(null, key, value));
    }

    // Finds the WebEngine by walking the node tree down from the panel's scene root.
    static Object findWebEngine(Object panel) {
        return panel == null ? null : guarded("WebEngine lookup", null, () -> {
            Object scene = panel.getClass().getMethod("getScene").invoke(panel);
            return engineIn(scene == null ? null : scene.getClass().getMethod("getRoot").invoke(scene));
        });
    }

    static boolean setWindowMember(Object engine, String name, Object value) {
        return engine != null && guarded("window." + name + " injection", false, () -> {
            Object window = API.executeScript().invoke(engine, "window");
            if (window == null) return false;
            API.setMember().invoke(window, name, value);
            return true;
        });
    }

    static void callJs(Object jsObject, String function, Object... args) {
        if (jsObject != null) {
            guarded("JSObject.call(" + function + ")", null, () -> API.call().invoke(jsObject, function, args));
        }
    }

    // This is a dynamic proxy because ChangeListener is only reachable through reflection. Only 'changed' does anything,
    // so the Object methods have to be handled by hand.
    static boolean onLoadSucceeded(Object engine, Runnable task) {
        return engine != null && guarded("WebEngine load listener", false, () -> {
            Object state = API.stateProperty().invoke(API.getLoadWorker().invoke(engine));
            Class<?> type = API.addListener().getParameterTypes()[0]; // ChangeListener
            Object listener = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "changed" -> {
                            if (API.succeeded().equals(args[2])) task.run();
                            yield null;
                        }
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "toString" -> "PhotonLoadListener@" + Integer.toHexString(System.identityHashCode(proxy));
                        default -> null;
                    });
            API.addListener().invoke(state, listener);
            return true;
        });
    }

    private static Object engineIn(Object node) throws ReflectiveOperationException {
        // getEngine() is declared on WebView and getChildrenUnmodifiable() on Parent, so the declaring class doubles as the instanceof check
        if (API.getEngine().getDeclaringClass().isInstance(node)) return API.getEngine().invoke(node);
        if (API.children().getDeclaringClass().isInstance(node) && API.children().invoke(node) instanceof Iterable<?> kids) {
            for (Object kid : kids) {
                Object engine = engineIn(kid);
                if (engine != null) return engine;
            }
        }
        return null;
    }

    // Without JavaFX it quietly returns the fallback. A reflection failure logs a warning and returns the fallback.
    private static <T> T guarded(String what, T fallback, Call<T> call) {
        if (API == null) return fallback;
        try {
            return call.get();
        } catch (ReflectiveOperationException | RuntimeException e) {
            PhotonLog.warn(what + " failed.", e);
            return fallback;
        }
    }

    private static Api resolve() {
        try {
            return new Api(
                    method("javafx.application.Platform", "runLater", Runnable.class),
                    method("javafx.application.Platform", "isFxApplicationThread"),
                    method("javafx.application.Platform", "enterNestedEventLoop", Object.class),
                    method("javafx.application.Platform", "exitNestedEventLoop", Object.class, Object.class),
                    method("javafx.scene.web.WebView", "getEngine"),
                    method("javafx.scene.Parent", "getChildrenUnmodifiable"),
                    method("javafx.scene.web.WebEngine", "executeScript", String.class),
                    method("javafx.scene.web.WebEngine", "getLoadWorker"),
                    method("javafx.concurrent.Worker", "stateProperty"),
                    method("javafx.beans.value.ObservableValue", "addListener", load("javafx.beans.value.ChangeListener")),
                    load("javafx.concurrent.Worker$State").getField("SUCCEEDED").get(null),
                    method("netscape.javascript.JSObject", "setMember", String.class, Object.class),
                    method("netscape.javascript.JSObject", "call", String.class, Object[].class));
        } catch (ReflectiveOperationException | RuntimeException |
                 LinkageError e) { // a static initializer must never throw
            PhotonLog.info("JavaFX not available (%s); legacy WebView bridge disabled.", e.toString());
            return null;
        }
    }

    private static Method method(String type, String name, Class<?>... params) throws ReflectiveOperationException {
        return load(type).getMethod(name, params);
    }

    // Tries several class loaders since the plugin's own loader might not see the JavaFX classes.
    private static Class<?> load(String name) throws ClassNotFoundException {
        for (ClassLoader loader : new ClassLoader[]{Thread.currentThread().getContextClassLoader(),
                MCreator.class.getClassLoader(), ClassLoader.getSystemClassLoader()}) {
            try {
                if (loader != null) return Class.forName(name, false, loader);
            } catch (ClassNotFoundException ignored) { // try the next loader
            }
        }
        throw new ClassNotFoundException(name);
    }

    @FunctionalInterface
    private interface Call<T> {
        T get() throws ReflectiveOperationException;
    }

    // Reflection methods, resolved once at startup.
    private record Api(Method runLater, Method isFxThread, Method enterLoop, Method exitLoop,
                       Method getEngine, Method children, Method executeScript, Method getLoadWorker,
                       Method stateProperty, Method addListener, Object succeeded, Method setMember, Method call) {
    }
}