package net.renan.photonplugin.ui.workspace.util;

import net.renan.photonplugin.io.FailureReason;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.UiUtils;
import net.renan.photonplugin.ui.workspace.theme.PhotonTheme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Objects;
import java.util.function.Function;


public final class DialogUtils {
    private DialogUtils() {
    }

    // Builds, sizes, centers and shows the dialog; the order (pack, screen limit, position, resize) matters.
    public static void present(JDialog dialog, Component relativeTo, Container content, JButton defaultButton,
                               boolean resizable) {
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(defaultButton);
        dialog.pack();
        clampToScreen(dialog, 0.9, 0.85);
        dialog.setLocationRelativeTo(relativeTo);
        if (!resizable) {
            dialog.setResizable(false);
        }
        dialog.setVisible(true);
    }

    public static void closeWhenIdle(JDialog dialog) {
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        Runnable close = () -> {
            if (!SwingWorkers.isBusy(dialog)) {
                dialog.dispose();
            }
        };
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close.run();
            }
        });
        bindShortcut(dialog.getRootPane(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), close);
    }

    public static boolean reuse(JFrame owner, String key) {
        if (owner.getRootPane().getClientProperty(key) instanceof JDialog open && open.isDisplayable()) {
            open.toFront();
            return true;
        }
        return false;
    }

    public static void track(JFrame owner, String key, JDialog dialog) {
        JRootPane root = owner.getRootPane();
        root.putClientProperty(key, dialog);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (root.getClientProperty(key) == dialog) {
                    root.putClientProperty(key, null);
                }
            }
        });
    }

    public static void bindShortcut(JComponent root, KeyStroke keyStroke, Runnable action) {
        String key = "photon.shortcut." + keyStroke;
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(keyStroke, key);
        root.getActionMap().put(key, UiUtils.action(action));
    }

    public static void clampToScreen(Window window, double maxWidthFraction, double maxHeightFraction) {
        GraphicsConfiguration config = Objects.requireNonNullElseGet(window.getGraphicsConfiguration(),
                () -> GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                        .getDefaultConfiguration());
        Rectangle screen = config.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(config);
        int maxWidth = (int) ((screen.width - insets.left - insets.right) * maxWidthFraction);
        int maxHeight = (int) ((screen.height - insets.top - insets.bottom) * maxHeightFraction);

        Dimension size = window.getSize();
        Dimension clamped = new Dimension(Math.min(size.width, Math.max(maxWidth, 1)),
                Math.min(size.height, Math.max(maxHeight, 1)));
        if (!clamped.equals(size)) {
            window.setSize(clamped);
        }
    }

    public static Box bottomButtonRow(JButton... buttons) {
        Box row = Box.createHorizontalBox();
        row.add(Box.createHorizontalGlue());
        for (int i = 0; i < buttons.length; i++) {
            if (i > 0) {
                row.add(Box.createHorizontalStrut(8));
            }
            row.add(buttons[i]);
        }
        return row;
    }

    public static JPanel withButtons(JComponent body, JButton... buttons) {
        Box bottom = bottomButtonRow(buttons);
        bottom.setBorder(BorderFactory.createEmptyBorder(0, 16, 14, 16));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(body, BorderLayout.CENTER);
        panel.add(bottom, BorderLayout.SOUTH);
        return panel;
    }

    public static JPanel withCaption(JButton button, String caption) {
        JPanel wrapper = new JPanel();
        wrapper.setLayout(new BoxLayout(wrapper, BoxLayout.Y_AXIS));
        wrapper.setOpaque(false);

        button.setAlignmentX(Component.LEFT_ALIGNMENT);
        button.setHorizontalAlignment(SwingConstants.LEFT);

        JLabel label = new JLabel(caption);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.setForeground(PhotonTheme.mutedForeground());
        label.setFont(label.getFont().deriveFont(Font.PLAIN, Math.max(10f, label.getFont().getSize() - 2f)));
        label.setBorder(BorderFactory.createEmptyBorder(3, 16, 0, 0)); // 16 = the button's text inset

        wrapper.add(button);
        wrapper.add(label);
        return wrapper;
    }

    public static JLabel mutedCaption() {
        JLabel label = new JLabel();
        label.setForeground(PhotonTheme.mutedForeground());
        label.setFont(label.getFont().deriveFont(Math.max(10f, label.getFont().getSize() - 1f)));
        return label;
    }

    public static void openFolder(JDialog owner, File folder, String title,
                                  Function<String, String> failureMessage) {
        SwingWorkers.run(owner, () -> {
            Files.createDirectories(folder.toPath());
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                throw new IOException(folder.getAbsolutePath());
            }
            Desktop.getDesktop().open(folder);
            return null;
        }, ignored -> {
        }, ex -> fail(owner, title, failureMessage, "Failed to open folder " + folder + ".", ex));
    }

    public static void fail(Component parent, String title, Function<String, String> failureMessage,
                            String logMessage, Exception ex) {
        PhotonLog.error(logMessage, ex);
        JOptionPane.showMessageDialog(parent, failureMessage.apply(FailureReason.of(ex)), title, JOptionPane.ERROR_MESSAGE);
    }
}
