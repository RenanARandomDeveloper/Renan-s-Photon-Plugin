package net.renan.photonplugin.ui.workspace.util;

import net.mcreator.ui.init.UIRES;
import net.renan.photonplugin.io.PhotonLog;

import javax.swing.*;
import java.awt.*;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class IconUtils {
    private static final Map<String, Icon> CACHE = new ConcurrentHashMap<>();

    private IconUtils() {
    }

    public static Icon load(String resourceKey, int size) {
        try {
            return CACHE.computeIfAbsent(resourceKey + "@" + size, key -> scale(UIRES.get(resourceKey), size));
        } catch (RuntimeException ex) {
            PhotonLog.warn("Could not load Photon icon '" + resourceKey + "': " + ex.getMessage());
            return null;
        }
    }

    private static Icon scale(Icon icon, int size) {
        return icon instanceof ImageIcon image
                ? new ImageIcon(image.getImage().getScaledInstance(size, size, Image.SCALE_SMOOTH))
                : icon;
    }
}
