package net.renan.photonplugin.ui.browser.grid;

import net.renan.photonplugin.ui.browser.naming.FileNameParts;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.function.Function;

public final class FileCard extends ItemCard {
    private static final int ICON_SIZE = 64;
    private final Function<File, Icon> iconProvider;
    private final String name;
    private Icon icon;
    private boolean iconResolved;

    public FileCard(File file, Function<File, Icon> iconProvider) {
        super(file, ICON_SIZE);
        this.iconProvider = iconProvider;
        this.name = FileNameParts.of(file).baseName();
    }

    @Override
    protected void paintContent(Graphics2D g2, int w, int h, Component host) {
        if (!iconResolved) {
            iconResolved = true;
            icon = iconProvider != null ? iconProvider.apply(file) : null;
        }
        paintIconAndLabel(g2, w, host, icon, name, Font.PLAIN);
    }
}