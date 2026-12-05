package net.renan.photonplugin.ui.browser.naming;

import net.mcreator.ui.init.L10N;

import java.io.File;
import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;

// Rules for file names. Strict names apply to the extensions in STRICT_NAMING_EXTENSIONS, whose files are used as
// Minecraft resources: only lowercase letters, digits, '_', '-' and '.'. Loose names, for every other file, only exclude
// what the operating system forbids.
public final class FileNameRules {

    private static final Set<String> STRICT_NAMING_EXTENSIONS = Set.of(".fx", ".fxpack", ".png", ".nbt", ".obj");
    private static final Pattern STRICT_FILE_NAME_PATTERN = Pattern.compile("^[a-z0-9_\\-.]+$");
    private static final String OS_FORBIDDEN_CHARS = "<>:\"/\\|?*";
    // Windows device names. A name is reserved even with an extension after it (CON.txt)
    private static final Set<String> OS_RESERVED_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private FileNameRules() {
    }

    public static boolean isValidFileName(String name) {
        return isValidLooseFileName(name);
    }

    public static boolean requiresStrictNaming(String extension) {
        return extension != null && STRICT_NAMING_EXTENSIONS.contains(extension.toLowerCase(Locale.ROOT));
    }

    public static boolean hasExtension(File file, String extension) {
        return file != null && hasExtension(file.getName(), extension);
    }

    public static boolean hasExtension(String fileName, String extension) {
        if (fileName == null || extension == null || extension.isEmpty()) return false;
        return fileName.regionMatches(true, fileName.length() - extension.length(), extension, 0, extension.length());
    }

    // Only strips the extension when something is left, so a name that is just the extension stays as it is
    public static String withoutExtension(String name, String extension) {
        boolean typed = !extension.isEmpty() && name.length() > extension.length() && hasExtension(name, extension);
        return typed ? name.substring(0, name.length() - extension.length()) : name;
    }

    // Strict extensions are always lowercase (.PNG becomes .png)
    public static String canonicalExtension(String extension) {
        return requiresStrictNaming(extension) ? extension.toLowerCase(Locale.ROOT) : extension;
    }

    public static boolean isValidStrictFileName(String name) {
        return name != null && STRICT_FILE_NAME_PATTERN.matcher(name).matches() && !isReservedName(name);
    }

    private static Set<Character> collectInvalid(String name, IntPredicate invalid) {
        Set<Character> result = new LinkedHashSet<>();
        if (name != null) name.chars().filter(invalid).forEach(c -> result.add((char) c));
        return result;
    }

    // Uppercase letters aren't listed: that's a case problem, and sanitizeStrictFileName fixes it by lowercasing
    public static Set<Character> findInvalidStrictChars(String name) {
        return collectInvalid(name, c -> !isStrictAllowedChar((char) c) && (c < 'A' || c > 'Z'));
    }

    // Lowercases, removes accents ("e" with an accent becomes "e") and replaces anything else that isn't allowed with
    // '_'. The result is never empty or reserved
    public static String sanitizeStrictFileName(String name) {
        if (name == null) return "";
        StringBuilder sb = new StringBuilder(name.length());
        Normalizer.normalize(name, Normalizer.Form.NFD).codePoints().forEach(codePoint -> {
            if (Character.getType(codePoint) == Character.NON_SPACING_MARK) return;
            int lower = Character.toLowerCase(codePoint);
            boolean allowed = lower <= Character.MAX_VALUE && isStrictAllowedChar((char) lower);
            sb.append(allowed ? (char) lower : '_');
        });
        String result = sb.isEmpty() ? "_" : sb.toString();
        return isReservedName(result) ? "_" + result : result;
    }

    private static boolean isStrictAllowedChar(char lower) {
        return (lower >= 'a' && lower <= 'z') || (lower >= '0' && lower <= '9')
                || lower == '_' || lower == '-' || lower == '.';
    }

    // Besides the forbidden characters, a name can't be blank, '.' or '..', end with '.' or a space (Windows drops
    // them), or be a reserved name
    public static boolean isValidLooseFileName(String name) {
        if (name == null || name.isBlank()) return false;
        if (name.equals(".") || name.equals("..")) return false;
        if (!findInvalidLooseChars(name).isEmpty()) return false;
        char last = name.charAt(name.length() - 1);
        if (last == '.' || last == ' ') return false;
        return !isReservedName(name);
    }

    public static Set<Character> findInvalidLooseChars(String name) {
        return collectInvalid(name, c -> !isLooseAllowedChar((char) c));
    }

    // Replaces the forbidden characters with '_' and removes trailing dots and spaces. The result is never empty or
    // reserved
    public static String sanitizeLooseFileName(String name) {
        if (name == null) return "";
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            sb.append(isLooseAllowedChar(c) ? c : '_');
        }
        int end = sb.length();
        while (end > 0 && (sb.charAt(end - 1) == '.' || sb.charAt(end - 1) == ' ')) end--;
        String result = sb.substring(0, end);
        if (result.isEmpty()) result = "_";
        return isReservedName(result) ? "_" + result : result;
    }

    private static boolean isLooseAllowedChar(char c) {
        return c >= 0x20 && OS_FORBIDDEN_CHARS.indexOf(c) < 0;
    }

    private static boolean isReservedName(String name) {
        int dot = name.indexOf('.');
        return OS_RESERVED_NAMES.contains((dot >= 0 ? name.substring(0, dot) : name).toUpperCase(Locale.ROOT));
    }

    private static String formatInvalidCharsLabel(Set<Character> invalidChars) {
        StringBuilder sb = new StringBuilder();
        for (Character c : invalidChars) {
            if (sb.length() > 0) sb.append(' ');
            sb.append('[').append(c == ' ' ? L10N.t("plugin.photon.resourcemenu.name.space.char") : c).append(']');
        }
        return sb.toString();
    }

    // Picks the message that fits the problem: invalid characters (listed), a reserved name or only the case
    public static String buildInvalidNameMessage(String charsMessageKey, String caseOnlyMessageKey, String name, String suggestion) {
        Set<Character> invalidChars = findInvalidStrictChars(name);
        if (invalidChars.isEmpty()) {
            return L10N.t(isReservedName(name) ? "plugin.photon.resourcemenu.name.invalid.reserved.message" : caseOnlyMessageKey,
                    name, suggestion);
        }
        return L10N.t(charsMessageKey, name, formatInvalidCharsLabel(invalidChars), suggestion);
    }

    public static String buildInvalidNameMessageLoose(String name, String suggestion) {
        Set<Character> invalidChars = findInvalidLooseChars(name);
        if (!invalidChars.isEmpty()) {
            return L10N.t("plugin.photon.resourcemenu.name.invalid.chars.loose.message",
                    name, formatInvalidCharsLabel(invalidChars), suggestion);
        }
        return L10N.t("plugin.photon.resourcemenu.name.invalid.reserved.message", name, suggestion);
    }
}