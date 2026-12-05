package net.renan.photonplugin.viewer.common.render.asset;

public interface AssetSource {
    byte[] entry(String path);
}
