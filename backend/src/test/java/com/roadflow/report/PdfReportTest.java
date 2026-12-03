package com.roadflow.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.roadflow.dashboard.DashboardViews.StuckStretch;
import com.roadflow.dashboard.DashboardViews.StuckView;
import com.roadflow.dashboard.ReportViews.Rejection;
import com.roadflow.dashboard.ReportViews.WeekLayer;
import com.roadflow.dashboard.ReportViews.WeeklyReport;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class PdfReportTest {

    private static WeeklyReport report(List<Rejection> rejections, List<StuckStretch> stuck) {
        LocalDate to = LocalDate.of(2026, 12, 1);
        return new WeeklyReport("PKG-1", "Package 1", to.minusDays(6), to, to, 4, 2, 1, 0,
                List.of(new WeekLayer("GSB", 0.3, 0.8, 2.065, 25),
                        new WeekLayer("BC", 0, 0, null, null)),
                rejections, List.of(new Rejection("PKG-1/GSB/0001", "10+000 to 10+500",
                        "Core test failed")), new StuckView(stuck, List.of()));
    }

    private static String text(byte[] pdf) throws IOException {
        try (PDDocument document = PDDocument.load(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    @Test
    void anAiSummaryIsPrintedFirstAndLabelled() throws IOException {
        String text = text(PdfReport.render(report(List.of(), List.of()),
                "GSB is behind plan.\nCost \u20b95 lakh."));
        assertTrue(text.contains("Summary (written by AI from the figures below)"), text);
        assertTrue(text.contains("GSB is behind plan. Cost ?5 lakh."), text);
        assertTrue(text.indexOf("Summary (written by AI") < text.indexOf("Activity during the week"));
        assertTrue(!text(PdfReport.render(report(List.of(), List.of()))).contains("written by AI"));
        assertTrue(!text(PdfReport.render(report(List.of(), List.of()), "  ")).contains("written by AI"));
    }

    @Test
    void containsTheFigures() throws IOException {
        String text = text(PdfReport.render(report(
                List.of(new Rejection("PKG-1/WMM/0001", "10+300 to 10+500", "Levels out")),
                List.of())));
        for (String expected : List.of("PKG-1", "25 Nov 2026 to 1 Dec 2026",
                "RFIs submitted: 4", "GSB 0.300 0.800 2.065 25 days behind",
                "BC 0.000 0.000 - No plan", "10+300 to 10+500", "Levels out", "Approvals revoked during the week",
                "Core test failed", "Page 1 of 1")) {
            assertTrue(text.contains(expected), expected + " missing from:\n" + text);
        }
    }

    @Test
    void copesWithUnsupportedCharactersAndLongText() throws IOException {
        String text = text(PdfReport.render(report(List.of(
                new Rejection("A", "B", "Density low गिट्टी\nsecond"),
                new Rejection("C", "D", "x".repeat(3000))), List.of())));
        assertTrue(text.contains("Density low ?"), text);
        assertTrue(text.contains("second"), text);
        assertTrue(text.contains("..."), text);
    }

    @Test
    void longListsRunOntoMorePagesWithoutLosingRows() throws IOException {
        List<StuckStretch> many = IntStream.range(0, 150)
                .mapToObj(i -> new StuckStretch("Subgrade", "GSB", i + "+000", i + "+100",
                        Instant.EPOCH, 40))
                .toList();
        byte[] pdf = PdfReport.render(report(List.of(), many));
        try (PDDocument document = PDDocument.load(pdf)) {
            assertTrue(document.getNumberOfPages() >= 3);
            String text = new PDFTextStripper().getText(document);
            assertEquals(150, text.lines().filter(l -> l.endsWith("GSB Subgrade 40")).count());
            assertTrue(text.contains("149+000 to 149+100"));
        }
    }
}
