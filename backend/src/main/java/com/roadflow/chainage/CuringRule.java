package com.roadflow.chainage;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/** An approved layer must cure for a while before the layer above can be requested on it. */
public final class CuringRule {

    private static final DateTimeFormatter TIME = DateTimeFormatter
            .ofPattern("d MMM yyyy, HH:mm 'IST'", Locale.ENGLISH)
            .withZone(ZoneId.of("Asia/Kolkata"));

    /** An approved stretch and the moment it was approved. */
    public record Approved(Range range, Instant at) {}

    private record Curing(Range range, Instant until) {}

    private CuringRule() {}

    /**
     * @param approved the approved stretches of the layer below
     * @return the error message, naming each stretch still curing and when it will be ready,
     *         or empty if every part of the request has waited long enough
     */
    public static Optional<String> violation(String layerBelow, Range requested,
            Collection<Approved> approved, Duration wait, Instant now, Alignment road) {
        List<Curing> curing = approved.stream()
                .filter(a -> a.at().plus(wait).isAfter(now))
                .flatMap(a -> requested.intersection(a.range()).stream()
                        .map(part -> new Curing(part, a.at().plus(wait))))
                .sorted(Comparator.comparingInt(c -> c.range().from()))
                .toList();
        if (curing.isEmpty()) {
            return Optional.empty();
        }
        String stretches = curing.stream()
                .map(c -> road.format(c.range()) + " until " + TIME.format(roundUpToMinute(c.until())))
                .collect(Collectors.joining("; "));
        return Optional.of(layerBelow + " is still curing (" + wait.toHours()
                + (wait.toHours() == 1 ? " hour" : " hours") + " after approval): " + stretches);
    }

    /** Times are shown to the minute, and must never be earlier than the real moment. */
    private static Instant roundUpToMinute(Instant at) {
        Instant minute = at.truncatedTo(ChronoUnit.MINUTES);
        return minute.equals(at) ? at : minute.plus(1, ChronoUnit.MINUTES);
    }
}
