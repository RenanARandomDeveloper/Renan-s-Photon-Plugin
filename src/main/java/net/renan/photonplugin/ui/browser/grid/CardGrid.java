package net.renan.photonplugin.ui.browser.grid;

import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.component.Gfx;
import net.renan.photonplugin.ui.browser.component.MenuTheme;
import net.renan.photonplugin.ui.browser.transfer.FileDropSupport;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;

// Draws and handles the cards of a BrowserPanel itself, instead of using a component per card. The cards are painted
// directly in rows and columns that depend on the width (only the rows inside the clip), and hover, clicks, rubber-band
// selection and drag and drop are worked out from the mouse position.
public final class CardGrid extends JPanel implements Scrollable {

    static final int HGAP = 6;
    static final int VGAP = 6;
    static final int PAD_LEFT = 8;
    static final int PAD_RIGHT = 8;
    static final int PAD_TOP = 6;
    static final int PAD_BOTTOM = 12;
    private static final int CELL_WIDTH = ItemCard.CARD_WIDTH + HGAP;
    private static final int CELL_HEIGHT = ItemCard.CARD_HEIGHT + VGAP;
    // Where the first card starts: the padding plus one gap
    private static final int ORIGIN_X = PAD_LEFT + HGAP;
    private static final int ORIGIN_Y = PAD_TOP + VGAP;
    // How far (in pixels) the mouse has to move before a press on empty space becomes a rubber-band selection
    private static final int BAND_THRESHOLD = 6;
    private static final Cursor HAND = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);

    private final BrowserPanel owner;
    private final List<ItemCard> cards;
    private int hoverIndex = -1;
    private int dropIndex = -1;
    private int pressedIndex = -1;
    private Point pressPoint;
    private Point dragPoint;
    private boolean banding;
    private boolean suppressClick;

    public CardGrid(BrowserPanel owner) {
        super(null);
        this.owner = owner;
        this.cards = owner.allCards;
        setOpaque(false);
        setFocusable(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        installMouse();
        installDragSource();
        installDropTarget();
    }

    // How many cards fit in that width, at least one
    static int columnsFor(int width) {
        int usable = width - PAD_LEFT - PAD_RIGHT - 2 * HGAP;
        return Math.max(1, (usable + HGAP) / CELL_WIDTH);
    }

    // Falls back to the parent's width before the grid has been laid out
    private int effectiveWidth() {
        int width = getWidth();
        if (width <= 0 && getParent() != null) width = getParent().getWidth();
        return width;
    }

    int columns() {
        return columnsFor(effectiveWidth());
    }

    Rectangle boundsOf(int index) {
        return boundsOf(index, new Rectangle());
    }

    Rectangle boundsOf(int index, Rectangle out) {
        int cols = columns();
        out.setBounds(ORIGIN_X + (index % cols) * CELL_WIDTH, ORIGIN_Y + (index / cols) * CELL_HEIGHT,
                ItemCard.CARD_WIDTH, ItemCard.CARD_HEIGHT);
        return out;
    }

    // Index of the card under the point, or -1 for the gaps, the padding and the positions after the last card
    int indexAt(Point point) {
        int x = point.x - ORIGIN_X;
        int y = point.y - ORIGIN_Y;
        if (x < 0 || y < 0) return -1;
        int col = x / CELL_WIDTH;
        if (col >= columns() || x % CELL_WIDTH >= ItemCard.CARD_WIDTH || y % CELL_HEIGHT >= ItemCard.CARD_HEIGHT) {
            return -1;
        }
        int index = (y / CELL_HEIGHT) * columns() + col;
        return index < cards.size() ? index : -1;
    }

    // The cards changed, so the hover, drop and press indexes would point to other cards and are reset
    public void contentChanged() {
        hoverIndex = -1;
        dropIndex = -1;
        pressedIndex = -1;
        revalidate();
        repaint();
    }

    void repaintCard(ItemCard card) {
        if (card.index >= 0 && card.index < cards.size()) repaint(boundsOf(card.index));
    }

    void scrollToCard(ItemCard card) {
        if (card.index >= 0 && card.index < cards.size()) scrollRectToVisible(boundsOf(card.index));
    }

    @Override
    public Dimension getPreferredSize() {
        int width = effectiveWidth();
        int rows = (cards.size() + columnsFor(width) - 1) / columnsFor(width);
        int height = PAD_TOP + PAD_BOTTOM + 2 * VGAP + (rows > 0 ? rows * CELL_HEIGHT - VGAP : 0);
        return new Dimension(Math.max(width, 0), height);
    }

    @Override
    public String getToolTipText(MouseEvent e) {
        int index = indexAt(e.getPoint());
        return index >= 0 ? cards.get(index).tooltipText() : null;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Gfx.crisp(g, g2 -> {
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            if (cards.isEmpty()) {
                owner.paintEmptyState(g2, getSize());
                return;
            }
            Rectangle clip = g2.getClipBounds() != null ? g2.getClipBounds() : new Rectangle(getSize());
            int cols = columns();
            int rows = (cards.size() + cols - 1) / cols;
            int firstRow = Math.max(0, (clip.y - ORIGIN_Y) / CELL_HEIGHT);
            int lastRow = Math.min(rows - 1, (clip.y + clip.height - ORIGIN_Y) / CELL_HEIGHT);
            for (int row = firstRow; row <= lastRow; row++) {
                int y = ORIGIN_Y + row * CELL_HEIGHT;
                for (int col = 0; col < cols; col++) {
                    int index = row * cols + col;
                    if (index >= cards.size()) break;
                    int x = ORIGIN_X + col * CELL_WIDTH;
                    if (x + ItemCard.CARD_WIDTH <= clip.x || x >= clip.x + clip.width) continue;
                    cards.get(index).paint(g2, x, y, this);
                }
            }
            paintBand(g2);
        });
    }

    private void paintBand(Graphics2D g2) {
        Rectangle r = bandRect();
        if (!banding || r == null || (r.width < 1 && r.height < 1)) return;
        RoundRectangle2D band = new RoundRectangle2D.Float(r.x + 0.5f, r.y + 0.5f, r.width, r.height, 6, 6);
        g2.setColor(MenuTheme.accentColor(42));
        g2.fill(band);
        g2.setColor(MenuTheme.accentColor(200));
        g2.setStroke(new BasicStroke(1.2f));
        g2.draw(band);
    }

    private Rectangle bandRect() {
        if (pressPoint == null || dragPoint == null) return null;
        return new Rectangle(Math.min(pressPoint.x, dragPoint.x), Math.min(pressPoint.y, dragPoint.y),
                Math.abs(pressPoint.x - dragPoint.x), Math.abs(pressPoint.y - dragPoint.y));
    }

    private void setHover(int index) {
        if (index == hoverIndex) return;
        flag(hoverIndex, card -> card.hovered = false);
        hoverIndex = index;
        flag(index, card -> card.hovered = true);
        setCursor(index >= 0 ? HAND : null);
    }

    private void setDropIndex(int index) {
        if (index == dropIndex) return;
        flag(dropIndex, card -> card.dropHighlight = false);
        dropIndex = index;
        flag(index, card -> card.dropHighlight = true);
    }

    private void flag(int index, Consumer<ItemCard> change) {
        if (index < 0 || index >= cards.size()) return;
        ItemCard card = cards.get(index);
        change.accept(card);
        repaintCard(card);
    }

    // A plain click, used to select a card from code
    private MouseEvent selectEvent() {
        return new MouseEvent(this, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 0, 0, 1, false,
                MouseEvent.BUTTON1);
    }

    private void installMouse() {
        MouseAdapter adapter = new MouseAdapter() {
            // A press on a folder selects it right away, while a file is selected on click. A press on empty space
            // clears the selection unless a modifier key is held
            @Override
            public void mousePressed(MouseEvent e) {
                pressPoint = e.getPoint();
                dragPoint = e.getPoint();
                banding = false;
                suppressClick = false;
                pressedIndex = indexAt(e.getPoint());
                if (pressedIndex >= 0) {
                    ItemCard card = cards.get(pressedIndex);
                    if (card instanceof FolderCard && e.getButton() == MouseEvent.BUTTON1) {
                        owner.handleCardClick(card, e);
                    }
                } else if (!e.isControlDown() && !e.isMetaDown() && !e.isShiftDown()) {
                    owner.clearSelection();
                    requestFocusInWindow();
                }
            }

            // A drag that started on empty space draws the selection band once it passes BAND_THRESHOLD. A drag that
            // started on a card is left to the drag and drop
            @Override
            public void mouseDragged(MouseEvent e) {
                if (pressPoint == null || pressedIndex >= 0) return;
                dragPoint = e.getPoint();
                if (!banding && (Math.abs(dragPoint.x - pressPoint.x) > BAND_THRESHOLD
                        || Math.abs(dragPoint.y - pressPoint.y) > BAND_THRESHOLD)) {
                    banding = true;
                    setHover(-1);
                }
                if (banding) {
                    owner.selectInBand(bandRect(), e.isControlDown() || e.isMetaDown());
                    repaint();
                }
            }

            // The click that follows a band selection is ignored, and the selection listener is told once, when the band
            // ends
            @Override
            public void mouseReleased(MouseEvent e) {
                boolean wasBanding = banding;
                banding = false;
                pressPoint = null;
                dragPoint = null;
                pressedIndex = -1;
                if (wasBanding) {
                    suppressClick = true;
                    repaint();
                    owner.fireSelectionChanged();
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (suppressClick) {
                    suppressClick = false;
                    return;
                }
                int index = indexAt(e.getPoint());
                if (index < 0) {
                    owner.clearSelection();
                    requestFocusInWindow();
                    return;
                }
                ItemCard card = cards.get(index);
                if (e.getButton() != MouseEvent.BUTTON1) return;
                if (card instanceof FileCard) {
                    owner.handleCardClick(card, e);
                } else if (card instanceof FolderCard folder && e.getClickCount() == 2) {
                    owner.navigate(folder.getFile());
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                setHover(banding ? -1 : indexAt(e.getPoint()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                setHover(-1);
            }
        };
        addMouseListener(adapter);
        addMouseMotionListener(adapter);
    }

    // Dragging a selected card moves the whole selection. Dragging one that isn't selected selects only that card first
    private void installDragSource() {
        DragSource.getDefaultDragSource().createDefaultDragGestureRecognizer(this, DnDConstants.ACTION_MOVE,
                (DragGestureEvent dge) -> {
                    if (!owner.isDragAndDropEnabled()) return;
                    int index = indexAt(dge.getDragOrigin());
                    if (index < 0) return;
                    ItemCard card = cards.get(index);
                    List<File> dragItems;
                    boolean folder = card instanceof FolderCard;
                    if ((folder ? owner.selectedFolders : owner.selectedFiles).contains(card.getFile())) {
                        dragItems = owner.getSelectedItems();
                    } else {
                        owner.clearSelection();
                        owner.handleCardClick(card, selectEvent());
                        dragItems = List.of(card.getFile());
                    }
                    if (dragItems.isEmpty()) return;
                    dge.startDrag(DragSource.DefaultMoveDrop, new FileListTransferable(dragItems));
                });
    }

    // Only folder cards accept a drop, which FileDropSupport then completes into that folder
    private void installDropTarget() {
        new DropTarget(this, DnDConstants.ACTION_COPY_OR_MOVE, new DropTargetAdapter() {
            @Override
            public void dragEnter(DropTargetDragEvent dtde) {
                update(dtde);
            }

            @Override
            public void dragOver(DropTargetDragEvent dtde) {
                update(dtde);
            }

            @Override
            public void dragExit(DropTargetEvent dte) {
                setDropIndex(-1);
            }

            @Override
            public void drop(DropTargetDropEvent dtde) {
                int index = indexAt(dtde.getLocation());
                setDropIndex(-1);
                if (index >= 0 && cards.get(index) instanceof FolderCard folder) {
                    FileDropSupport.complete(owner, dtde, folder.getFile(), "folder '" + folder.getFile().getName() + "'");
                } else {
                    dtde.rejectDrop();
                }
            }

            private void update(DropTargetDragEvent dtde) {
                int index = indexAt(dtde.getLocation());
                if (index >= 0 && cards.get(index) instanceof FolderCard && FileDropSupport.canAccept(owner, dtde)) {
                    dtde.acceptDrag(FileDropSupport.chooseAction(dtde.getSourceActions()));
                    setDropIndex(index);
                } else {
                    dtde.rejectDrag();
                    setDropIndex(-1);
                }
            }
        });
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return 20;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    // The height follows the viewport only when the cards are shorter than it, otherwise the grid scrolls
    @Override
    public boolean getScrollableTracksViewportHeight() {
        return getParent() instanceof JViewport viewport && viewport.getHeight() > getPreferredSize().height;
    }

    private record FileListTransferable(List<File> files) implements Transferable {

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[]{DataFlavor.javaFileListFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.javaFileListFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
            return files;
        }
    }
}