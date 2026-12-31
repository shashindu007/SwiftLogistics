package lk.swiftlogistics.order.security;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/** Creates the cookie that keeps a user logged in. The cookie holds a signed token (JWT). */
@Component
public class SessionCookie {

    static final String NAME = "session";
    static final String ISSUER = "swiftlogistics";
    static final String ROLE_CLAIM = "role";
    private static final Duration LIFETIME = Duration.ofHours(1);

    private final JwtEncoder jwtEncoder;

    SessionCookie(JwtEncoder jwtEncoder) {
        this.jwtEncoder = jwtEncoder;
    }

    public ResponseCookie create(UUID userId, String role) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(userId.toString())
                .claim(ROLE_CLAIM, role)
                .issuedAt(now)
                .expiresAt(now.plus(LIFETIME))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return cookie(token, LIFETIME);
    }

    public ResponseCookie delete() {
        return cookie("", Duration.ZERO);
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)      // scripts in the page cannot read it
                .secure(true)        // sent only over HTTPS (browsers also allow localhost)
                .sameSite("Strict")  // not sent when another website starts the request
                .path("/")
                .maxAge(maxAge)
                .build();
    }
}
