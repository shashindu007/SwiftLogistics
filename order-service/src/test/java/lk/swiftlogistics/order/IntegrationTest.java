package lk.swiftlogistics.order;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/** Starts the whole service with a real PostgreSQL. All test classes share one service and one database. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "JWT_SECRET=only-for-tests-only-for-tests-only-for-tests",
        "OPERATOR_EMAIL=" + IntegrationTest.OPERATOR_EMAIL,
        "OPERATOR_PASSWORD=" + IntegrationTest.OPERATOR_PASSWORD
})
@AutoConfigureMockMvc
@Import({TestContainers.class, TestUsers.class})
public @interface IntegrationTest {

    String OPERATOR_EMAIL = "operator@test.lk";
    String OPERATOR_PASSWORD = "operator-password";
}
