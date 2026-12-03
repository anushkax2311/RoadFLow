package com.roadflow.report;

import com.roadflow.ai.AiService;
import com.roadflow.dashboard.DashboardService;
import com.roadflow.dashboard.ReportViews.WeeklyReport;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReportController {

    private final DashboardService service;
    private final AiService ai;

    public ReportController(DashboardService service, AiService ai) {
        this.service = service;
        this.ai = ai;
    }

    @GetMapping("/api/reports/weekly")
    ResponseEntity<byte[]> weekly(@AuthenticationPrincipal Jwt jwt,
            @RequestParam String packageCode,
            @RequestParam(required = false) String weekEnding,
            @RequestParam(defaultValue = "false") boolean aiSummary) {
        WeeklyReport report = service.weekly(
                Long.parseLong(jwt.getSubject()), packageCode, weekEnding);
        String name = "roadflow-" + report.packageCode() + "-week-" + report.to() + ".pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(name).build().toString())
                .body(PdfReport.render(report, aiSummary ? ai.summarise(report) : null));
    }
}
