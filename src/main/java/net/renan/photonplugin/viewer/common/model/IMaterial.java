package net.renan.photonplugin.viewer.common.model;

public sealed interface IMaterial permits TextureMaterial, UnsupportedMaterial, LibraryMaterialRef, KilaMaterial {
}
