package net.renan.photonplugin.io;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Locale;

public final class PhotonLog {

    private static final Logger LOG = LogManager.getLogger("Photon");

    private PhotonLog() {
    }

    public static void info(String format, Object... args) {
        log(Level.INFO, format, args);
    }

    public static void warn(String format, Object... args) {
        log(Level.WARN, format, args);
    }

    public static void error(String format, Object... args) {
        log(Level.ERROR, format, args);
    }

    private static void log(Level level, String format, Object[] args) {
        if (!LOG.isEnabled(level)) {
            return;
        }
        int n = args == null ? 0 : args.length;
        Throwable cause = n > 0 && args[n - 1] instanceof Throwable t ? t : null;
        String message = String.valueOf(format);
        if (format != null && n > (cause == null ? 0 : 1)) {
            try {
                message = String.format(Locale.ROOT, format, args);
            } catch (RuntimeException e) {
                message += " [failed to format: " + e + ']';
            }
        }
        LOG.log(level, message, cause);
    }
}