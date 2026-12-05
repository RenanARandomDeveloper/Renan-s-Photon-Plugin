package net.renan.photonplugin.ui.workspace.dialogs;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.PhotonMetadata;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.workspace.theme.PhotonTheme;
import net.renan.photonplugin.ui.workspace.util.DialogUtils;
import net.renan.photonplugin.ui.workspace.util.IconUtils;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.NEUTRAL;
import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.PRIMARY;

public final class AboutDialog {
    private static final String TITLE = "Renan's Photon Plugin";
    private static final String AUTHOR = "Renan";

    private AboutDialog() {
    }

    public static void show(MCreator mcreator, String... apiLines) {
        JDialog dialog = new JDialog(mcreator, L10N.t("plugin.photon.workspacemenu.about.title"), true);
        DialogUtils.closeWhenIdle(dialog);

        String version = L10N.t("plugin.photon.workspacemenu.about.plugin_version", PhotonMetadata.getPluginVersion());
        String author = L10N.t("plugin.photon.workspacemenu.about.author", AUTHOR);
        Icon icon = IconUtils.load("64px_photon.photonplugin", 64);
        if (icon instanceof ImageIcon image) {
            dialog.setIconImage(image.getImage());
        }

        String info = Stream.concat(Stream.of(TITLE, version, author), Stream.of(apiLines))
                .collect(Collectors.joining("\n"));
        JButton copy = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.about.copy_info"), PRIMARY);
        copy.addActionListener(e -> copyToClipboard(copy, info));
        JButton close = PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.close"), NEUTRAL, dialog::dispose);

        DialogUtils.present(dialog, mcreator, content(icon, version, author, apiLines, copy, close), close, false);
    }

    static JPanel content(Icon icon, String version, String author, String[] apiLines, JButton copy,
                          JButton close) {
        JSeparator separator = new JSeparator();
        separator.setAlignmentX(Component.LEFT_ALIGNMENT);
        separator.setForeground(PhotonTheme.cardBorder());

        Color muted = PhotonTheme.mutedForeground();
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(label(TITLE, PhotonTheme.badgeForeground(), Font.BOLD, 18f));
        text.add(Box.createVerticalStrut(6));
        text.add(label(version, muted, Font.PLAIN, 12f));
        text.add(label(author, muted, Font.PLAIN, 12f));
        text.add(Box.createVerticalStrut(10));
        text.add(separator);
        text.add(Box.createVerticalStrut(10));
        for (String line : apiLines) {
            text.add(label(line, PhotonTheme.textForeground(), Font.PLAIN, 12f));
        }

        JPanel content = new JPanel(new BorderLayout(16, 16));
        content.setBorder(BorderFactory.createEmptyBorder(20, 20, 16, 20));
        JLabel iconLabel = new JLabel(icon);
        iconLabel.setVerticalAlignment(SwingConstants.TOP);
        content.add(iconLabel, BorderLayout.WEST);
        content.add(text, BorderLayout.CENTER);

        Box bottom = DialogUtils.bottomButtonRow(copy, close);
        bottom.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        content.add(bottom, BorderLayout.SOUTH);
        return content;
    }

    private static JLabel label(String text, Color color, int style, float size) {
        JLabel label = new JLabel(text);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.setForeground(color);
        label.setFont(label.getFont().deriveFont(style, size));
        return label;
    }

    private static void copyToClipboard(JButton button, String text) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        } catch (
                IllegalStateException ex) { // clipboard is busy with another process (common on Windows) or unavailable
            PhotonLog.warn("Could not copy to the clipboard: " + ex.getMessage());
            return;
        }

        String originalText = button.getText();
        button.setText(L10N.t("plugin.photon.workspacemenu.about.copied"));
        button.setEnabled(false);
        Timer revertTimer = new Timer(1200, e -> {
            button.setText(originalText);
            button.setEnabled(true);
        });
        revertTimer.setRepeats(false);
        revertTimer.start();
    }
}
