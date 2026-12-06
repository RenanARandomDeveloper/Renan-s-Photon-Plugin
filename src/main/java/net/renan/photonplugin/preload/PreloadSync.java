package net.renan.photonplugin.preload;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.io.PhotonWatchService;
import net.renan.photonplugin.io.PhotonWatchService.ChangeKind;
import net.renan.photonplugin.preferences.PhotonSettings;

import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

// Keeps the generated PhotonFxPreload class in step with the preload settings and the FX files of the workspace.
// Every write of the class goes through LOCK.
public final class PreloadSync {
    private static final Object LOCK = new Object();
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("Photon-PreloadSync").daemon().factory());
    // Menu events come in bursts (imports, batch renames): wait for them to settle.
    private static final Debounce SYNC = new Debounce(1000);
    // The generated class was rewritten by MCreator: put the list back before the build reads the file.
    private static final Debounce REPAIR = new Debounce(200);
    private static final Map<File, Watch> WATCHERS = new ConcurrentHashMap<>();

    private PreloadSync() {
    }

    public static void watch(MCreator mcreator) {
        if (!PreloadCatalog.supported(mcreator)) {
            return;
        }
        File workspace = mcreator.getWorkspaceFolder().getAbsoluteFile();
        WATCHERS.compute(workspace, (key, existing) -> {
            if (existing != null && existing.mcreator() == mcreator) {
                return existing;
            }
            if (existing != null) {
                existing.service().stop();
                existing.mcreator().removeWindowListener(existing.closing());
            }
            Path target = PreloadClassWriter.target(mcreator).toAbsolutePath().normalize();
            PhotonWatchService service = new PhotonWatchService();
            try {
                service.start(List.of(target.getParent()), path -> path.getFileName().toString().endsWith(".tmp"),
                        (dir, changed, kind) -> {
                            if (kind == ChangeKind.OVERFLOW
                                    || (kind != ChangeKind.DELETE && changed.getFileName().equals(target.getFileName()))) {
                                repair(mcreator);
                            }
                        });
            } catch (RuntimeException e) {
                PhotonLog.error("Could not watch the FX preload class", e);
                return null;
            }
            WindowListener closing = new WindowAdapter() {
                @Override
                public void windowClosed(WindowEvent event) {
                    unwatch(mcreator);
                }
            };
            mcreator.addWindowListener(closing);
            repair(mcreator);
            return new Watch(mcreator, service, closing);
        });
    }

    public static void unwatch(MCreator mcreator) {
        File workspace = mcreator.getWorkspaceFolder().getAbsoluteFile();
        WATCHERS.computeIfPresent(workspace, (key, watch) -> {
            if (watch.mcreator() != mcreator) {
                return watch;
            }
            watch.service().stop();
            mcreator.removeWindowListener(watch.closing());
            SYNC.cancel(workspace);
            REPAIR.cancel(workspace);
            return null;
        });
    }

    // Debounced: drops the entries whose file is gone, then rewrites the class
    public static void request(MCreator mcreator) {
        if (PreloadCatalog.supported(mcreator)) {
            SYNC.schedule(mcreator.getWorkspaceFolder().getAbsoluteFile(), "Failed to synchronize the FX preload",
                    () -> apply(mcreator));
        }
    }

    public static void renamed(MCreator mcreator, File from, File to) {
        update(mcreator, names -> names.stream().map(name -> name.equals(from.getName()) ? to.getName() : name).toList());
    }

    public static void removed(MCreator mcreator, List<File> files) {
        Set<String> gone = files.stream().map(File::getName).collect(Collectors.toSet());
        update(mcreator, names -> names.stream().filter(name -> !gone.contains(name)).toList());
    }

    private static void repair(MCreator mcreator) {
        if (PreloadCatalog.supported(mcreator)) {
            REPAIR.schedule(mcreator.getWorkspaceFolder().getAbsoluteFile(), "Failed to verify the FX preload class",
                    () -> {
                        synchronized (LOCK) {
                            PreloadClassWriter.write(mcreator, PhotonSettings.current(mcreator.getWorkspaceFolder()));
                        }
                    });
        }
    }

    private static void apply(MCreator mcreator) throws IOException {
        File workspace = mcreator.getWorkspaceFolder();
        synchronized (LOCK) {
            PreloadClassWriter.write(mcreator, PhotonSettings.update(workspace,
                    settings -> settings.withPreloadFiles(PreloadCatalog.retainPresent(workspace, settings.preloadFiles()))));
        }
    }

    // The class write is idempotent, so it always runs after the settings update
    private static void update(MCreator mcreator, UnaryOperator<List<String>> change) {
        if (!PreloadCatalog.supported(mcreator)) {
            return;
        }
        File workspace = mcreator.getWorkspaceFolder();
        try {
            synchronized (LOCK) {
                PreloadClassWriter.write(mcreator, PhotonSettings.update(workspace,
                        settings -> settings.withPreloadFiles(change.apply(settings.preloadFiles()))));
            }
        } catch (IOException | RuntimeException e) {
            PhotonLog.error("Failed to update the FX preload list", e);
        }
    }

    @FunctionalInterface
    private interface Task {
        void run() throws IOException;
    }

    private record Watch(MCreator mcreator, PhotonWatchService service, WindowListener closing) {
    }

    // One pending task per workspace: scheduling again replaces it, and a finished task removes only itself.
    private record Debounce(long millis, Map<File, ScheduledFuture<?>> pending) {
        Debounce(long millis) {
            this(millis, new ConcurrentHashMap<>());
        }

        void schedule(File workspace, String failure, Task task) {
            pending.compute(workspace, (key, previous) -> {
                if (previous != null) {
                    previous.cancel(false);
                }
                var self = new ScheduledFuture<?>[1];
                self[0] = TIMER.schedule(() -> {
                    pending.remove(key, self[0]);
                    try {
                        task.run();
                    } catch (IOException | RuntimeException | LinkageError e) {
                        PhotonLog.error(failure, e);
                    }
                }, millis, TimeUnit.MILLISECONDS);
                return self[0];
            });
        }

        void cancel(File workspace) {
            var future = pending.remove(workspace);
            if (future != null) {
                future.cancel(false);
            }
        }
    }
}
