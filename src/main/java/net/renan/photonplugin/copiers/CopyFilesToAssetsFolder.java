package net.renan.photonplugin.copiers;

import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

public final class CopyFilesToAssetsFolder {

    private static final Map<String, Running> ACTIVE = new HashMap<>();

    private CopyFilesToAssetsFolder() {
    }

    // Restarts the sync for a workspace: stops the previous one (if any) and starts one AssetSyncer per mapping.
    static synchronized void start(File workspaceRoot, List<Mapping> mappings) {
        if (workspaceRoot == null) {
            PhotonLog.error("Cannot start CopyFilesToAssetsFolder: workspaceRoot is null.");
            return;
        }
        stop(workspaceRoot);
        var syncers = new ArrayList<AssetSyncer>(mappings.size());
        try {
            for (var mapping : mappings) {
                syncers.add(new AssetSyncer(workspaceRoot, mapping)); // added before start(), so if start() fails the close() below still covers this syncer
                syncers.getLast().start();
            }
        } catch (RuntimeException | Error e) {
            syncers.forEach(AssetSyncer::close); // so nothing keeps running outside of ACTIVE
            throw e;
        }
        ACTIVE.put(workspaceKey(workspaceRoot), new Running(mappings, syncers));
    }

    static synchronized void stop(File workspaceRoot) {
        if (workspaceRoot != null && ACTIVE.remove(workspaceKey(workspaceRoot)) instanceof Running running)
            running.syncers().forEach(AssetSyncer::close);
    }

    public static synchronized Pause pause(File workspaceRoot) {
        var key = workspaceKey(workspaceRoot);
        if (!(ACTIVE.get(key) instanceof Running(var mappings, var syncers)) || syncers.isEmpty()) return () -> {
        };
        syncers.forEach(AssetSyncer::close);
        var paused = new Running(mappings, List.of());
        ACTIVE.put(key, paused);
        return () -> resume(workspaceRoot, key, paused);
    }

    private static synchronized void resume(File workspaceRoot, String key, Running paused) {
        if (ACTIVE.get(key) != paused) return;
        try {
            start(workspaceRoot, paused.mappings());
        } catch (RuntimeException e) {
            PhotonLog.error("Could not resume the asset sync after a pause.", e);
        }
    }

    // Uses the canonical path so links or ".." pointing to the same workspace don't start two syncs.
    private static String workspaceKey(File workspaceRoot) {
        try {
            return workspaceRoot.getCanonicalPath();
        } catch (IOException e) {
            return workspaceRoot.getAbsolutePath();
        }
    }

    @FunctionalInterface
    public interface Pause extends AutoCloseable {
        @Override
        void close();
    }

    private record Running(List<Mapping> mappings, List<AssetSyncer> syncers) {
    }

    // "source" and "target" are relative to the workspace. "excluded" holds file/folder names to ignore (case-insensitive).
    record Mapping(String source, String target, Set<String> excluded) {
        static final String RESOURCES = "src/main/resources";
        private static final Set<String> OS_JUNK = Set.of(".ds_store", "thumbs.db", "desktop.ini");
        private static final String OWN_TEMPORARY_PREFIX = ".photon_";

        Mapping {
            excluded = excluded.stream().map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        }

        boolean excludes(Path path) {
            var name = path.getFileName() instanceof Path fileName ? fileName.toString().toLowerCase(Locale.ROOT) : "";
            return excluded.contains(name) || OS_JUNK.contains(name) || name.startsWith(OWN_TEMPORARY_PREFIX);
        }
    }
}