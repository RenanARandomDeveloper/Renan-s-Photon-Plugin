package net.renan.photonplugin.references;

import com.google.gson.Gson;
import net.mcreator.element.ModElementType;
import net.mcreator.element.types.Procedure;
import net.mcreator.ui.MCreator;
import net.mcreator.ui.blockly.BlocklyPanel;
import net.mcreator.ui.modgui.IBlocklyPanelHolder;
import net.mcreator.ui.modgui.ModElementGUI;
import net.mcreator.workspace.elements.ModElement;
import net.renan.photonplugin.blockly.BlocklyJS;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.component.EdtSupport;

import java.awt.*;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class ProcedureBlockRenamer {
    private static final String FX_TYPES = "(?:data|modify|remove|summon)_fx_(?:entity|world)(?:_client)?";
    private static final String NAME_FIELD = "Name\\d*";
    private static final String FX_MARKER = "_fx_";
    private static final Pattern FX_BLOCK_TYPE = Pattern.compile(FX_TYPES);
    private static final Pattern TOKEN = Pattern.compile("<(?:block|shadow)\\b([^>]*?)(/?)>|</(?:block|shadow)>|<field\\b([^>]*)>([^<]*)</field>");
    private static final Pattern TYPE_ATTR = Pattern.compile("\\btype=\"([^\"]*)\"");
    private static final Pattern NAME_ATTR = Pattern.compile("\\bname=\"" + NAME_FIELD + "\"");
    private static final Pattern READABLE_ATTR = Pattern.compile("\\s+readable_name=\"[^\"]*\"");
    private static final Gson GSON = new Gson();
    private static final Method SCRIPT_METHOD = findScriptMethod();
    private static final String LIVE_SCRIPT = "window.PhotonFxRename(%s, %s, %s);";

    private ProcedureBlockRenamer() {
    }

    public static Result rename(MCreator mcreator, Map<String, String> renames) {
        Map<String, String> changes = renames.entrySet().stream()
                .filter(entry -> !entry.getKey().equals(entry.getValue()))
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        if (changes.isEmpty()) return Result.NONE;
        Result result = EdtSupport.onEdt(() -> apply(mcreator, changes));
        return result == null ? Result.NONE : result;
    }

    private static Result apply(MCreator mcreator, Map<String, String> changes) {
        Map<String, Set<BlocklyPanel>> open = new HashMap<>();
        try {
            collectOpenPanels(mcreator, open);
        } catch (LinkageError e) {
            PhotonLog.error("Could not inspect open Blockly editors; FX rename aborted", e);
            return Result.NONE;
        }
        String script = liveScript(changes);
        int updated = 0;
        List<String> skipped = new ArrayList<>();
        for (ModElement element : List.copyOf(mcreator.getWorkspace().getModElements())) {
            if (element.getType() != ModElementType.PROCEDURE) continue;
            try {
                Set<BlocklyPanel> panels = open.remove(element.getName());
                if (panels != null && !panels.stream().allMatch(panel -> runLive(panel, script))) {
                    skipped.add(element.getName());
                    continue;
                }
                if (!(element.getGeneratableElement() instanceof Procedure procedure) || procedure.procedurexml == null)
                    continue;
                String xml = rewrite(procedure.procedurexml, changes);
                if (xml.equals(procedure.procedurexml)) continue;
                procedure.procedurexml = xml;
                mcreator.getWorkspace().getModElementManager().storeModElement(procedure);
                updated++;
            } catch (RuntimeException e) {
                PhotonLog.error("Failed to rename FX in procedure " + element.getName(), e);
            }
        }
        for (Map.Entry<String, Set<BlocklyPanel>> unsaved : open.entrySet()) {
            try {
                if (!unsaved.getValue().stream().allMatch(panel -> runLive(panel, script)))
                    skipped.add(unsaved.getKey());
            } catch (RuntimeException e) {
                PhotonLog.error("Failed to rename FX in unsaved procedure " + unsaved.getKey(), e);
            }
        }
        return new Result(updated, skipped);
    }

    private static String liveScript(Map<String, String> changes) {
        Map<String, String[]> payload = changes.entrySet().stream().collect(Collectors.toMap(
                Map.Entry::getKey, entry -> new String[]{entry.getValue(), BlocklyJS.readableName(entry.getValue())}));
        return LIVE_SCRIPT.formatted(GSON.toJson(payload), GSON.toJson(FX_TYPES), GSON.toJson(NAME_FIELD));
    }

    private static boolean runLive(BlocklyPanel panel, String script) {
        if (SCRIPT_METHOD == null) {
            PhotonLog.warn("No way to run scripts in the Blockly editor was found; open procedures were not updated live");
            return false;
        }
        panel.addTaskToRunAfterLoaded(() -> {
            try {
                SCRIPT_METHOD.invoke(panel, script);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                Throwable cause = e instanceof InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : e;
                PhotonLog.error("Failed to update the open Blockly editor with the renamed FX", cause);
            }
        });
        return true;
    }

    private static Method findScriptMethod() {
        for (String name : List.of("executeLocalScript", "executeJavaScriptSynchronously")) {
            try {
                return BlocklyPanel.class.getMethod(name, String.class);
            } catch (NoSuchMethodException ignored) {

            }
        }
        return null;
    }

    private static void collectOpenPanels(Component component, Map<String, Set<BlocklyPanel>> open) {
        if (component instanceof ModElementGUI<?> gui) {
            if (gui instanceof IBlocklyPanelHolder holder && gui.getModElement().getType() == ModElementType.PROCEDURE)
                open.computeIfAbsent(gui.getModElement().getName(), key -> new HashSet<>()).addAll(holder.getBlocklyPanels());
            return; // an editor never contains another one
        }
        if (component instanceof Container container)
            for (int i = 0; i < container.getComponentCount(); i++) collectOpenPanels(container.getComponent(i), open);
    }

    // Only rewrites procedure fields inside FX blocks and leaves the rest of the XML untouched.
    // The buffer is only allocated on the first replacement, so with no changes you get the same string back.
    static String rewrite(String xml, Map<String, String> renames) {
        if (!xml.contains(FX_MARKER)) return xml;
        Deque<Boolean> fxBlocks = new ArrayDeque<>();
        StringBuilder out = null;
        int copied = 0;
        Matcher matcher = TOKEN.matcher(xml);
        while (matcher.find()) {
            if (!isFxName(matcher, fxBlocks)) continue;
            String attributes = matcher.group(3);
            String target = renames.get(unescape(matcher.group(4)));
            if (target == null) continue;
            String readableAttr = " readable_name=\"" + escape(BlocklyJS.readableName(target)) + "\"";
            Matcher readable = READABLE_ATTR.matcher(attributes);
            if (out == null) out = new StringBuilder(xml.length() + 64);
            out.append(xml, copied, matcher.start()).append("<field")
                    .append(readable.find() ? readable.replaceFirst(Matcher.quoteReplacement(readableAttr)) : attributes + readableAttr)
                    .append('>').append(escape(target)).append("</field>");
            copied = matcher.end();
        }
        return out == null ? xml : out.append(xml, copied, xml.length()).toString();
    }

    // The FX names that the FX blocks of this procedure XML use (the same fields that rewrite changes)
    static Set<String> names(String xml) {
        if (xml == null || !xml.contains(FX_MARKER)) return Set.of();
        Set<String> found = new HashSet<>();
        Deque<Boolean> fxBlocks = new ArrayDeque<>();
        Matcher matcher = TOKEN.matcher(xml);
        while (matcher.find()) {
            if (!isFxName(matcher, fxBlocks)) continue;
            String name = unescape(matcher.group(4));
            if (!name.isEmpty()) found.add(name);
        }
        return found;
    }

    // Keeps track of the block nesting and tells whether this match is an FX name field inside an FX block
    private static boolean isFxName(Matcher matcher, Deque<Boolean> fxBlocks) {
        if (matcher.group(3) != null)
            return Boolean.TRUE.equals(fxBlocks.peek()) && NAME_ATTR.matcher(matcher.group(3)).find();
        if (matcher.group(1) != null) {
            if (matcher.group(2).isEmpty()) fxBlocks.push(isFxBlock(matcher.group(1)));
        } else {
            fxBlocks.poll();
        }
        return false;
    }

    private static boolean isFxBlock(String attributes) {
        Matcher type = TYPE_ATTR.matcher(attributes);
        return type.find() && FX_BLOCK_TYPE.matcher(type.group(1)).matches();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String unescape(String text) {
        return text.indexOf('&') < 0 ? text : text.replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }

    public record Result(int updated, List<String> openProcedures) {

        private static final Result NONE = new Result(0, List.of());

        public Result {
            openProcedures = List.copyOf(openProcedures);
        }
    }
}