package com.roadflow.report;

import com.roadflow.dashboard.DashboardViews.StuckStretch;
import com.roadflow.dashboard.DashboardViews.WaitingRfi;
import com.roadflow.dashboard.ReportViews.WeekLayer;
import com.roadflow.dashboard.ReportViews.WeeklyReport;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

/** Draws the weekly report as an A4 PDF. */
public final class PdfReport {

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private PdfReport() {}

    public static byte[] render(WeeklyReport r) {
        return render(r, null);
    }

    /** {@code aiSummary}, when given, is printed first and labelled as written by AI. */
    public static byte[] render(WeeklyReport r, String aiSummary) {
        try (PDDocument document = new PDDocument()) {
            try (Writer page = new Writer(document)) {
                page.line("Weekly progress report: " + r.packageCode(), true, 16);
                page.line(r.packageName() + "  |  " + date(r.from()) + " to " + date(r.to()),
                        false, 10);
                page.line("Generated on " + date(r.generatedOn()), false, 10);

                if (aiSummary != null && !aiSummary.isBlank()) {
                    page.heading("Summary (written by AI from the figures below)");
                    page.line(printable(aiSummary), false, 10);
                }

                page.heading("Activity during the week");
                page.line("RFIs submitted: " + r.submitted() + "    Approved: " + r.approved()
                        + "    Partly approved: " + r.partlyApproved()
                        + "    Rejected: " + r.rejected(), false, 10);

                page.heading("Progress by layer at " + date(r.to()));
                page.table(new String[] {"Layer", "Change, km", "Approved, km", "Planned, km",
                        "Schedule"}, new float[] {135, 75, 90, 90, 105},
                        r.layers().stream().map(PdfReport::row).toList());

                page.heading("Rejected during the week");
                if (r.rejections().isEmpty()) {
                    page.line("None.", false, 10);
                } else {
                    page.table(new String[] {"RFI", "Stretch", "Reason"},
                            new float[] {125, 140, 230},
                            r.rejections().stream().map(x -> new String[] {
                                    x.reference(), x.stretch(), x.reason()}).toList());
                }

                page.heading("Approvals revoked during the week");
                if (r.revocations().isEmpty()) {
                    page.line("None.", false, 10);
                } else {
                    page.table(new String[] {"RFI", "Stretch", "Reason"},
                            new float[] {125, 140, 230},
                            r.revocations().stream().map(x -> new String[] {
                                    x.reference(), x.stretch(), x.reason()}).toList());
                }

                page.heading("Stuck stretches on " + date(r.generatedOn()));
                if (r.stuck().stretches().isEmpty()) {
                    page.line("None.", false, 10);
                } else {
                    page.table(new String[] {"Stretch", "Waiting for", "Approved layer", "Days"},
                            new float[] {180, 130, 130, 55},
                            r.stuck().stretches().stream().map(PdfReport::row).toList());
                }

                page.heading("RFIs waiting over 48 hours on " + date(r.generatedOn()));
                if (r.stuck().waiting().isEmpty()) {
                    page.line("None.", false, 10);
                } else {
                    page.table(new String[] {"RFI", "Stretch", "Status", "Hours"},
                            new float[] {150, 170, 120, 55},
                            r.stuck().waiting().stream().map(PdfReport::row).toList());
                }
            }
            numberPages(document);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not create the PDF", e);
        }
    }

