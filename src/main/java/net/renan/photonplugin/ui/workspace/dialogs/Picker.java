package net.renan.photonplugin.ui.workspace.dialogs;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.UiUtils;
import net.renan.photonplugin.ui.browser.component.Gfx;
import net.renan.photonplugin.ui.workspace.theme.PhotonTheme;
import net.renan.photonplugin.ui.workspace.util.DialogUtils;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static net.renan.photonplugin.ui.workspace.theme.PhotonTheme.ButtonVariant.TOOL;

final class Picker {
    private static final int MIN_ROWS = 4;
    private static final int MAX_ROWS = 10;
    private static final int MIN_LIST_WIDTH = 320;
    private static final int MAX_LIST_WIDTH = 420;
    private final List<JList<Row>> lists = new ArrayList<>();
    private final boolean multi;
    private final int total;
    private final JLabel count = DialogUtils.mutedCaption();
    private final JComponent component;

    Picker(boolean multi, List<Section> sections) {
        this.multi = multi;
        total = sections.stream().mapToInt(s -> s.rows().size()).sum();
        int longest = sections.stream().mapToInt(s -> s.rows().size()).max().orElse(0);
        int visibleRows = Math.clamp(longest + 1, MIN_ROWS, MAX_ROWS + 1);

        JPanel columns = new JPanel(new GridLayout(1, 0, 12, 0));
        columns.setOpaque(false);
        sections.forEach(section -> columns.add(column(section, visibleRows)));

        if (!multi) { // single selection applies across all sections
            lists.forEach(list -> list.addListSelectionListener(e -> {
                if (!list.isSelectionEmpty()) {
                    lists.stream().filter(other -> other != list).forEach(JList::clearSelection);
                }
            }));
        }

        JPanel wrapper = new JPanel(new BorderLayout(0, 10));
        wrapper.setOpaque(false);
        if (multi) {
            wrapper.add(toolbar(), BorderLayout.NORTH);
            DialogUtils.bindShortcut(wrapper,
                    KeyStroke.getKeyStroke(KeyEvent.VK_A, UiUtils.shortcutMask()), this::selectAll);
            onSelectionChange(this::updateCount);
            updateCount();
        }
        wrapper.add(columns, BorderLayout.CENTER);
        component = wrapper;
    }

    private static JComponent emptyState(int visibleRows) {
        JLabel label = new JLabel(L10N.t("plugin.photon.workspacemenu.backup.list.empty"), SwingConstants.CENTER);
        label.setForeground(PhotonTheme.mutedForeground());
        label.setFont(label.getFont().deriveFont(Font.ITALIC));

        JPanel placeholder = new JPanel(new GridBagLayout());
        placeholder.setOpaque(false);
        placeholder.add(label);
        int rowHeight = label.getFontMetrics(label.getFont()).getHeight() + 12;
        placeholder.setPreferredSize(new Dimension(MIN_LIST_WIDTH, Math.max(80, visibleRows * rowHeight)));
        return PhotonTheme.roundedScrollPane(placeholder);
    }

    // Index of the row under the point, or -1 in the empty area (where locationToIndex would return the last row).
    private static int rowAt(JList<?> list, Point point) {
        int index = list.locationToIndex(point);
        Rectangle cell = index < 0 ? null : list.getCellBounds(index, index);
        return cell != null && cell.contains(point) ? index : -1;
    }

    // Alt + mouse wheel moves the single selection row by row.
    private static void wheelNavigation(JList<?> list) {
        list.addMouseWheelListener(e -> {
            int selected = list.getMinSelectionIndex();
            if (!e.isAltDown() || selected != list.getMaxSelectionIndex()) {
                return;
            }
            int next = selected + e.getWheelRotation();
            if (next < 0 || next >= list.getModel().getSize()) {
                return;
            }
            list.setSelectedIndex(next);
            list.ensureIndexIsVisible(next);
            e.consume();
        });
    }

    JComponent component() {
        return component;
    }

    boolean isEmpty() {
        return total == 0;
    }

    List<File> selected() {
        return lists.stream().flatMap(list -> list.getSelectedValuesList().stream()).map(Row::file).toList();
    }

    void selectAll() {
        lists.forEach(list -> list.setSelectionInterval(0, list.getModel().getSize() - 1));
    }

    void selectNone() {
        lists.forEach(JList::clearSelection);
    }

