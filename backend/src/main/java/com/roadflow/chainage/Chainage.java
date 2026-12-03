package com.roadflow.chainage;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts between the text "12+500" and the number 12500. Where a chainage is a place on a
 * particular package, use {@link Alignment}, which allows for a realignment.
 */
public final class Chainage {
    private static final Pattern LABEL = Pattern.compile("(\\d{1,3})\\+(\\d{3})");

    private Chainage() {}

    public static int parse(String label) {
        Matcher m = LABEL.matcher(label == null ? "" : label.trim());
        if (!m.matches()) {
            throw new IllegalArgumentException(
                    "Invalid chainage '" + label + "'. Use km+metres, for example 12+500");
        }
        return Integer.parseInt(m.group(1)) * 1000 + Integer.parseInt(m.group(2));
    }

    public static String format(int metres) {
        if (metres < 0) {
            throw new IllegalArgumentException("Chainage cannot be negative: " + metres);
        }
        return "%d+%03d".formatted(metres / 1000, metres % 1000);
    }
}
