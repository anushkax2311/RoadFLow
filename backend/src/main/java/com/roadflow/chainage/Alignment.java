package com.roadflow.chainage;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How chainage is written along one package.
 *
 * <p>Everywhere else a position is the number of metres of road from the start of the package.
 * Where a road was realigned, the chainage written on it jumps back, for example from 14+600 to
 * 14+450, so the labels in between occur twice. Those are written with BK ("back", before the
 * jump) or AH ("ahead", after it). This class is the only place that knows the difference.
 *
 * @param jumpAt the chainage at which the jump happens, in metres; 0 if there is none
 * @param backTo the chainage that follows it
 */
public record Alignment(int jumpAt, int backTo) {

    /** Chainage that runs straight through. */
    public static final Alignment NONE = new Alignment(0, 0);

    private static final Pattern SUFFIXED =
            Pattern.compile("(.*?)\\s*(BK|AH)", Pattern.CASE_INSENSITIVE);

    public Alignment {
        if (!(jumpAt == 0 && backTo == 0) && !(backTo > 0 && backTo < jumpAt)) {
            throw new IllegalArgumentException(
                    "The chainage must jump back to a point after 0+000 and before the jump");
        }
    }

    /** Reads the {@code realign_at_m} and {@code realign_to_m} columns of a package. */
    public static Alignment read(ResultSet row) throws SQLException {
        int jumpAt = row.getInt("realign_at_m");
        return row.wasNull() ? NONE : new Alignment(jumpAt, row.getInt("realign_to_m"));
    }

    public boolean hasJump() {
        return jumpAt > 0;
    }

    /** The extra metres of road: how far the chainage goes back. */
    public int shift() {
        return jumpAt - backTo;
    }

    /** @return the position, in metres of road, of a written chainage */
    public int position(String label) {
        if (!hasJump()) {
            return Chainage.parse(label);
        }
        String text = label == null ? "" : label.trim();
        Matcher m = SUFFIXED.matcher(text);
        String side = null;
        if (m.matches()) {
            text = m.group(1);
            side = m.group(2).toUpperCase();
        }
        int chainage = Chainage.parse(text);
        String plain = Chainage.format(chainage);
        if (chainage >= backTo && chainage <= jumpAt) {
            if (side == null) {
                throw new IllegalArgumentException(plain + " occurs twice because " + describe()
                        + ". Write " + plain + " BK (before the jump) or " + plain
                        + " AH (after it)");
            }
            return side.equals("BK") ? chainage : chainage + shift();
        }
        boolean after = chainage > jumpAt;
        if (side != null && !side.equals(after ? "AH" : "BK")) {
            throw new IllegalArgumentException(plain + " is only found "
                    + (after ? "after" : "before") + " the jump, so it cannot be " + side);
        }
        return after ? chainage + shift() : chainage;
    }

    /** The label of the place where a stretch starts. */
    public String start(int position) {
        return label(position, false);
    }

    /** The label of the place where a stretch ends. */
    public String end(int position) {
        return label(position, true);
    }

    public Range parse(String from, String to) {
        return new Range(position(from), position(to));
    }

    public String format(Range range) {
        return start(range.from()) + " to " + end(range.to());
    }

    /** For example "the chainage jumps from 14+600 back to 14+450". */
    public String describe() {
        return "the chainage jumps from " + Chainage.format(jumpAt) + " back to "
                + Chainage.format(backTo);
    }

    private String label(int position, boolean isEnd) {
        if (!hasJump() || position < backTo) {
            return Chainage.format(position);
        }
        if (position > jumpAt + shift()) {
            return Chainage.format(position - shift());
        }
        // The jump itself has two names: a stretch ending there uses the one before it.
        if (position < jumpAt || position == jumpAt && isEnd) {
            return Chainage.format(position) + " BK";
        }
        return Chainage.format(position - shift()) + " AH";
    }
}
