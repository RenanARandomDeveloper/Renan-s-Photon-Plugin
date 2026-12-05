package net.renan.photonplugin.fixers;

import net.renan.photonplugin.io.PhotonLog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

public final class ForgeMixinsExtra {

    private static final String COMMON_ID = "mixinextras-common";
    private static final String NEOFORGE_ID = "mixinextras-neoforge";
    private static final String COMMON_VERSION = "0.5.0";
    private static final String CODE_BEFORE = "\\h*\\w(?:(?!//)[^\\r\\n])*";

    private static final Pattern NEOFORGE_STATEMENT = Pattern.compile(
            "(?m)^(?<![(,]\\r?\\n)" + CODE_BEFORE + NEOFORGE_ID + "[^\\r\\n]*[)\"']\\h*(?://[^\\r\\n]*)?(?:\\r?\\n|\\z)");
    private static final Pattern NEOFORGE_DECLARED = declaration(NEOFORGE_ID);
    private static final Pattern COMMON_DECLARED = declaration(COMMON_ID);
    private static final Pattern DEPENDENCIES = Pattern.compile("(?m)^dependencies\\s*\\{\\h*(?://[^\\r\\n]*)?(\\r?\\n)");

    private static final String INSERT =
            "$0    compileOnly(annotationProcessor(\"io.github.llamalad7:" + COMMON_ID + ":" + COMMON_VERSION + "\"))$1";

    private ForgeMixinsExtra() {
    }

    public static void execute(Path projectDir) {
        var gradle = projectDir.resolve("build.gradle");
        try {
            var before = Files.readString(gradle);
            var after = fix(before);
            if (!after.equals(before)) {
                writeAtomically(gradle, after);
                PhotonLog.info("MixinExtras fix applied to %s", gradle);
            }
            if (!COMMON_DECLARED.matcher(after).find()) {
                PhotonLog.warn("MixinExtras: no top-level 'dependencies {' block in %s. Add %s manually.", gradle, COMMON_ID);
            }
            if (NEOFORGE_DECLARED.matcher(after).find()) {
                PhotonLog.warn("MixinExtras: %s is still declared in %s (multi-line or with a trailing closure). Remove it manually.",
                        NEOFORGE_ID, gradle);
            }
        } catch (NoSuchFileException e) {
            PhotonLog.warn("build.gradle not found in '%s'. Skipping ForgeMixinsExtra fix.", projectDir);
        } catch (IOException e) {
            PhotonLog.error("Failed to process build.gradle at " + gradle, e);
        }
    }

    static String fix(String gradle) {
        var text = NEOFORGE_STATEMENT.matcher(gradle).replaceAll("");
        return COMMON_DECLARED.matcher(text).find() ? text : DEPENDENCIES.matcher(text).replaceFirst(INSERT);
    }

    private static Pattern declaration(String id) {
        return Pattern.compile("(?m)^" + CODE_BEFORE + id);
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        var tmp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            Files.move(Files.writeString(tmp, content), target, ATOMIC_MOVE);
        } finally {
            tmp.toFile().delete();
        }
    }
}