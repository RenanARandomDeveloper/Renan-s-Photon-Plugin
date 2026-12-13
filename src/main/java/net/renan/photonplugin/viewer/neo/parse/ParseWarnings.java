package net.renan.photonplugin.viewer.neo.parse;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

// Warnings raised by the static parsers (which have no diagnostics to call), gathered while a scene is being parsed
// and handed to a sink when it finishes. Outside a collecting scope they are dropped.
public final class ParseWarnings {
    private static final ThreadLocal<Set<String>> CURRENT = new ThreadLocal<>();

    private ParseWarnings() {
    }

    static <T> T collecting(Consumer<String> sink, Supplier<T> parse) {
        Set<String> outer = CURRENT.get();
        Set<String> found = new LinkedHashSet<>();
        CURRENT.set(found);
        try {
            return parse.get();
        } finally {
            if (outer == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(outer);
            }
            found.forEach(sink);
        }
    }

    public static void warn(String message) {
        Set<String> found = CURRENT.get();
        if (found != null) {
            found.add(message);
        }
    }
}
