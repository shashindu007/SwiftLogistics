package lk.swiftlogistics.simulator.wms;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Not a part of the WMS protocol. A person uses it to say: this package is on the vehicle now. */
@RestController
@RequestMapping("/simulator/wms/packages")
class WmsControlController {

    private final WmsPackages packages;

    WmsControlController(WmsPackages packages) {
        this.packages = packages;
    }

    @PostMapping("/{number}/load")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void load(@PathVariable String number) {
        packages.load(number);
    }

    @ExceptionHandler
    ProblemDetail refused(WmsRefusedException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }
}
