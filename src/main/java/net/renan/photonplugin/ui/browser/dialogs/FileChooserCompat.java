package net.renan.photonplugin.ui.browser.dialogs;

import net.mcreator.ui.dialogs.file.FileChooserType;
import net.mcreator.ui.dialogs.file.FileDialogs;
import net.renan.photonplugin.io.PhotonLog;

import java.awt.*;
import java.io.File;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;

// Opens MCreator's file chooser with one filter that accepts several patterns (e.g. a single "Images" entry for *.png
// and *.jpg). Not every MCreator version has that overload, and its filter class differs between versions, so it's
// reached through reflection; when it isn't found, the plain per-extension dialogs are used instead.
public final class FileChooserCompat {

    // The filter classes getFileChooserDialog may take, depending on the MCreator version, in order of preference
    private static final String[] FILTER_TYPES = {
            "net.mcreator.ui.dialogs.file.ExtensionFilter",
            "javafx.stage.FileChooser$ExtensionFilter"
    };

    private static final File[] NONE = new File[0];

    private FileChooserCompat() {
    }

    // Returns the chosen files, or an empty array if the dialog was cancelled
    public static File[] open(Window parent, boolean multiSelect, String description, String... patterns) {
        Binding binding = binding();
        if (binding != null) {
            try {
                return binding.open(parent, multiSelect, description, patterns);
            } catch (InvocationTargetException e) {
                throw rethrow(e.getCause());
            } catch (ReflectiveOperationException | LinkageError e) {
                PhotonLog.warn("File dialog binding failed (" + e + "); using per-extension filters");
            }
        }
        return openPerExtension(parent, multiSelect, patterns);
    }

    // A LinkageError while initializing Holder means the MCreator dialog classes aren't usable, which counts as no
    // binding
    private static Binding binding() {
        try {
            return Holder.BINDING;
        } catch (LinkageError e) {
            return null;
        }
    }

    // Fallback: these dialogs only take extensions ("*.png" becomes ".png"), so the description is lost
    private static File[] openPerExtension(Window parent, boolean multiSelect, String[] patterns) {
        String[] extensions = Arrays.stream(patterns)
                .map(pattern -> pattern.startsWith("*") ? pattern.substring(1) : pattern)
                .toArray(String[]::new);
        if (multiSelect) {
            File[] selected = FileDialogs.getMultiOpenDialog(parent, extensions);
            return selected != null ? selected : NONE;
        }
        File selected = FileDialogs.getOpenDialog(parent, extensions);
        return selected != null ? new File[]{selected} : NONE;
    }

    private static File[] asFiles(Object result) {
        return switch (result) {
            case File[] files -> files;
            case File file -> new File[]{file};
            case null, default -> NONE;
        };
    }

    // A reflective call wraps the real failure in an InvocationTargetException; unwrap it so callers see the original
    private static RuntimeException rethrow(Throwable cause) {
        if (cause instanceof RuntimeException runtime) return runtime;
        if (cause instanceof Error error) throw error;
        return new IllegalStateException(cause);
    }

    private record Binding(Method dialog, Constructor<?> filter, Class<?> filterType) {

        File[] open(Window parent, boolean multiSelect, String description, String[] patterns)
                throws ReflectiveOperationException {
            Object filters = Array.newInstance(filterType, 1);
            Array.set(filters, 0, filter.newInstance(description, patterns));
            return asFiles(dialog.invoke(null, parent, FileChooserType.OPEN, multiSelect, null, filters));
        }
    }

    // Resolved once, on first use
    private static final class Holder {
        static final Binding BINDING = bind();

        // Looks for the first filter type that has both the constructor and the getFileChooserDialog overload. Null if
        // none does
        private static Binding bind() {
            ClassLoader loader = FileDialogs.class.getClassLoader();
            for (String typeName : FILTER_TYPES) {
                try {
                    Class<?> filterType = Class.forName(typeName, false, loader);
                    Constructor<?> filter = filterType.getConstructor(String.class, String[].class);
                    Method dialog = FileDialogs.class.getMethod("getFileChooserDialog",
                            Window.class, FileChooserType.class, boolean.class, String.class, filterType.arrayType());
                    return new Binding(dialog, filter, filterType);
                } catch (ReflectiveOperationException | LinkageError ignored) {
                }
            }
            PhotonLog.warn("No combined-filter file dialog API found in this MCreator version; using per-extension filters");
            return null;
        }
    }
}