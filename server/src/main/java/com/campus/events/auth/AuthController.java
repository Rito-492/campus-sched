package com.campus.events.auth;

import com.campus.events.contract.Actor;
import com.campus.events.contract.LoginInput;
import com.campus.events.contract.PasswordChange;
import com.campus.events.contract.ProfileUpdate;
import com.campus.events.foundation.CanonicalJson;
import com.campus.events.foundation.CommandExecutor;
import com.campus.events.foundation.Responses;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final SessionService sessions;
    private final AccountRepository accounts;
    private final UserService users;
    private final CommandExecutor commands;
    private final CanonicalJson json;
    public AuthController(SessionService sessions, AccountRepository accounts, UserService users,
                          CommandExecutor commands, CanonicalJson json) {
        this.sessions = sessions; this.accounts = accounts; this.users = users; this.commands = commands; this.json = json;
    }
    @PostMapping("/login") public ResponseEntity<Object> login(@Valid @RequestBody LoginInput input) {
        return Responses.http(Responses.success(200, sessions.login(input)));
    }
    @GetMapping("/me") public ResponseEntity<Object> me(@AuthenticationPrincipal Actor actor) {
        return Responses.http(Responses.success(200, accounts.get(actor.id(), false)));
    }
    @PatchMapping("/me/profile") public ResponseEntity<Object> profile(@AuthenticationPrincipal Actor actor,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody ProfileUpdate input) {
        return Responses.http(commands.execute(actor, key, "PATCH /api/v1/auth/me/profile", json.write(input),
                () -> Responses.success(200, users.renameSelf(actor, input.displayName()))));
    }
    @PatchMapping("/me/password") public ResponseEntity<Object> password(@AuthenticationPrincipal Actor actor,
            @RequestHeader("Authorization") String header,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody PasswordChange input) {
        return Responses.http(commands.execute(actor, key, "PATCH /api/v1/auth/me/password", "{}",
                () -> { users.changePassword(actor, input.currentPassword(), input.newPassword(), header.substring(7));
                        return Responses.success(200, Map.of("ok", true)); }));
    }
    @PostMapping("/logout") public ResponseEntity<Object> logout(@RequestHeader("Authorization") String header) {
        sessions.logout(header.substring(7));
        return Responses.http(Responses.success(200, Map.of("ok", true)));
    }
}
