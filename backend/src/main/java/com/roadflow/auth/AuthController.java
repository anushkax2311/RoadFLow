package com.roadflow.auth;

import com.roadflow.db.Db;
import com.roadflow.error.AppException;
import com.roadflow.rfi.Actor;
import com.roadflow.rfi.RfiService;
import com.roadflow.rfi.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

    record LoginRequest(@NotBlank String username, @NotBlank String password) {}

    record LoginResponse(String token, Actor user) {}

    private record Account(Actor actor, String passwordHash) {}

    private final Db db;
    private final RfiService service;
    private final PasswordEncoder passwords;
    private final JwtEncoder tokens;
    private final Clock clock;

    public AuthController(Db db, RfiService service, PasswordEncoder passwords,
            JwtEncoder tokens, Clock clock) {
        this.db = db;
        this.service = service;
        this.passwords = passwords;
        this.tokens = tokens;
        this.clock = clock;
    }

    @PostMapping("/api/auth/login")
    LoginResponse login(@Valid @RequestBody LoginRequest body) {
        Account account = db.queryOne(
                        "SELECT id, full_name, role, password_hash FROM app_user "
                                + "WHERE username = ? AND active",
                        row -> new Account(
                                new Actor(row.getLong("id"), row.getString("full_name"),
                                        Role.valueOf(row.getString("role"))),
                                row.getString("password_hash")),
                        body.username())
                .filter(a -> passwords.matches(body.password(), a.passwordHash()))
                .orElseThrow(() -> AppException.unauthorized("Wrong username or password"));

        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(Long.toString(account.actor().id()))
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofHours(12)))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = tokens.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new LoginResponse(token, account.actor());
    }

    @GetMapping("/api/me")
    Actor me(@AuthenticationPrincipal Jwt jwt) {
        return service.actor(Long.parseLong(jwt.getSubject()));
    }
}
