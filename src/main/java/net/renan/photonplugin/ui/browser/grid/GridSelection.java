package net.renan.photonplugin.ui.browser.grid;

import net.renan.photonplugin.ui.UiUtils;
import net.renan.photonplugin.ui.browser.BrowserPanel;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class GridSelection {

    private static final int BULK_REPAINT_THRESHOLD = 24;

    private final BrowserPanel owner;
    private final List<ItemCard> changed = new ArrayList<>();
    private final Rectangle scratch = new Rectangle();

    public GridSelection(BrowserPanel owner) {
        this.owner = owner;
    }

    public void installKeyBindings() {
        bind(KeyEvent.VK_LEFT, 0, "photon.navLeft", () -> move(-1, 0));
        bind(KeyEvent.VK_RIGHT, 0, "photon.navRight", () -> move(1, 0));
        bind(KeyEvent.VK_UP, 0, "photon.navUp", () -> move(0, -1));
        bind(KeyEvent.VK_DOWN, 0, "photon.navDown", () -> move(0, 1));
        bind(KeyEvent.VK_A, UiUtils.shortcutMask(), "photon.selectAll", this::selectAll);
        bind(KeyEvent.VK_ESCAPE, 0, "photon.clearSelection", owner::clearSelection);
        bind(KeyEvent.VK_ENTER, 0, "photon.openSelected", this::openSelectedFolder);
    }

    public void move(int dCol, int dRow) {
        List<ItemCard> cards = owner.allCards;
        if (cards.isEmpty()) return;
        ItemCard anchor = owner.lastSelected;
        if (!owner.isCurrent(anchor)) {
            selectExclusive(cards.get(0));
            return;
        }
        ItemCard target = (dRow != 0) ? adjacentByRow(anchor, dRow) : adjacentByFlow(anchor, dCol);
        if (target != null) selectExclusive(target);
    }

    public void click(ItemCard card, MouseEvent e) {
        boolean additive = e.isControlDown() || e.isMetaDown();
        if (e.isShiftDown() && owner.lastSelected != null) {
            selectRange(owner.lastSelected, card, additive);
        } else if (additive) {
            if (setFor(card).remove(card.getFile())) {
                mark(card, false);
            } else {
                select(card);
            }
            owner.lastSelected = card;
        } else {
            deselectAll();
            select(card);
            owner.lastSelected = card;
        }
        flushRepaints();
        owner.grid.requestFocusInWindow();
        owner.fireSelectionChanged();
    }

    void selectAll() {
        List<ItemCard> cards = owner.allCards;
        if (cards.isEmpty()) return;
        clearSelectedSets();
        cards.forEach(this::select);
        owner.lastSelected = cards.get(cards.size() - 1);
        flushRepaints();
        owner.fireSelectionChanged();
    }

    public void clearQuietly() {
        deselectAll();
        flushRepaints();
    }

    public void applyBand(Rectangle bandInGrid, boolean additive) {
        List<ItemCard> cards = owner.allCards;
        for (int i = 0; i < cards.size(); i++) {
            ItemCard card = cards.get(i);
            boolean hit = bandInGrid.intersects(owner.grid.boundsOf(i, scratch));
            if (card.selected == hit || (additive && !hit)) continue;
            mark(card, hit);
            if (hit) setFor(card).add(card.getFile());
            else setFor(card).remove(card.getFile());
        }
        owner.lastSelected = null;
        flushRepaints();
    }

    private void bind(int keyCode, int modifiers, String id, Runnable action) {
        owner.grid.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(keyCode, modifiers), id);
        owner.grid.getActionMap().put(id, UiUtils.action(action));
    }

    private void openSelectedFolder() {
        if (owner.lastSelected instanceof FolderCard && owner.isCurrent(owner.lastSelected)) {
            owner.navigate(owner.lastSelected.getFile());
        }
    }

    private Set<File> setFor(ItemCard card) {
        return card instanceof FolderCard ? owner.selectedFolders : owner.selectedFiles;
    }

    private void select(ItemCard card) {
        setFor(card).add(card.getFile());
        mark(card, true);
    }

    private void mark(ItemCard card, boolean selected) {
        if (card.updateSelected(selected)) changed.add(card);
    }

    private void deselectAll() {
        owner.allCards.forEach(c -> mark(c, false));
        clearSelectedSets();
        owner.lastSelected = null;
    }

    private void clearSelectedSets() {
        owner.selectedFiles.clear();
        owner.selectedFolders.clear();
    }

    private void flushRepaints() {
        if (changed.size() > BULK_REPAINT_THRESHOLD) {
            owner.grid.repaint(owner.grid.getVisibleRect());
        } else {
            changed.forEach(owner.grid::repaintCard);
        }
        changed.clear();
    }

    private void selectExclusive(ItemCard card) {
        deselectAll();
        select(card);
        owner.lastSelected = card;
        flushRepaints();
        owner.grid.requestFocusInWindow();
        owner.grid.scrollToCard(card);
        owner.fireSelectionChanged();
    }

    private void selectRange(ItemCard anchor, ItemCard target, boolean additive) {
        List<ItemCard> cards = owner.allCards;
        if (!owner.isCurrent(anchor) || !owner.isCurrent(target)) {
            deselectAll();
            select(target);
            owner.lastSelected = target;
            return;
        }
        if (!additive) {
            cards.forEach(c -> mark(c, false));
            clearSelectedSets();
        }
        for (int i = Math.min(anchor.index, target.index); i <= Math.max(anchor.index, target.index); i++) {
            select(cards.get(i));
        }
    }

    private ItemCard adjacentByFlow(ItemCard current, int delta) {
        int next = current.index + delta;
        return (next >= 0 && next < owner.allCards.size()) ? owner.allCards.get(next) : null;
    }

    private ItemCard adjacentByRow(ItemCard current, int rowDelta) {
        int cols = owner.grid.columns();
        int size = owner.allCards.size();
        int targetRow = current.index / cols + rowDelta;
        int rowStart = targetRow * cols;
        if (targetRow < 0 || rowStart >= size) return null;
        int target = Math.min(rowStart + current.index % cols, size - 1);
        return owner.allCards.get(target);
    }
}