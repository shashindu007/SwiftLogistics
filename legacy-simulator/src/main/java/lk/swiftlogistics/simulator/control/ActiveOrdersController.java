package lk.swiftlogistics.simulator.control;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Not a part of the CMS, the WMS or the ROS. So it also answers while a system is switched to DOWN. */
@RestController
@RequestMapping("/simulator/orders")
class ActiveOrdersController {

    private final List<ActiveOrders> systems;

    ActiveOrdersController(List<ActiveOrders> systems) {
        this.systems = systems;
    }

    @GetMapping("/{system}")
    List<String> activeOrders(@PathVariable LegacySystem system) {
        return systems.stream()
                .filter(each -> each.system() == system)
                .flatMap(each -> each.activeOrderNumbers().stream())
                .toList();
    }
}
