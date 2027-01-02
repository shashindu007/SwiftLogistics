package lk.swiftlogistics.order.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Locale;
import java.util.UUID;
import lk.swiftlogistics.order.limits.Limit;
import lk.swiftlogistics.order.limits.RequestLimits;
import lk.swiftlogistics.order.security.SessionCookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final AccountService accounts;
    private final SessionCookie sessionCookie;
    private final RequestLimits limits;

    AuthController(AccountService accounts, SessionCookie sessionCookie, RequestLimits limits) {
        this.accounts = accounts;
        this.sessionCookie = sessionCookie;
        this.limits = limits;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    Account register(@Valid @RequestBody NewAccountRequest request, HttpServletRequest http) {
        limits.check(Limit.VISITOR, http.getRemoteAddr());
        return accounts.create(request.email(), request.name(), request.password(), Role.CLIENT);
    }

    /**
     * The limits come first, because the password check is slow on purpose. The email counts only together with the
     * address of the visitor. Otherwise anybody could lock out another user with wrong passwords.
     */
    @PostMapping("/login")
    ResponseEntity<Account> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        limits.check(Limit.VISITOR, http.getRemoteAddr());
        limits.check(Limit.LOGIN, request.email().toLowerCase(Locale.ROOT) + " " + http.getRemoteAddr());
        Account account = accounts.login(request.email(), request.password());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sessionCookie.create(account.id(), account.role().name()).toString())
                .body(account);
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout() {
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, sessionCookie.delete().toString())
                .build();
    }

    @GetMapping("/me")
    Account me(@AuthenticationPrincipal Jwt session) {
        return accounts.get(UUID.fromString(session.getSubject()));
    }
}
