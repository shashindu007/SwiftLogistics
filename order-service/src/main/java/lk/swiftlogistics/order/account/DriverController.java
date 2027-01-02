package lk.swiftlogistics.order.account;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Only operators can call this. The rule is in SecurityConfig. */
@RestController
@RequestMapping("/api/v1/drivers")
class DriverController {

    private final AccountService accounts;

    DriverController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    List<Account> listDrivers() {
        return accounts.listDrivers();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Account createDriver(@Valid @RequestBody NewAccountRequest request) {
        return accounts.create(request.email(), request.name(), request.password(), Role.DRIVER);
    }
}
