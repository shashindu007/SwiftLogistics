package lk.swiftlogistics.order.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Only an operator can create other staff, so the first operator comes from the settings. */
@Component
class FirstOperator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FirstOperator.class);

    private final AccountService accounts;
    private final String email;
    private final String password;

    FirstOperator(AccountService accounts,
                  @Value("${OPERATOR_EMAIL:}") String email,
                  @Value("${OPERATOR_PASSWORD:}") String password) {
        this.accounts = accounts;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (accounts.operatorExists()) {
            return;
        }
        if (email.isBlank()) {
            log.warn("There is no operator account. Set OPERATOR_EMAIL and OPERATOR_PASSWORD to create one.");
            return;
        }
        accounts.create(email, "Operator", password, Role.OPERATOR);
        log.info("The first operator account was created.");
    }
}
