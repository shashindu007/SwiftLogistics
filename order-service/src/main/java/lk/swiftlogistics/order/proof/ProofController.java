package lk.swiftlogistics.order.proof;

import jakarta.servlet.http.HttpServletRequest;
import java.io.InputStream;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The roles are in SecurityConfig: a driver saves a picture, a client or an operator opens it. */
@RestController
@RequestMapping("/api/v1")
class ProofController {

    private final Proofs proofs;

    ProofController(Proofs proofs) {
        this.proofs = proofs;
    }

    /** The content of the request is the picture itself. It is checked before the database is asked. */
    @PutMapping("/driver/stops/{orderId}/proof")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void save(@AuthenticationPrincipal Jwt session, @PathVariable UUID orderId, InputStream file) {
        proofs.save(userId(session), orderId, PictureCheck.read(file));
    }

    /** Spring Security adds "nosniff", so a browser never reads the picture as something else. */
    @GetMapping("/orders/{id}/proof")
    ResponseEntity<byte[]> get(@AuthenticationPrincipal Jwt session, HttpServletRequest http, @PathVariable UUID id) {
        Picture picture = proofs.get(id, userId(session), http.isUserInRole("OPERATOR"));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(picture.contentType())).body(picture.content());
    }

    private UUID userId(Jwt session) {
        return UUID.fromString(session.getSubject());
    }
}
