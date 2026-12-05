package net.renan.photonplugin.references;

import net.mcreator.element.ModElementType;
import net.mcreator.element.types.Procedure;
import net.mcreator.ui.MCreator;
import net.mcreator.ui.blockly.BlocklyPanel;
import net.mcreator.ui.modgui.IBlocklyPanelHolder;
import net.mcreator.ui.modgui.ModElementGUI;
import net.mcreator.workspace.elements.ModElement;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.component.EdtSupport;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

// Finds the FX names used in the procedure blocks themselves, not in the Java generated from them: in the saved
// procedures and in the Blockly editors that are open right now, whose XML includes what hasn't been saved yet.
public final class ProcedureBlockScanner {

    private ProcedureBlockScanner() {
    }

    public static void scan(MCreator mcreator, BiConsumer<ModElement, Set<String>> onReferences) {
        Snapshot snapshot = EdtSupport.onEdt(() -> {
            List<Live> open = new ArrayList<>();
            collectOpenEditors(mcreator, open);
            return new Snapshot(List.copyOf(mcreator.getWorkspace().getModElements()), open);
        });
        if (snapshot == null) return;

        for (Live live : snapshot.open()) report(live.element(), live.xml(), onReferences);
        for (ModElement element : snapshot.elements()) {
            if (element.getType() != ModElementType.PROCEDURE) continue;
            try {
                if (element.getGeneratableElement() instanceof Procedure procedure)
                    report(element, procedure.procedurexml, onReferences);
            } catch (RuntimeException e) {
                PhotonLog.warn("Failed to read procedure " + element.getName() + " while searching FX usages: " + e.getMessage());
            }
        }
    }

    private static void report(ModElement owner, String xml, BiConsumer<ModElement, Set<String>> onReferences) {
        Set<String> names = ProcedureBlockRenamer.names(xml);
        if (!names.isEmpty()) onReferences.accept(owner, names);
    }

    private static void collectOpenEditors(Component component, List<Live> open) {
        if (component instanceof ModElementGUI<?> gui) {
            if (gui instanceof IBlocklyPanelHolder holder && gui.getModElement().getType() == ModElementType.PROCEDURE) {
                for (BlocklyPanel panel : holder.getBlocklyPanels()) {
                    try {
                        open.add(new Live(gui.getModElement(), panel.getXML()));
                    } catch (RuntimeException | LinkageError e) {
                        PhotonLog.warn("Failed to read the open editor of " + gui.getModElement().getName()
                                + " while searching FX usages: " + e.getMessage());
                    }
                }
            }
            return; // an editor never contains another one
        }
        if (component instanceof Container container)
            for (int i = 0; i < container.getComponentCount(); i++) collectOpenEditors(container.getComponent(i), open);
    }

    private record Live(ModElement element, String xml) {
    }

    private record Snapshot(List<ModElement> elements, List<Live> open) {
    }
}
