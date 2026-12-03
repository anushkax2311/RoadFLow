package com.roadflow.dashboard;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DashboardController {

    record PlanRequest(@NotBlank @Size(max = 200_000) String csv) {}

    private final DashboardService service;

    public DashboardController(DashboardService service) {
        this.service = service;
    }

    @GetMapping("/api/dashboard/strip")
    DashboardViews.StripView strip(@AuthenticationPrincipal Jwt jwt,
            @RequestParam String packageCode) {
        return service.strip(userId(jwt), packageCode);
    }

    @GetMapping("/api/dashboard/progress")
    DashboardViews.ProgressView progress(@AuthenticationPrincipal Jwt jwt,
            @RequestParam String packageCode) {
        return service.progress(userId(jwt), packageCode);
    }

    @GetMapping("/api/dashboard/stuck")
    DashboardViews.StuckView stuck(@AuthenticationPrincipal Jwt jwt,
            @RequestParam String packageCode) {
        return service.stuck(userId(jwt), packageCode);
    }

    @GetMapping("/api/dashboard/km")
    ReportViews.OnDateView onDate(@AuthenticationPrincipal Jwt jwt,
            @RequestParam String packageCode, @RequestParam String date) {
        return service.onDate(userId(jwt), packageCode, date);
    }

    @GetMapping("/api/dashboard/rejections")
    ReportViews.RejectionInsights rejections(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String packageCode) {
        return service.rejections(userId(jwt), packageCode);
    }

    @PostMapping("/api/plan")
    DashboardViews.PlanUploadResult uploadPlan(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody PlanRequest body) {
        return service.uploadPlan(userId(jwt), body.csv());
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
