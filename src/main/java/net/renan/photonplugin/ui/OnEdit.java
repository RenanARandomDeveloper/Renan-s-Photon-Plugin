package net.renan.photonplugin.ui;

import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

// A DocumentListener that reacts the same way to any edit: doc.addDocumentListener((OnEdit) this::refresh).
@FunctionalInterface
public interface OnEdit extends DocumentListener {

    void edited();

    @Override
    default void insertUpdate(DocumentEvent e) {
        edited();
    }

    @Override
    default void removeUpdate(DocumentEvent e) {
        edited();
    }

    @Override
    default void changedUpdate(DocumentEvent e) {
        edited();
    }
}
