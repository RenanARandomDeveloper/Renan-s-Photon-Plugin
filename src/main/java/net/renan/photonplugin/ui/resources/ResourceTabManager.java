package net.renan.photonplugin.ui.resources;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.lang.reflect.*;
import java.util.function.Supplier;

public final class ResourceTabManager {

    private static final String RESOURCES_PANEL_CLASS_NAME = "WorkspacePanelResources";
    private static final String ADD_TAB_METHOD = "addResourcesTab";
    private static final String REGISTRY_KEY = "photon";
    private static final String TAB_NAME = "PhotonResourcesTab";
    private static final int MAX_SEARCH_DEPTH = 24;

    private static final ClassLoader CORE_LOADER = MCreator.class.getClassLoader();

    private ResourceTabManager() {
    }

    public static Tab tab(String titleKey, Supplier<? extends Component> content) {
        return new Tab(L10N.t(titleKey), content);
    }

    public static Supplier<File> workspaceDir(MCreator mcreator, String relativePath) {
        return () -> new File(mcreator.getWorkspace().getWorkspaceFolder(), relativePath);
    }

    public static JPanel combine(Tab... tabs) {
        JTabbedPane tabbedPane = new JTabbedPane();
        tabbedPane.setOpaque(false);
        for (Tab tab : tabs) {
            try {
                Component content = tab.content().get();
                if (content != null) tabbedPane.addTab(tab.title(), content);
            } catch (RuntimeException | LinkageError e) {
                PhotonLog.error("Failed to build the '%s' tab; the remaining tabs are unaffected", tab.title(), e);
            }
        }
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.add(tabbedPane, BorderLayout.CENTER);
        return wrapper;
    }

    public static void install(MCreator mcreator, ResourceTabPanelFactory panelFactory) {
        onEdt(() -> {
            Container resourcesPan = resolveResourcesPan(mcreator);
            if (resourcesPan == null) return;
            JTabbedPane tabs = tabbedPaneOf(resourcesPan);
            removePhotonTabs(tabs);
            JPanel panel = createGuarded(mcreator, panelFactory);
            if (panel == null) return;
            panel.setName(TAB_NAME);

            String title = L10N.t("plugin.photon.resourcemenu.tab.photon");
            if (tabs != null) {
                tabs.addTab(title, panel);
                refresh(tabs);
            } else if (!addThroughMcreatorApi(resourcesPan, title, panel)) {
                PhotonLog.warn("No tab container found in " + resourcesPan.getClass().getName() + "; the Photon tab was not attached");
                return;
            }
            PhotonLog.info("Photon tab added to the resources panel.");
        });
    }

    public static void uninstall(MCreator mcreator) {
        onEdt(() -> {
            JTabbedPane tabs = findResourceTabbedPane(mcreator);
            if (removePhotonTabs(tabs)) {
                refresh(tabs);
                PhotonLog.info("Photon tab removed from the resources panel.");
            }
        });
    }

