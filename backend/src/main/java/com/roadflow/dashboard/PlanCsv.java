package com.roadflow.dashboard;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Reads the monthly plan file: package,layer,month,planned_km */
public final class PlanCsv {

    public static final String HEADER = "package,layer,month,planned_km";
    private static final int MAX_ROWS = 2000;
    private static final Pattern KM = Pattern.compile("\\d{1,3}(\\.\\d{1,3})?");

    public record Row(int line, String packageCode, String layer, YearMonth month, BigDecimal km) {}

    /** Either every row is good, or {@code errors} explains what to fix. */
    public record Result(List<Row> rows, List<String> errors) {}

    private PlanCsv() {}

    public static Result parse(String text) {
        List<Row> rows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        // Excel puts an invisible marker at the start of UTF-8 files.
        String clean = text == null ? "" : text.replace("﻿", "");
        List<String> lines = clean.lines().toList();
        if (lines.isEmpty() || !lines.get(0).replace(" ", "").equalsIgnoreCase(HEADER)) {
            return new Result(List.of(), List.of("Line 1 must be: " + HEADER));
        }
        if (lines.size() - 1 > MAX_ROWS) {
            return new Result(List.of(), List.of("The file has more than " + MAX_ROWS + " rows"));
        }
        Set<String> seen = new HashSet<>();
        for (int i = 1; i < lines.size(); i++) {
            int line = i + 1;
            if (lines.get(i).isBlank()) {
                continue;
            }
            String[] cells = lines.get(i).split(",", -1);
            if (cells.length != 4) {
                errors.add("Line " + line + ": expected 4 values");
                continue;
            }
            String packageCode = cells[0].trim().toUpperCase();
            String layer = cells[1].trim();
            YearMonth month = null;
            try {
                month = YearMonth.parse(cells[2].trim());
            } catch (DateTimeParseException e) {
                errors.add("Line " + line + ": month must look like 2026-12");
            }
            String km = cells[3].trim();
            if (!KM.matcher(km).matches()) {
                errors.add("Line " + line
                        + ": planned_km must be a number such as 1.5, with up to 3 decimals");
            } else if (month != null) {
                if (!seen.add(packageCode + "|" + layer.toUpperCase() + "|" + month)) {
                    errors.add("Line " + line + ": repeats an earlier package, layer and month");
                }
                rows.add(new Row(line, packageCode, layer, month, new BigDecimal(km)));
            }
        }
        if (rows.isEmpty() && errors.isEmpty()) {
            errors.add("The file has no rows");
        }
        return errors.isEmpty()
                ? new Result(List.copyOf(rows), List.of())
                : new Result(List.of(), List.copyOf(errors));
    }
}
