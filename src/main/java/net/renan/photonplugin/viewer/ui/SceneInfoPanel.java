package net.renan.photonplugin.viewer.ui;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.viewer.common.sim.PreviewSimulation;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

// The viewer's info and playback panel: restart, play / pause and stop, the playback time and seed fields, and readouts
// (CPU, frame and GPU time, FPS, particles). The readouts are refreshed every 200 ms and not on every frame. The panel
// can be collapsed, and its header has the restore-size and fullscreen buttons.
@SuppressWarnings("serial")
final class SceneInfoPanel extends JPanel {
    private static final long READOUT_PERIOD_NANOS = 200_000_000L;
    private static final Color LABEL_COLOR = new Color(0xa8adb5);
    private static final Color VALUE_COLOR = new Color(0xd8dce2);
    private static final Icon RESTORE_ICON = PreviewIcons.restore(VALUE_COLOR);
    private static final Icon FULLSCREEN_ICON = PreviewIcons.fullscreen(VALUE_COLOR);
    private static final Icon EXIT_FULLSCREEN_ICON = PreviewIcons.exitFullscreen(VALUE_COLOR);

    private final Consumer<Float> onSeek;
    private final LongConsumer onReseed;
    private final JButton playPauseButton = new JButton();
    private final JButton restartButton = new JButton(L10N.t("plugin.photon.resourcemenu.fx.viewer.restart"));
    private final JButton stopButton = new JButton(L10N.t("plugin.photon.resourcemenu.fx.viewer.stop"));
    private final JButton randomSeedButton = new JButton(L10N.t("plugin.photon.resourcemenu.fx.viewer.random_seed"));
    private final JButton toggleButton = new JButton();
    private Runnable onRestoreSize;
    private Runnable onToggleFullscreen;
    private final JButton restoreSizeButton = headerButton(RESTORE_ICON, () -> onRestoreSize);
    private final JButton fullscreenButton = headerButton(FULLSCREEN_ICON, () -> onToggleFullscreen);
    private final JTextField playbackTimeField = new JTextField(6);
    private final JTextField seedField = new JTextField(8);
    private final JLabel cpuTimeLabel = readout();
    private final JLabel frameTimeLabel = readout();
    private final JLabel gpuTimeTitle = labelOf(L10N.t("plugin.photon.resourcemenu.fx.viewer.gpu_time"));
    private final JLabel gpuTimeLabel = readout();
    private final JLabel fpsLabel = readout();
    private final JLabel particlesLabel = readout();
    private final JPanel body = transparent(new GridBagLayout());
    private boolean expanded = true;
    private boolean transportEnabled;
    private long lastKnownSeed;
    private long nextReadoutNanos;
    private String shownPlaybackTime = "";