    private static void onEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }

    private static boolean isCore(Class<?> type) {
        return CORE_LOADER != null && type.getClassLoader() == CORE_LOADER;
    }

    // Looks for the public member first and, failing that, one declared in MCreator's own classes (the only ones where
    // trySetAccessible is attempted). Returns null if there isn't one.
    private static <M extends AccessibleObject & Member> M lookup(Class<?> type, MemberFinder<M> publicFinder,
                                                                  MemberFinder<M> declaredFinder) {
        try {
            M member = publicFinder.find(type);
            if (isCore(member.getDeclaringClass())) member.trySetAccessible();
            return member;
        } catch (ReflectiveOperationException ignored) {
        }
        for (Class<?> cls = type; cls != null; cls = cls.getSuperclass()) {
            if (!isCore(cls)) continue;
            try {
                M member = declaredFinder.find(cls);
                if (member.trySetAccessible()) return member;
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return null;
    }

    private static Object invokeNoArgMethod(Object target, String methodName) {
        if (target == null) return null;
        Method method = lookup(target.getClass(), cls -> cls.getMethod(methodName), cls -> cls.getDeclaredMethod(methodName));
        if (method == null) return null;
        try {
            return method.invoke(target);
        } catch (InvocationTargetException e) {
            PhotonLog.error("Method '%s' threw on %s", methodName, target.getClass().getName(), e.getCause());
        } catch (ReflectiveOperationException | RuntimeException e) {
            PhotonLog.error("Failed to invoke method '%s' on %s", methodName, target.getClass().getName(), e);
        }
        return null;
    }

    private static Object readField(Object target, String fieldName) {
        if (target == null) return null;
        Field field = lookup(target.getClass(), cls -> cls.getField(fieldName), cls -> cls.getDeclaredField(fieldName));
        if (field == null) return null;
        try {
            return field.get(target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            PhotonLog.error("Failed to read field '%s' on %s", fieldName, target.getClass().getName(), e);
            return null;
        }
    }

    private static Container findContainerBySimpleClassName(Component root, String simpleName, int depth) {
        if (root == null || depth > MAX_SEARCH_DEPTH) return null;
        if (root instanceof Container container) {
            if (simpleName.equals(root.getClass().getSimpleName())) return container;
            for (Component child : container.getComponents()) {
                Container found = findContainerBySimpleClassName(child, simpleName, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Container resolveResourcesPan(MCreator mcreator) {
        if (mcreator == null) return null;

        Object workspacePanel = invokeNoArgMethod(mcreator, "getWorkspacePanel");
        if (workspacePanel == null) workspacePanel = readField(mcreator, "mv");

        if (readField(workspacePanel, "resourcesPan") instanceof Container container) return container;
        if (readField(mcreator, "resourcesPan") instanceof Container container) return container;

        Container legacyContainer = findContainerBySimpleClassName(mcreator.getContentPane(),
                RESOURCES_PANEL_CLASS_NAME, 0);
        if (legacyContainer != null) {
            PhotonLog.info("Resolved resources panel through legacy Swing tree lookup for " + mcreator.getClass().getName());
            return legacyContainer;
        }

        PhotonLog.error("Unable to resolve the resources panel for MCreator instance of type %s", mcreator.getClass().getName());
        return null;
    }

    private static JTabbedPane tabbedPaneOf(Container resourcesPan) {
        if (resourcesPan == null) return null;
        for (Component component : resourcesPan.getComponents()) {
            if (component instanceof JTabbedPane tabbedPane) return tabbedPane;
        }
        return null;
    }

    public static JTabbedPane findResourceTabbedPane(MCreator mcreator) {
        return tabbedPaneOf(resolveResourcesPan(mcreator));
    }

    private static boolean removePhotonTabs(JTabbedPane tabs) {
        if (tabs == null) return false;
        boolean removed = false;
        for (int i = tabs.getTabCount() - 1; i >= 0; i--) {
            if (TAB_NAME.equals(tabs.getComponentAt(i).getName())) {
                tabs.removeTabAt(i);
                removed = true;
            }
        }
        return removed;
    }

    private static void refresh(JTabbedPane tabs) {
        tabs.revalidate();
        tabs.repaint();
    }

    private static JPanel createGuarded(MCreator mcreator, ResourceTabPanelFactory panelFactory) {
        try {
            return panelFactory.create(mcreator);
        } catch (RuntimeException | LinkageError e) {
            PhotonLog.error("Failed to build the Photon resources panel", e);
            return null;
        }
    }

    private static TabAdder findTabAdder(Class<?> type) {
        for (Method method : type.getMethods()) {
            if (!ADD_TAB_METHOD.equals(method.getName())) continue;
            Class<?>[] types = method.getParameterTypes();
            boolean plain = types.length == 2 && types[0] == String.class && types[1].isAssignableFrom(JPanel.class);
            boolean keyed = types.length == 3 && types[0] == String.class && types[1] == String.class
                    && types[2].isAssignableFrom(JPanel.class);
            if (plain || keyed) {
                if (isCore(method.getDeclaringClass())) method.trySetAccessible();
                return new TabAdder(method, keyed);
            }
        }
        return null;
    }

    private static boolean addThroughMcreatorApi(Container resourcesPan, String title, JPanel panel) {
        Class<?> type = resourcesPan.getClass();
        TabAdder adder = findTabAdder(type);
        if (adder == null) return false;
        try {
            adder.invoke(resourcesPan, title, panel);
            return true;
        } catch (InvocationTargetException e) {
            PhotonLog.error("%s threw on %s", ADD_TAB_METHOD, type.getName(), e.getCause());
        } catch (ReflectiveOperationException | RuntimeException e) {
            PhotonLog.error("%s invocation failed on %s", ADD_TAB_METHOD, type.getName(), e);
        }
        return false;
    }

    @FunctionalInterface
    private interface MemberFinder<M extends AccessibleObject & Member> {
        M find(Class<?> type) throws ReflectiveOperationException;
    }

    @FunctionalInterface
    public interface ResourceTabPanelFactory {
        JPanel create(MCreator mcreator);
    }

    private record TabAdder(Method method, boolean keyed) {

        void invoke(Container target, String title, JPanel panel) throws ReflectiveOperationException {
            if (keyed) {
                method.invoke(target, REGISTRY_KEY, title, panel);
            } else {
                method.invoke(target, title, panel);
            }
        }
    }

    public record Tab(String title, Supplier<? extends Component> content) {
    }
}