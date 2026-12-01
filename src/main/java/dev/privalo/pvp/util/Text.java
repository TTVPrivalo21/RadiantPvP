package dev.privalo.pvp.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;

/** MiniMessage helpers. */
public final class Text {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private Text() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    public static Component parse(String text) {
        if (text == null || text.isEmpty()) {
            return Component.empty();
        }
        return MM.deserialize(text);
    }

    /** Escapes user-provided text (names, item names) before inserting it into a template. */
    public static String escape(String text) {
        return text == null ? "" : MM.escapeTags(text);
    }

    /** One decimal, without trailing ".0" ("4.5", "12"). */
    public static String number(double value) {
        double rounded = Math.round(value * 10.0) / 10.0;
        if (rounded == Math.rint(rounded)) {
            return String.valueOf((long) rounded);
        }
        return String.valueOf(rounded);
    }

    /** Seconds as "1h 05m" / "1m 05s" / "12s". */
    public static String time(long seconds) {
        long s = Math.max(0, seconds);
        if (s >= 3600) {
            return (s / 3600) + "h " + String.format("%02dm", (s % 3600) / 60);
        }
        if (s >= 60) {
            return (s / 60) + "m " + String.format("%02ds", s % 60);
        }
        return s + "s";
    }
}
