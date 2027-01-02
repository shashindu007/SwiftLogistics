package lk.swiftlogistics.simulator;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

/** Starts the simulator on free ports. All test classes share one simulator. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"wms.port=0", "wms.ready-after=500ms", "ros.api-key=test-key", "simulator.slow-for=1s"})
@AutoConfigureMockMvc
public @interface SimulatorTest {
}
