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
        "JWT_SECRET=" + IntegrationTest.JWT_SECRET,
        "OPERATOR_EMAIL=" + IntegrationTest.OPERATOR_EMAIL,
        "OPERATOR_PASSWORD=" + IntegrationTest.OPERATOR_PASSWORD,
        // The .env file of a developer can switch it on.
        "DEMO_ENABLED=false",
        // A period never ends during the tests. So a test cannot fail because a new period starts in the middle of it.
        "limits.visitor.period=1000d",
        "limits.login.period=1000d",
        "limits.order.period=1000d"
})
@AutoConfigureMockMvc
@Import({TestContainers.class, TestUsers.class, TestRoutes.class})
public @interface IntegrationTest {

    String JWT_SECRET = "only-for-tests-only-for-tests-only-for-tests";
    String OPERATOR_EMAIL = "operator@test.lk";
    String OPERATOR_PASSWORD = "operator-password";
}
