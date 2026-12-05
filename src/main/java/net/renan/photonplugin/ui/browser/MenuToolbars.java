package net.renan.photonplugin.ui.browser;

import net.mcreator.ui.component.TransparentToolBar;
import net.mcreator.ui.component.util.ComponentUtils;
import net.mcreator.ui.init.L10N;
import net.mcreator.ui.init.UIRES;
import net.renan.photonplugin.io.PhotonWatchService;
import net.renan.photonplugin.ui.browser.component.FlatButton;
import net.renan.photonplugin.ui.browser.component.MenuTheme;
import net.renan.photonplugin.ui.browser.watch.DirectoryWatcher;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.function.Supplier;

public final class MenuToolbars {

    private MenuToolbars() {
    }

    public static TransparentToolBar createToolBar() {
        TransparentToolBar toolBar = new TransparentToolBar();
        toolBar.setOpaque(false);
        toolBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, MenuTheme.foregroundColor(26)),
                BorderFactory.createEmptyBorder(4, 6, 5, 6)));
        return toolBar;
    }

    public static JPanel assemblePanel(BrowserPanel browser, Supplier<File> watchDirGetter, Component... toolbarItems) {
        return assemblePanel(browser, browser, watchDirGetter, null, toolbarItems);
    }

    public static JPanel assemblePanel(Component center, BrowserPanel browser, Supplier<File> watchDirGetter,
                                       PhotonWatchService.ChangeListener extraListener, Component... toolbarItems) {
        JPanel panel = new JPanel(new BorderLayout(0, 0));
        panel.setOpaque(false);
        TransparentToolBar toolBar = createToolBar();
        for (Component item : toolbarItems) toolBar.add(item);
        panel.add(toolBar, BorderLayout.NORTH);
        panel.add(center, BorderLayout.CENTER);
        DirectoryWatcher.attachDirectoryWatcher(panel, browser, watchDirGetter, extraListener);
        return panel;
    }

    public static JButton actionButton(String textKey, String iconKey, Runnable action) {
        JButton button = createToolbarButton(L10N.t(textKey), iconKey);
        button.addActionListener(e -> action.run());
        return button;
    }

    public static JButton createToolbarButton(String text, String iconKey) {
        JButton button = new FlatButton(text);
        if (iconKey != null) {
            try {
                button.setIcon(UIRES.get(iconKey));
            } catch (Exception ignored) {
            }
        }
        button.setForeground(MenuTheme.foregroundColor());
        button.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
        ComponentUtils.deriveFont(button, 12.0F);
        return button;
    }
}
