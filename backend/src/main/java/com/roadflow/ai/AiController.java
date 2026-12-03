package com.roadflow.ai;

import com.roadflow.dashboard.DashboardService;
import com.roadflow.dashboard.ReportViews.RejectionInsights;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AiController {

    public record ExplainRequest(String text) {}

    public record AskRequest(String question) {}

    public record DraftRequest(String text) {}

    private final AiService ai;
    private final AskService ask;
    private final DraftParser drafts;
    private final DashboardService dashboard;

    public AiController(AiService ai, AskService ask, DraftParser drafts,
            DashboardService dashboard) {
        this.ai = ai;
        this.ask = ask;
        this.drafts = drafts;
        this.dashboard = dashboard;
    }

    /** Questions about the dashboard. Same access as the dashboard itself. */
    @PostMapping("/api/ai/ask")
    AskService.Answer ask(@AuthenticationPrincipal Jwt jwt, @RequestBody AskRequest request) {
        return ask.ask(Long.parseLong(jwt.getSubject()), request.question());
    }

    /** Fills in the fields of a new RFI from a sentence. Saves nothing. */
    @PostMapping("/api/ai/rfi-draft")
    DraftParser.Draft rfiDraft(@RequestBody DraftRequest request) {
        return drafts.extract(request.text(), dashboard.packageCodes(),
                dashboard.layerNames());
    }

    /** A note on rejection reasons and trends, once there is enough history. */
    @GetMapping("/api/ai/rejection-summary")
    Map<String, String> rejectionSummary(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String packageCode) {
        RejectionInsights insights = dashboard.rejections(
                Long.parseLong(jwt.getSubject()), packageCode);
        return Map.of("text", ai.summariseRejections(insights, 5));
    }

    /** Lets the page hide the AI buttons when no key is set. */
    @GetMapping("/api/ai/status")
    Map<String, Object> status() {
        return Map.of("enabled", ai.enabled());
    }

    @PostMapping("/api/ai/explain")
    Map<String, String> explain(@RequestBody ExplainRequest request) {
        return Map.of("text", ai.explain(request.text()));
    }

    /** Same access check as the PDF: the caller must be allowed to see the package. */
    @GetMapping("/api/ai/weekly-summary")
    Map<String, String> weeklySummary(@AuthenticationPrincipal Jwt jwt,
            @RequestParam String packageCode,
            @RequestParam(required = false) String weekEnding) {
        var report = dashboard.weekly(Long.parseLong(jwt.getSubject()), packageCode, weekEnding);
        return Map.of("text", ai.summarise(report));
    }
}
