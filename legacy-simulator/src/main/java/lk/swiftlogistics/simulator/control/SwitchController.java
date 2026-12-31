package lk.swiftlogistics.simulator.control;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Not a part of the CMS, the WMS or the ROS. A person or a test uses it, for example PUT /simulator/switches/WMS/DOWN. */
@RestController
@RequestMapping("/simulator/switches")
class SwitchController {

    private final Switches switches;

    SwitchController(Switches switches) {
        this.switches = switches;
    }

    @GetMapping
    Map<LegacySystem, FailureMode> all() {
        return switches.all();
    }

    @PutMapping("/{system}/{mode}")
    Map<LegacySystem, FailureMode> set(@PathVariable LegacySystem system, @PathVariable FailureMode mode) {
        switches.set(system, mode);
        return switches.all();
    }
}