    void onSelectionChange(Runnable onChange) {
        lists.forEach(list -> list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                onChange.run();
            }
        }));
    }

    void onDoubleClick(Consumer<File> handler) {
        for (JList<Row> list : lists) {
            list.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    int index = rowAt(list, e.getPoint());
                    if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2 && index >= 0) {
                        handler.accept(list.getModel().getElementAt(index).file());
                    }
                }
            });
        }
    }

    private void updateCount() {
        count.setText(L10N.t("plugin.photon.workspacemenu.list.selection_count", selected().size(), total));
    }

    private JComponent column(Section section, int visibleRows) {
        JComponent body;
        if (section.rows().isEmpty()) {
            body = emptyState(visibleRows);
        } else {
            JList<Row> list = newList(section.rows(), visibleRows);
            lists.add(list);
            body = PhotonTheme.roundedScrollPane(list);
        }
        JPanel card = PhotonTheme.card(10, 10);
        card.setLayout(new BorderLayout(0, 4));
        card.add(PhotonTheme.heading(section.title()), BorderLayout.NORTH);
        card.add(body, BorderLayout.CENTER);
        return card;
    }

    private JList<Row> newList(List<Row> rows, int visibleRows) {
        JList<Row> list = new JList<>(rows.toArray(Row[]::new)) {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;
            }

            @Override
            public Dimension getPreferredScrollableViewportSize() {
                Dimension size = super.getPreferredScrollableViewportSize();
                size.width = Math.clamp(size.width, MIN_LIST_WIDTH, MAX_LIST_WIDTH);
                return size;
            }

            @Override
            public String getToolTipText(MouseEvent e) {
                int index = rowAt(this, e.getPoint());
                if (index < 0) {
                    return null;
                }
                Row row = getModel().getElementAt(index);
                return row.name() + "  ·  " + row.detail();
            }
        };
        ToolTipManager.sharedInstance().registerComponent(list);
        list.setOpaque(false); // the rounded background comes from roundedScrollPane
        list.setSelectionMode(multi ? ListSelectionModel.MULTIPLE_INTERVAL_SELECTION
                : ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(visibleRows);
        list.setBorder(BorderFactory.createEmptyBorder(3, 3, 3, 3));
        list.setSelectionBackground(PhotonTheme.accent());
        list.setSelectionForeground(Color.WHITE);
        list.setCellRenderer(new RowRenderer());
        dragSelection(list);
        wheelNavigation(list);
        if (multi) {
            // Ctrl/Cmd+A with the list focused: the default "selectAll" would only cover this list, not every section.
            list.getActionMap().put("selectAll", UiUtils.action(this::selectAll));
        }
        return list;
    }

    // Dragging with the left button selects a range; clicking the empty area clears the selection.
    private void dragSelection(JList<?> list) {
        MouseAdapter handler = new MouseAdapter() {
            private int anchor = -1; // row where the drag started; -1 means no range drag in progress

            @Override
            public void mousePressed(MouseEvent e) {
                int index = rowAt(list, e.getPoint());
                if (index < 0) {
                    anchor = -1;
                    selectNone();
                    return;
                }
                boolean plainLeftClick = SwingUtilities.isLeftMouseButton(e)
                        && !e.isShiftDown() && !e.isControlDown() && !e.isMetaDown();
                anchor = plainLeftClick ? index : -1;
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                int current = list.locationToIndex(e.getPoint());
                if (anchor < 0 || current < 0) {
                    return;
                }
                list.setSelectionInterval(anchor, current);
                Rectangle cell = list.getCellBounds(current, current);
                if (cell != null) {
                    list.scrollRectToVisible(cell);
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                anchor = -1;
            }
        };
        list.addMouseListener(handler);
        list.addMouseMotionListener(handler);
    }

    private JPanel toolbar() {
        Box buttons = Box.createHorizontalBox();
        buttons.add(PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.list.select_all"), TOOL, this::selectAll));
        buttons.add(Box.createHorizontalStrut(6));
        buttons.add(PhotonTheme.button(L10N.t("plugin.photon.workspacemenu.list.select_none"), TOOL, this::selectNone));

        count.setHorizontalAlignment(SwingConstants.RIGHT);
        JPanel bar = new JPanel(new BorderLayout(12, 0));
        bar.setOpaque(false);
        bar.add(buttons, BorderLayout.WEST);
        bar.add(count, BorderLayout.EAST);
        return bar;
    }

    record Row(File file, String name, String detail) {
    }

    record Section(String title, List<Row> rows) {
    }

    @SuppressWarnings("serial")
    private static final class RowRenderer extends JPanel implements ListCellRenderer<Row> {
        private static final Color ON_SELECTION_MUTED = new Color(255, 255, 255, 205);

        private final Color even = PhotonTheme.listBackground();
        private final Color odd = PhotonTheme.zebraStripe();
        private final Color text = PhotonTheme.textForeground();
        private final Color muted = PhotonTheme.mutedForeground();
        private final JLabel name = new JLabel();
        private final JLabel detail = new JLabel();
        private Color background = even;
        private boolean outlined;

        RowRenderer() {
            super(new BorderLayout(10, 0));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
            for (JLabel label : new JLabel[]{name, detail}) {
                // A file name must never be treated as HTML: a file called "<html>..." would render tags (even a remote <img>).
                label.putClientProperty("html.disable", Boolean.TRUE);
            }
            add(name, BorderLayout.CENTER);
            add(detail, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Row> list, Row row, int index,
                                                      boolean selected, boolean focused) {
            name.setText(row.name());
            detail.setText(row.detail());
            name.setForeground(selected ? list.getSelectionForeground() : text);
            detail.setForeground(selected ? ON_SELECTION_MUTED : muted);
            background = selected ? list.getSelectionBackground() : index % 2 == 0 ? even : odd;
            outlined = focused && !selected && list.hasFocus();
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            PhotonTheme.paintRoundedCellBackground(g, this, background);
            if (outlined) { // row that has keyboard focus (Ctrl+arrows) but isn't selected
                Gfx.smooth(g, g2 -> {
                    g2.setColor(PhotonTheme.badgeForeground());
                    g2.drawRoundRect(1, 0, getWidth() - 3, getHeight() - 1, PhotonTheme.LIST_ROW_ARC,
                            PhotonTheme.LIST_ROW_ARC);
                });
            }
        }
    }
}
