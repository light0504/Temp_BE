package vn.fbus.academic;

import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.fbus.semester.SemesterService;
import vn.fbus.transport.TransportRepository;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static vn.fbus.common.ApiException.require;

@Service
public class AcademicCalendarService {
    public record Settings(int arrivalBufferMinutes,List<AcademicSlots.Slot> firstTwelveWeeks,List<AcademicSlots.Slot> pairedSlots) {}
    public record Input(@NotNull @Min(0) @Max(180) Integer arrivalBufferMinutes) {}
    public record Timing(LocalDate date,int week,String phase,int slot,String slotLabel,
                         LocalDateTime classStartsAt,LocalDateTime classEndsAt,
                         LocalDateTime departureAt,LocalDateTime arrivalAt,int travelMinutes,int arrivalBufferMinutes) {}
    private final JdbcTemplate jdbc;
    private final SemesterService semesters;
    private final TransportRepository routes;
    public AcademicCalendarService(JdbcTemplate jdbc,SemesterService semesters,TransportRepository routes) {
        this.jdbc=jdbc;this.semesters=semesters;this.routes=routes;
    }
    public Settings settings() {
        return new Settings(jdbc.queryForObject("SELECT arrival_buffer_minutes FROM academic_schedule_settings WHERE id=1",Integer.class),
            AcademicSlots.FIRST_TWELVE,AcademicSlots.AFTER_TWELVE);
    }
    @Transactional public Settings save(Input input) {
        semesters.lock();
        jdbc.update("UPDATE academic_schedule_settings SET arrival_buffer_minutes=? WHERE id=1",input.arrivalBufferMinutes());
        return settings();
    }
    public AcademicSlots.Day day(Long semesterId,LocalDate date) {
        var semester=semesters.resolve(semesterId,date,date);
        return AcademicSlots.day(semester.startDate(),date);
    }
    public List<AcademicSlots.Day> range(long semesterId,LocalDate from,LocalDate to) {
        require(!to.isBefore(from)&&ChronoUnit.DAYS.between(from,to)<=366,400,"Khoảng ngày lịch học không hợp lệ.");
        var semester=semesters.get(semesterId);
        return from.datesUntil(to.plusDays(1)).map(date->date.isBefore(semester.startDate())||date.isAfter(semester.endDate())
            ?new AcademicSlots.Day(date,0,"OUTSIDE_SEMESTER",List.of()):AcademicSlots.day(semester.startDate(),date)).toList();
    }
    public boolean supports(long semesterId,LocalDate date,int slot) {
        return day(semesterId,date).slots().stream().anyMatch(s->s.slot()==slot);
    }
    public Timing timing(Long semesterId,long routeId,LocalDate date,int slot) {
        var semester=semesters.resolve(semesterId,date,date);
        var day=AcademicSlots.day(semester.startDate(),date);
        var selected=AcademicSlots.find(semester.startDate(),date,slot);
        var route=routes.route(routeId);
        int duration=route.stops().getLast().offsetMinutes(), buffer=settings().arrivalBufferMinutes();
        var departure=AcademicSlots.departure(date,selected,duration,buffer);
        return new Timing(date,day.week(),day.phase(),slot,selected.label(),date.atTime(selected.startsAt()),date.atTime(selected.endsAt()),
            departure,departure.plusMinutes(duration),duration,buffer);
    }
}
