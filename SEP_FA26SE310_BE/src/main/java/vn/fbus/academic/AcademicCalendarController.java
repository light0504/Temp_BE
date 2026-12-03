package vn.fbus.academic;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import vn.fbus.common.ApiResponse;
import java.time.LocalDate;
import java.util.List;
import static vn.fbus.common.ApiException.require;

@RestController
public class AcademicCalendarController {
    private final AcademicCalendarService service;
    public AcademicCalendarController(AcademicCalendarService service){this.service=service;}
    @GetMapping("/api/academic-calendar") public ApiResponse<?> day(@RequestParam LocalDate date,@RequestParam(required=false) Long semesterId){return ApiResponse.ok(service.day(semesterId,date));}
    @GetMapping("/api/academic-calendar/range") public ApiResponse<?> range(@RequestParam long semesterId,@RequestParam LocalDate from,@RequestParam LocalDate to){return ApiResponse.ok(service.range(semesterId,from,to));}
    @GetMapping("/api/admin/academic-calendar") public ApiResponse<?> settings(@RequestParam(required=false) Long semesterId){return ApiResponse.ok(service.settings(semesterId));}
    @PutMapping("/api/admin/academic-calendar") public ApiResponse<?> update(@Valid @RequestBody AcademicCalendarService.Input input){return ApiResponse.ok(service.save(input));}
    @GetMapping("/api/admin/trips/preview") public ApiResponse<?> preview(@RequestParam long semesterId,@RequestParam long routeId,@RequestParam int slot,@RequestParam List<LocalDate> dates){
        require(!dates.isEmpty()&&dates.size()<=90,400,"Chọn từ 1 đến 90 ngày.");
        return ApiResponse.ok(dates.stream().distinct().sorted().map(date->service.timing(semesterId,routeId,date,slot)).toList());
    }
    @PostMapping("/api/admin/trips/preview") public ApiResponse<?> preview(@Valid @RequestBody AcademicCalendarService.PreviewInput input){
        return ApiResponse.ok(input.dates().stream().distinct().sorted().map(date->service.timing(input.semesterId(),input.routeId(),date,input.slot(),input.slotTimings())).toList());
    }
}
