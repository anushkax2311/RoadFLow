package com.roadflow.admin;

import com.roadflow.admin.AdminViews.ChangeView;
import com.roadflow.admin.AdminViews.SetupView;
import com.roadflow.admin.AdminViews.UserView;
import com.roadflow.rfi.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    record NewUser(@NotBlank String username, @NotBlank String fullName, @NotNull Role role,
            @NotBlank String password) {}

    record UserChange(@NotBlank String fullName, @NotNull Role role, @NotNull Boolean active) {}

    record NewPassword(@NotBlank String password) {}

    record CodeAndName(@NotBlank String code, @NotBlank String name) {}

    record Name(@NotBlank String name) {}

    record Order(@NotEmpty List<String> codes) {}

    record MinimumLength(@NotNull Integer metres) {}

    record CuringTime(@NotNull Integer hours) {}

    record Realignment(String jumpAt, String backTo) {}

    private final AdminService service;

    public AdminController(AdminService service) {
        this.service = service;
    }

    @GetMapping("/users")
    List<UserView> users(@AuthenticationPrincipal Jwt jwt) {
        return service.listUsers(userId(jwt));
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    UserView createUser(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody NewUser body) {
        return service.createUser(userId(jwt), body.username(), body.fullName(), body.role(),
                body.password());
    }

    @PutMapping("/users/{id}")
    UserView updateUser(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody UserChange body) {
        return service.updateUser(userId(jwt), id, body.fullName(), body.role(), body.active());
    }

    @PostMapping("/users/{id}/password")
    UserView resetPassword(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @Valid @RequestBody NewPassword body) {
        return service.resetPassword(userId(jwt), id, body.password());
    }

    @GetMapping("/setup")
    SetupView setup(@AuthenticationPrincipal Jwt jwt) {
        return service.setup(userId(jwt));
    }

    @PostMapping("/packages")
    @ResponseStatus(HttpStatus.CREATED)
    SetupView createPackage(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CodeAndName body) {
        return service.createPackage(userId(jwt), body.code(), body.name());
    }

    @PutMapping("/packages/{code}")
    SetupView renamePackage(@AuthenticationPrincipal Jwt jwt, @PathVariable String code,
            @Valid @RequestBody Name body) {
        return service.renamePackage(userId(jwt), code, body.name());
    }

    @PutMapping("/packages/{code}/realignment")
    SetupView realignment(@AuthenticationPrincipal Jwt jwt, @PathVariable String code,
            @Valid @RequestBody Realignment body) {
        return service.setRealignment(userId(jwt), code, body.jumpAt(), body.backTo());
    }

    @PostMapping("/layers")
    @ResponseStatus(HttpStatus.CREATED)
    SetupView createLayer(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CodeAndName body) {
        return service.createLayer(userId(jwt), body.code(), body.name());
    }

    @PutMapping("/layers/{code}")
    SetupView renameLayer(@AuthenticationPrincipal Jwt jwt, @PathVariable String code,
            @Valid @RequestBody Name body) {
        return service.renameLayer(userId(jwt), code, body.name());
    }

    @PutMapping("/layer-order")
    SetupView reorder(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Order body) {
        return service.reorderLayers(userId(jwt), body.codes());
    }

    @PutMapping("/minimum-length")
    SetupView minimumLength(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody MinimumLength body) {
        return service.setMinimumLength(userId(jwt), body.metres());
    }

    @PutMapping("/layers/{code}/curing")
    SetupView curing(@AuthenticationPrincipal Jwt jwt, @PathVariable String code,
            @Valid @RequestBody CuringTime body) {
        return service.setCuringTime(userId(jwt), code, body.hours());
    }

    @GetMapping("/changes")
    List<ChangeView> changes(@AuthenticationPrincipal Jwt jwt) {
        return service.changes(userId(jwt));
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