    /** The standard PDF font cannot draw every character; swap those for a question mark. */
    static String printable(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.replaceAll("\\s+", " ").strip().toCharArray()) {
            try {
                Writer.NORMAL.encode(String.valueOf(c));
                out.append(c);
            } catch (IOException | IllegalArgumentException e) {
                out.append('?');
            }
        }
        return out.toString();
    }

    private static String[] row(WeekLayer l) {
        String schedule = l.daysBehind() == null ? "No plan"
                : l.daysBehind() == 0 ? "On or ahead"
                : l.daysBehind() + (l.daysBehind() == 1 ? " day behind" : " days behind");
        return new String[] {l.name(), km(l.addedKm()), km(l.actualKm()),
                l.plannedKm() == null ? "-" : km(l.plannedKm()), schedule};
    }

    private static String[] row(StuckStretch s) {
        return new String[] {s.from() + " to " + s.to(), s.waitingLayer(), s.approvedLayer(),
                String.valueOf(s.days())};
    }

    private static String[] row(WaitingRfi w) {
        return new String[] {w.reference(), w.from() + " to " + w.to(), w.status(),
                String.valueOf(w.hours())};
    }

    private static String km(double value) {
        return String.format(Locale.ENGLISH, "%.3f", value);
    }

    private static String date(LocalDate value) {
        return DATE.format(value);
    }

    private static void numberPages(PDDocument document) throws IOException {
        int total = document.getNumberOfPages();
        for (int i = 0; i < total; i++) {
            try (PDPageContentStream content = new PDPageContentStream(document,
                    document.getPage(i), PDPageContentStream.AppendMode.APPEND, true, true)) {
                content.beginText();
                content.setFont(PDType1Font.HELVETICA, 8);
                content.newLineAtOffset(50, 30);
                content.showText("RoadFlow  |  Page " + (i + 1) + " of " + total);
                content.endText();
            }
        }
    }

    /** Writes down the page and starts a new one when it is full. */
    private static final class Writer implements AutoCloseable {
        private static final float LEFT = 50;
        private static final float BOTTOM = 55;
        private static final int MAX_CELL_LINES = 8;
        private static final PDFont NORMAL = PDType1Font.HELVETICA;
        private static final PDFont BOLD = PDType1Font.HELVETICA_BOLD;

        private final PDDocument document;
        private PDPageContentStream content;
        private float y;

        Writer(PDDocument document) throws IOException {
            this.document = document;
            newPage();
        }

        private void newPage() throws IOException {
            close();
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            content = new PDPageContentStream(document, page);
            y = PDRectangle.A4.getHeight() - 55;
        }

        private void ensure(float height) throws IOException {
            if (y - height < BOTTOM) {
                newPage();
            }
        }

        private void text(float x, String value, PDFont font, float size) throws IOException {
            content.beginText();
            content.setFont(font, size);
            content.newLineAtOffset(x, y);
            content.showText(value);
            content.endText();
        }

        void line(String value, boolean bold, float size) throws IOException {
            PDFont font = bold ? BOLD : NORMAL;
            for (String part : wrap(value, font, size, 495)) {
                ensure(size * 1.6f);
                text(LEFT, part, font, size);
                y -= size * 1.6f;
            }
        }

        void heading(String value) throws IOException {
            y -= 10;
            ensure(70); // keeps a heading with the start of what follows
            line(value, true, 12);
        }

        void table(String[] headers, float[] widths, List<String[]> rows) throws IOException {
            tableRow(headers, widths, BOLD);
            for (String[] row : rows) {
                if (y - height(row, widths) < BOTTOM) {
                    newPage();
                    tableRow(headers, widths, BOLD);
                }
                tableRow(row, widths, NORMAL);
            }
        }

        private float height(String[] cells, float[] widths) throws IOException {
            int lines = 1;
            for (int i = 0; i < cells.length; i++) {
                lines = Math.max(lines, wrap(cells[i], NORMAL, 9, widths[i] - 6).size());
            }
            return lines * 12 + 5;
        }

        private void tableRow(String[] cells, float[] widths, PDFont font) throws IOException {
            float rowHeight = height(cells, widths);
            ensure(rowHeight);
            float top = y;
            float x = LEFT;
            for (int i = 0; i < cells.length; i++) {
                y = top;
                for (String part : wrap(cells[i], font, 9, widths[i] - 6)) {
                    text(x, part, font, 9);
                    y -= 12;
                }
                x += widths[i];
            }
            y = top - rowHeight;
            content.setStrokingColor(0.8f);
            content.moveTo(LEFT, y + 11);
            content.lineTo(x, y + 11);
            content.stroke();
        }

        /** Splits text to fit a width, breaking long words if it has to. */
        private static List<String> wrap(String value, PDFont font, float size, float width)
                throws IOException {
            List<String> lines = new ArrayList<>();
            StringBuilder line = new StringBuilder();
            for (String word : printable(value, font).split(" ")) {
                String candidate = line.isEmpty() ? word : line + " " + word;
                if (fits(candidate, font, size, width)) {
                    line = new StringBuilder(candidate);
                    continue;
                }
                if (!line.isEmpty()) {
                    lines.add(line.toString());
                    line = new StringBuilder();
                }
                for (char c : word.toCharArray()) {
                    if (!fits(line.toString() + c, font, size, width)) {
                        lines.add(line.toString());
                        line = new StringBuilder();
                    }
                    line.append(c);
                }
            }
            lines.add(line.toString());
            if (lines.size() > MAX_CELL_LINES) {
                lines = new ArrayList<>(lines.subList(0, MAX_CELL_LINES));
                lines.set(MAX_CELL_LINES - 1, "...");
            }
            return lines;
        }

        private static boolean fits(String value, PDFont font, float size, float width)
                throws IOException {
            return font.getStringWidth(value) / 1000 * size <= width;
        }

        /** The built-in fonts cover Western characters only; others are shown as "?". */
        private static String printable(String value, PDFont font) {
            StringBuilder out = new StringBuilder();
            (value == null ? "" : value).codePoints().forEach(code -> {
                if (Character.isWhitespace(code)) {
                    out.append(' ');
                    return;
                }
                String c = new String(Character.toChars(code));
                try {
                    font.encode(c);
                    out.append(c);
                } catch (IOException | IllegalArgumentException e) {
                    out.append('?');
                }
            });
            return out.toString();
        }

        @Override
        public void close() throws IOException {
            if (content != null) {
                content.close();
                content = null;
            }
        }
    }
}