    SceneInfoPanel(Runnable onRestart, Runnable onTogglePlayPause, Runnable onStop, Consumer<Float> onSeek,
                   LongConsumer onReseed) {
        super(new BorderLayout());
        this.onSeek = onSeek;
        this.onReseed = onReseed;
        setOpaque(true);
        setBackground(new Color(0x23262c));

        JLabel title = new JLabel(L10N.t("plugin.photon.resourcemenu.fx.viewer.scene_info_title"));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        title.setForeground(VALUE_COLOR);

        toggleButton.setFocusable(false);
        toggleButton.setMargin(new Insets(0, 8, 0, 8));
        toggleButton.addActionListener(e -> setExpanded(!expanded));
        updateToggleLabel();
        restoreSizeButton.setToolTipText(L10N.t("plugin.photon.resourcemenu.fx.viewer.restore_size"));
        setFullscreen(false);

        JPanel headerActions = transparent(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        headerActions.add(restoreSizeButton);
        headerActions.add(fullscreenButton);
        headerActions.add(toggleButton);
        JPanel header = transparent(new BorderLayout(6, 0));
        header.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        header.add(title, BorderLayout.CENTER);
        header.add(headerActions, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);

        JPanel buttons = transparent(new FlowLayout(FlowLayout.LEFT, 4, 0));
        restartButton.addActionListener(e -> onRestart.run());
        playPauseButton.addActionListener(e -> onTogglePlayPause.run());
        stopButton.addActionListener(e -> onStop.run());
        showPlay(true);
        buttons.add(restartButton);
        buttons.add(playPauseButton);
        buttons.add(stopButton);
        body.add(buttons, cell(0, 0, 3, 0));
        addFieldRow(1, L10N.t("plugin.photon.resourcemenu.fx.viewer.playback_time"), playbackTimeField, null);
        addFieldRow(2, L10N.t("plugin.photon.resourcemenu.fx.viewer.seed"), seedField, randomSeedButton);
        addReadoutRow(3, L10N.t("plugin.photon.resourcemenu.fx.viewer.cpu_time"), cpuTimeLabel);
        addReadoutRow(4, L10N.t("plugin.photon.resourcemenu.fx.viewer.frame_time"), frameTimeLabel);
        body.add(gpuTimeTitle, cell(0, 5, 1, 0));
        body.add(gpuTimeLabel, cell(1, 5, 2, 0));
        gpuTimeTitle.setVisible(false);
        gpuTimeLabel.setVisible(false);
        addReadoutRow(6, L10N.t("plugin.photon.resourcemenu.fx.viewer.fps"), fpsLabel);
        addReadoutRow(7, L10N.t("plugin.photon.resourcemenu.fx.viewer.particles"), particlesLabel);

        installCommitHandler(playbackTimeField, this::commitPlaybackTime);
        installCommitHandler(seedField, this::commitSeed);
        randomSeedButton.addActionListener(e -> {
            if (transportEnabled) {
                applySeed(ThreadLocalRandom.current().nextLong());
            }
        });

        setTransportEnabled(false);
        reset();
    }

    private static JPanel transparent(LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        return panel;
    }

    private static JLabel readout() {
        JLabel label = new JLabel("-");
        label.setForeground(VALUE_COLOR);
        return label;
    }

    private static JButton headerButton(Icon icon, Supplier<Runnable> action) {
        JButton button = new JButton(icon);
        button.setFocusable(false);
        button.setMargin(new Insets(2, 5, 2, 5));
        button.setVisible(false);
        button.addActionListener(e -> {
            Runnable target = action.get();
            if (target != null) {
                target.run();
            }
        });
        return button;
    }

    private static GridBagConstraints cell(int x, int y, int width, double weightx) {
        return new GridBagConstraints(x, y, width, 1, weightx, 0, GridBagConstraints.CENTER,
                GridBagConstraints.HORIZONTAL, new Insets(2, 6, 2, 6), 0, 0);
    }

    private static JLabel labelOf(String text) {
        JLabel label = new JLabel(text);
        label.setForeground(LABEL_COLOR);
        return label;
    }

    private static void setIfChanged(JTextField field, String text) {
        if (!text.equals(field.getText())) {
            field.setText(text);
        }
    }

    private static String formatTicks(float ticks) {
        return String.format(Locale.ROOT, "%.0f", ticks);
    }

    private static void installCommitHandler(JTextField field, Consumer<Boolean> commit) {
        field.addActionListener(e -> commit.accept(true));
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                commit.accept(false);
            }
        });
    }

    void setRestoreSizeAction(Runnable action) {
        onRestoreSize = action;
        restoreSizeButton.setVisible(action != null);
    }

    void setFullscreenAction(Runnable action) {
        onToggleFullscreen = action;
        fullscreenButton.setVisible(action != null);
    }

    void setFullscreen(boolean value) {
        restoreSizeButton.setEnabled(!value);
        fullscreenButton.setIcon(value ? EXIT_FULLSCREEN_ICON : FULLSCREEN_ICON);
        fullscreenButton.setToolTipText(value
                ? L10N.t("plugin.photon.resourcemenu.fx.viewer.exit_fullscreen")
                : L10N.t("plugin.photon.resourcemenu.fx.viewer.fullscreen"));
    }

    private void setExpanded(boolean value) {
        expanded = value;
        body.setVisible(value);
        updateToggleLabel();
        revalidate();
        repaint();
    }

    private void updateToggleLabel() {
        toggleButton.setText(expanded
                ? L10N.t("plugin.photon.resourcemenu.fx.viewer.scene_info_hide")
                : L10N.t("plugin.photon.resourcemenu.fx.viewer.scene_info_show"));
    }

    void showPlay(boolean play) {
        playPauseButton.setText(play
                ? L10N.t("plugin.photon.resourcemenu.fx.viewer.play")
                : L10N.t("plugin.photon.resourcemenu.fx.viewer.pause"));
    }

    void setTransportEnabled(boolean enabled) {
        transportEnabled = enabled;
        for (JComponent control : List.of(playPauseButton, restartButton, stopButton, playbackTimeField, seedField, randomSeedButton)) {
            control.setEnabled(enabled);
        }
    }

    void reset() {
        playbackTimeField.setText("");
        shownPlaybackTime = "";
        seedField.setText("");
        lastKnownSeed = 0L;
        nextReadoutNanos = System.nanoTime();
        for (JLabel readout : List.of(cpuTimeLabel, frameTimeLabel, gpuTimeLabel, fpsLabel, particlesLabel)) {
            readout.setText("-");
        }
    }

    // gpuTimeMicros: the current surface's (its gpuTimeMicros()); the row only appears on a GPU surface.
    void update(RenderLoop.Snapshot snapshot, long gpuTimeMicros, boolean approximate) {
        lastKnownSeed = snapshot.seed();
        long now = System.nanoTime();
        if (snapshot.paused() || now - nextReadoutNanos >= 0) {
            nextReadoutNanos = now + READOUT_PERIOD_NANOS;
            showReadouts(snapshot, gpuTimeMicros, approximate);
        }
    }

    private void showReadouts(RenderLoop.Snapshot snapshot, long gpuTimeMicros, boolean approximate) {
        if (!playbackTimeField.isFocusOwner()) {
            shownPlaybackTime = formatTicks(snapshot.playbackTime());
            setIfChanged(playbackTimeField, shownPlaybackTime);
        }
        if (!seedField.isFocusOwner()) {
            setIfChanged(seedField, Long.toString(snapshot.seed()));
        }
        cpuTimeLabel.setText(snapshot.cpuTimeMicros() + " us");
        frameTimeLabel.setText(snapshot.renderTimeMicros() + " us");
        showGpuTime(gpuTimeMicros, approximate);
        fpsLabel.setText(String.format(Locale.ROOT, "%.0f fps", snapshot.fps()));
        particlesLabel.setText(Integer.toString(snapshot.particleCount()));
    }

    private void showGpuTime(long micros, boolean approximate) {
        boolean shown = micros != PreviewSurface.GPU_NONE;
        gpuTimeTitle.setVisible(shown);
        gpuTimeLabel.setVisible(shown);
        if (micros >= 0) {
            gpuTimeLabel.setText((approximate ? "~" : "") + micros + " us");
        } else {
            gpuTimeLabel.setText(micros == PreviewSurface.GPU_UNAVAILABLE
                    ? L10N.t("plugin.photon.resourcemenu.fx.viewer.gpu_unavailable") : "-");
        }
    }

    private void addFieldRow(int row, String label, JTextField field, JButton trailingButton) {
        body.add(labelOf(label), cell(0, row, 1, 0));
        body.add(field, cell(1, row, 1, 1));
        if (trailingButton != null) {
            body.add(trailingButton, cell(2, row, 1, 0));
        }
    }

    private void addReadoutRow(int row, String label, JLabel valueLabel) {
        body.add(labelOf(label), cell(0, row, 1, 0));
        body.add(valueLabel, cell(1, row, 2, 0));
    }

    private void commitPlaybackTime(boolean explicit) {
        String text = playbackTimeField.getText().trim();
        if (!transportEnabled || !explicit && text.equals(shownPlaybackTime)) {
            return;
        }
        float typed;
        try {
            typed = Float.parseFloat(text);
        } catch (NumberFormatException e) {
            typed = Float.NaN;
        }
        if (Float.isNaN(typed)) {
            playbackTimeField.setText(shownPlaybackTime);
            return;
        }
        float target = PreviewSimulation.clampSeek(typed);
        onSeek.accept(target);
        shownPlaybackTime = formatTicks(target);
        playbackTimeField.setText(shownPlaybackTime);
    }

    private void commitSeed(boolean explicit) {
        if (!transportEnabled) {
            return;
        }
        try {
            long seed = Long.parseLong(seedField.getText().trim());
            if (explicit || seed != lastKnownSeed) {
                applySeed(seed);
            }
        } catch (NumberFormatException ignored) {
            seedField.setText(Long.toString(lastKnownSeed));
        }
    }

    private void applySeed(long seed) {
        onReseed.accept(seed);
        lastKnownSeed = seed;
        seedField.setText(Long.toString(seed));
    }
}
