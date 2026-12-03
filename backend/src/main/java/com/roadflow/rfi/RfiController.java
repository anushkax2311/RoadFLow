package com.roadflow.rfi;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** One endpoint per action. There is deliberately no "set status" endpoint. */
@RestController
@RequestMapping("/api/rfis")
public class RfiController {

    record CreateRequest(@NotBlank String packageCode, @NotBlank String layerCode,
            @NotBlank String from, @NotBlank String to, boolean submit) {}

    record EditRequest(@NotNull Long version, @NotBlank String from, @NotBlank String to) {}

    record VersionRequest(@NotNull Long version) {}

    record ScheduleRequest(@NotNull Long version, @NotNull OffsetDateTime scheduledFor) {}

    record RejectRequest(@NotNull Long version, String category, @NotBlank String note) {}

    record PartialRequest(@NotNull Long version, @NotBlank String from, @NotBlank String to,
            String category, @NotBlank String note) {}

    record RevokeRequest(@NotNull Long version, @NotBlank String note) {}

    private final RfiService service;

    public RfiController(RfiService service) {
        this.service = service;
    }

    @GetMapping
    List<RevisionView> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String packageCode,
            @RequestParam(required = false) Status status) {
        return service.list(userId(jwt), packageCode, status);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RevisionView create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequest body) {
        return service.create(userId(jwt), body.packageCode(), body.layerCode(),
                body.from(), body.to(), body.submit());
    }

    @GetMapping("/revisions/{id}")
    RevisionView get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.get(userId(jwt), id);
    }

    @GetMapping("/revisions/{id}/history")
    List<AuditEntry> history(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.history(userId(jwt), id);
    }

    @PutMapping("/revisions/{id}")
    RevisionView edit(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody EditRequest body) {
        return service.editDraft(userId(jwt), id, body.version(), body.from(), body.to());
    }

    @PostMapping("/revisions/{id}/submit")
    RevisionView submit(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody VersionRequest body) {
        return service.submit(userId(jwt), id, body.version());
    }

    @PostMapping("/revisions/{id}/revise")
    RevisionView revise(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody VersionRequest body) {
        return service.revise(userId(jwt), id, body.version());
    }

    @PostMapping("/revisions/{id}/schedule")
    RevisionView schedule(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody ScheduleRequest body) {
        return service.schedule(userId(jwt), id, body.version(), body.scheduledFor());
    }

    @PostMapping("/revisions/{id}/inspect")
    RevisionView inspect(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody VersionRequest body) {
        return service.inspect(userId(jwt), id, body.version());
    }

    @PostMapping("/revisions/{id}/approve")
    RevisionView approve(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody VersionRequest body) {
        return service.approve(userId(jwt), id, body.version());
    }

    @PostMapping("/revisions/{id}/reject")
    RevisionView reject(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody RejectRequest body) {
        return service.reject(userId(jwt), id, body.version(), body.category(), body.note());
    }

    @PostMapping("/revisions/{id}/partial-approve")
    PartialResult partlyApprove(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody PartialRequest body) {
        return service.partlyApprove(userId(jwt), id, body.version(), body.from(), body.to(),
                body.category(), body.note());
    }

    @PostMapping("/revisions/{id}/revoke")
    RevisionView revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody RevokeRequest body) {
        return service.revoke(userId(jwt), id, body.version(), body.note());
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
