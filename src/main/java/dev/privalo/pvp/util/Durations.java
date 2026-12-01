package dev.privalo.pvp.util;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses "15s", "2m", "1h30m", "2.5s" or plain numbers (seconds). */
public final class Durations {

    private static final Pattern PART = Pattern.compile("(\\d+(?:\\.\\d+)?)(ms|s|m|h|d)?");

    private Durations() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    /** Milliseconds, or {@code fallbackMillis} when the text is empty or malformed. */
    public static long millis(String text, long fallbackMillis) {
        if (text == null) {
            return fallbackMillis;
        }
        String value = text.trim().toLowerCase(Locale.ROOT).replace(" ", "");
        if (value.isEmpty()) {
            return fallbackMillis;
        }
        Matcher matcher = PART.matcher(value);
        int position = 0;
        double total = 0;
        while (matcher.find()) {
            if (matcher.start() != position) {
                return fallbackMillis;
            }
            position = matcher.end();
            double amount = Double.parseDouble(matcher.group(1));
            String unit = matcher.group(2) == null ? "s" : matcher.group(2);
            total += switch (unit) {
                case "ms" -> amount;
                case "m" -> amount * 60_000;
                case "h" -> amount * 3_600_000;
                case "d" -> amount * 86_400_000;
                default -> amount * 1000;
            };
        }
        if (position != value.length()) {
            return fallbackMillis;
        }
        return (long) total;
    }

    public static boolean valid(String text) {
        return millis(text, -1) >= 0;
    }

    public static long seconds(String text, long fallbackSeconds) {
        return millis(text, fallbackSeconds * 1000) / 1000;
    }

    public static long ticks(String text, long fallbackTicks) {
        return Math.max(1, millis(text, fallbackTicks * 50) / 50);
    }
}
