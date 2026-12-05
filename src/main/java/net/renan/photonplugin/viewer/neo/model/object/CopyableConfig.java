package net.renan.photonplugin.viewer.neo.model.object;

// Mutable configuration bag: copy() is a shallow field-by-field clone, so a new field is never forgotten.
public abstract class CopyableConfig<T extends CopyableConfig<T>> implements Cloneable {
    @SuppressWarnings("unchecked")
    public final T copy() {
        try {
            return (T) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }
}
