package net.renan.photonplugin.ui.browser.grid;

import javax.swing.*;
import java.awt.*;
import java.io.File;

public final class FolderCard extends ItemCard {
    private static final int FOLDER_ICON_SIZE = 64;
    private final Icon icon = new FolderIcon(FOLDER_ICON_SIZE);
    private final String name;

    public FolderCard(File dir, String name) {
        super(dir, FOLDER_ICON_SIZE);
        this.name = name;
    }

    @Override
    protected void paintContent(Graphics2D g2, int w, int h, Component host) {
        paintIconAndLabel(g2, w, host, icon, name, Font.BOLD);
    }
}