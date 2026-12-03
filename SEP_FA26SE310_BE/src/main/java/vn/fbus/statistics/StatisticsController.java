package vn.fbus.statistics;

import org.springframework.web.bind.annotation.*;
import vn.fbus.common.ApiResponse;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/admin/statistics")
public class StatisticsController {
    private final StatisticsService service;
    public StatisticsController(StatisticsService service){this.service=service;}
    @GetMapping public ApiResponse<?> dataset(@RequestParam long semesterId,@RequestParam(required=false) LocalDate from,
        @RequestParam(required=false) LocalDate to,@RequestParam(required=false) Long routeId){
        return ApiResponse.ok(service.dataset(semesterId,from,to,routeId));
    }
}
