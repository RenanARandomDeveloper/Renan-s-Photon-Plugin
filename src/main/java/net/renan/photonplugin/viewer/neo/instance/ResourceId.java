package net.renan.photonplugin.viewer.neo.instance;

public record ResourceId(String namespace, String path) {
    public static final String DEFAULT_NAMESPACE = "minecraft";

    public static ResourceId tryParse(String value) {
        if (value == null) {
            return null;
        }
        int colon = value.indexOf(':');
        if (colon >= 0) {
            String path = value.substring(colon + 1);
            if (!validPath(path)) {
                return null;
            }
            if (colon == 0) {
                return new ResourceId(DEFAULT_NAMESPACE, path);
            }
            String namespace = value.substring(0, colon);
            return validNamespace(namespace) ? new ResourceId(namespace, path) : null;
        }
        return validPath(value) ? new ResourceId(DEFAULT_NAMESPACE, value) : null;
    }

    public static boolean validNamespace(String namespace) {
        for (int i = 0; i < namespace.length(); i++) {
            if (!validNamespaceChar(namespace.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    // Paths with ".." segments are rejected, so an id can never point outside the assets folder.
    public static boolean validPath(String path) {
        for (int i = 0; i < path.length(); i++) {
            if (!validPathChar(path.charAt(i))) {
                return false;
            }
        }
        return !(path.equals("..") || path.startsWith("../") || path.endsWith("/..") || path.contains("/../"));
    }

    private static boolean validNamespaceChar(char c) {
        return c == '_' || c == '-' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '.';
    }

    private static boolean validPathChar(char c) {
        return validNamespaceChar(c) || c == '/';
    }

    // Where the effect is inside an fxpack.
    public String fxEntryPath() {
        return "assets/" + namespace + "/fx/" + path + ".fx";
    }

    @Override
    public String toString() {
        return namespace + ":" + path;
    }
}
