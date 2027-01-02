package lk.swiftlogistics.order.account;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class AccountService {

    private static final int MIN_PASSWORD_LENGTH = 10;
    /** bcrypt reads only the first 72 bytes of a password. */
    private static final int MAX_PASSWORD_BYTES = 72;

    private final AccountRepository accounts;
    private final PasswordEncoder passwordEncoder;
    private final String hashForUnknownEmail;

    AccountService(AccountRepository accounts, PasswordEncoder passwordEncoder) {
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
        this.hashForUnknownEmail = passwordEncoder.encode("nobody has this password");
    }

    Account create(String email, String name, String password, Role role) {
        checkPasswordRules(password);
        return accounts.insert(lowerCase(email), name, passwordEncoder.encode(password), role)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "This email is already used"));
    }

    Account login(String email, String password) {
        // An unknown email also needs a slow password check. Otherwise the fast answer shows which emails exist.
        String hash = accounts.findPasswordHash(lowerCase(email)).orElse(hashForUnknownEmail);
        boolean correct = passwordEncoder.matches(password, hash);
        return accounts.findByEmail(lowerCase(email))
                .filter(account -> correct)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Wrong email or password"));
    }

    Account get(UUID id) {
        return accounts.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please log in"));
    }

    List<Account> listDrivers() {
        return accounts.findByRole(Role.DRIVER);
    }

    boolean operatorExists() {
        return accounts.operatorExists();
    }

    private void checkPasswordRules(String password) {
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The password needs at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The password is too long");
        }
    }

    private String lowerCase(String email) {
        return email.toLowerCase(Locale.ROOT);
    }
}
