package com.roadflow.ai;

import com.roadflow.ai.TextModel.ModelException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.regex.Pattern;

/** Reads the small JSON objects the model returns, and checks every value before it is used. */
final class Questions {

    private Questions() {}

    private static final Pattern CHAINAGE = Pattern.compile("(\\d{1,3})\\s*\\+\\s*(\\d{3})");

    /** The model's JSON as a map. Tolerates a ```json fence around it. */
    static Map<?, ?> object(String reply) throws ModelException {
        String text = reply == null ? "" : reply.strip();
        if (text.startsWith("```")) {
            text = text.replaceFirst("^```[a-zA-Z]*", "").replaceFirst("```\\s*$", "").strip();
        }
        try {
            if (Json.parse(text) instanceof Map<?, ?> map) {
                return map;
            }
        } catch (IllegalArgumentException e) {
            // Falls through to the message below.
        }
        throw new ModelException("The AI did not understand the question. Try rewording it.");
    }

    /** The value if it is one of {@code allowed} (ignoring case), else null. */
    static String choice(Map<?, ?> map, String key, Collection<String> allowed) {
        if (map.get(key) instanceof String s) {
            for (String candidate : allowed) {
                if (candidate.equalsIgnoreCase(s.strip())) {
                    return candidate;
                }
            }
        }
        return null;
    }


    static LocalDate date(Map<?, ?> map, String key) {
        if (map.get(key) instanceof String s) {
            try {
                return LocalDate.parse(s.strip());
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    /** "12 + 500" and "12+500" both give "12+500"; anything else gives null. */
    static String chainage(Object value) {
        if (value instanceof String s) {
            var m = CHAINAGE.matcher(s.strip());
            if (m.matches()) {
                return Integer.parseInt(m.group(1)) + "+" + m.group(2);
            }
        }
        return null;
    }
}
