package vn.fbus.academic;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import vn.fbus.booking.BookingService;
import vn.fbus.common.*;
import vn.fbus.recurrence.*;
import vn.fbus.semester.SemesterService;
import vn.fbus.transport.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

@ActiveProfiles("test")
@TestExecutionListeners(listeners=DependencyInjectionTestExecutionListener.class,mergeMode=TestExecutionListeners.MergeMode.REPLACE_DEFAULTS)
@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:slot-schedule-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "app.jwt-secret=isolated-schedule-integration-test-secret-2026"
})
class SlotScheduleIntegrationTest {
    @Autowired AcademicCalendarService calendar;
    @Autowired SemesterService semesters;
    @Autowired TransportService transport;
    @Autowired TransportRepository trips;
    @Autowired BookingService bookings;
    @Autowired TripRecurrenceService recurrence;
    @Autowired JdbcTemplate jdbc;
    @Autowired Database db;
    private static final AtomicInteger YEARS=new AtomicInteger(2040);
    private SemesterService.Semester semester;
    private long route,user;
    private String suffix;
    @BeforeEach void fixture(){
        int year=YEARS.getAndAdd(2);suffix=UUID.randomUUID().toString().substring(0,8);
        semester=semesters.save(null,new SemesterService.Input("SPRING",year,null,null));
        var points=new ArrayList<Contracts.RoutePoint>();
        for(int i=0;i<3;i++)points.add(new Contracts.RoutePoint(transport.createStop(new Contracts.NewStop("S"+i+suffix,"Stop "+i,"Address "+i)).stopId(),null));
        route=transport.createRoute(new Contracts.NewRoute("R"+suffix,"Route "+suffix,points)).routeId();
        user=db.insert("INSERT INTO app_user(username,email,password_hash,full_name,role) VALUES (?,?,?,?,?)",suffix,suffix+"@test.local","unused","Test user","STUDENT");
    }
    private AcademicCalendarService.TripTime time(String phase,String departure,String arrival){return new AcademicCalendarService.TripTime(phase,LocalTime.parse(departure),LocalTime.parse(arrival));}
    private TransportRepository.TripView create(int day,int slot,String plate,String driver,List<AcademicCalendarService.TripTime> times){
        return transport.createTrip(new Contracts.NewTrip(route,null,semester.startDate().plusDays(day),slot,plate,5,null,driver,null,null,semester.semesterId(),times));
    }
    private void assertTime(long trip,String departure,String arrival){var t=trips.trip(trip,false);assertEquals(departure,t.departureAt().toLocalTime().toString());assertEquals(arrival,t.arrivalAt().toLocalTime().toString());}

    @Test void migrationAndNewSemestersHaveIndependentDefaultSchedules(){
        for(var s:semesters.list())assertEquals(7,calendar.settings(s.semesterId()).firstTwelveWeeks().size()+calendar.settings(s.semesterId()).pairedSlots().size());
        var settings=calendar.settings(semester.semesterId());
        var first=settings.firstTwelveWeeks().stream().map(s->new AcademicCalendarService.SlotInput(s.slot(),s.slot()==1?LocalTime.of(7,15):s.startsAt(),s.endsAt(),null,null)).toList();
        var paired=settings.pairedSlots().stream().map(s->new AcademicCalendarService.SlotInput(s.slot(),s.slot()==2?LocalTime.of(10,15):s.startsAt(),s.endsAt(),null,null)).toList();
        calendar.save(new AcademicCalendarService.Input(null,semester.semesterId(),first,paired,null));
        assertEquals(LocalTime.of(7,15),calendar.day(semester.semesterId(),semester.startDate()).slots().getFirst().startsAt());
        assertEquals(LocalTime.of(10,15),calendar.day(semester.semesterId(),semester.startDate().plusDays(84)).slots().get(1).startsAt());
        var next=semesters.save(null,new SemesterService.Input("SPRING",semester.year()+1,null,null));
        assertEquals(LocalTime.of(7,0),calendar.settings(next.semesterId()).firstTwelveWeeks().getFirst().startsAt());
        assertEquals(LocalTime.of(10,0),calendar.settings(next.semesterId()).pairedSlots().get(1).startsAt());
        assertNull(calendar.settings(next.semesterId()).firstTwelveWeeks().getFirst().departureTime());
    }
    @Test void previewIsReadOnlyAndTimesCannotPassSlotStart(){
        var date=semester.startDate();
        var preview=calendar.timing(semester.semesterId(),route,date,1,List.of(time("FIRST_12_WEEKS","06:10","07:00")));
        assertEquals(date.atTime(7,0),preview.arrivalAt());
        assertNull(calendar.settings(semester.semesterId()).firstTwelveWeeks().getFirst().departureTime());
        assertThrows(ApiException.class,()->calendar.timing(semester.semesterId(),route,date,1,List.of(time("FIRST_12_WEEKS","06:10","07:01"))));
        assertThrows(ApiException.class,()->calendar.saveTripTimings(semester.semesterId(),1,List.of(time("FIRST_12_WEEKS","07:00","07:00"))));
        assertThrows(ApiException.class,()->calendar.saveTripTimings(semester.semesterId(),1,List.of(time("PAIRED_SLOTS","07:01","07:05"))));
        assertNull(calendar.settings(semester.semesterId()).firstTwelveWeeks().getFirst().departureTime());
        assertEquals(List.of(0,30,60),trips.route(route).stops().stream().map(TransportRepository.StopView::offsetMinutes).toList());
    }
    @Test void timeChangePreservesReservationsAndOnlyUpdatesFutureReadyTripsOfSamePhaseAndSlot(){
        var a=create(1,1,"51A-11111","Driver A",List.of(time("FIRST_12_WEEKS","06:00","06:50")));
        var b=create(2,1,"51A-22222","Driver B",null);
        var otherSlot=create(1,2,"51A-33333","Driver C",null);
        var laterPhase=create(85,1,"51A-44444","Driver D",List.of(time("PAIRED_SLOTS","06:05","06:55")));
        var started=create(3,1,"51A-55555","Driver E",null);
        jdbc.update("UPDATE trip SET execution_status='IN_PROGRESS' WHERE id=?",started.tripId());
        var old=create(4,1,"51A-66666","Driver F",null);
        jdbc.update("UPDATE trip SET departure_at=?,arrival_at=? WHERE id=?",LocalDateTime.of(2020,1,2,6,0),LocalDateTime.of(2020,1,2,6,50),old.tripId());
        var stops=trips.tripStops(a.tripId());var seat=trips.seats(a.tripId(),0,2).getFirst();
        var booking=bookings.create(user,new Contracts.NewBooking(a.tripId(),stops.getFirst().tripStopId(),stops.getLast().tripStopId(),seat.seatId(),"schedule-test-"+suffix));
        transport.changeBookingOpening(a.tripId(),new Contracts.BookingOpeningUpdate(null,new Contracts.BookingOpeningLead(48,24,12)));
        create(7,1,"51A-77777","Driver G",List.of(time("FIRST_12_WEEKS","05:45","06:45")));
        assertTime(a.tripId(),"05:45","06:45");assertTime(b.tripId(),"05:45","06:45");
        assertTime(otherSlot.tripId(),"08:15","09:15");assertTime(laterPhase.tripId(),"06:05","06:55");
        assertTime(started.tripId(),"06:00","06:50");assertEquals(2020,trips.trip(old.tripId(),false).departureAt().getYear());
        assertEquals(stops.stream().map(TransportRepository.TripStopView::tripStopId).toList(),trips.tripStops(a.tripId()).stream().map(TransportRepository.TripStopView::tripStopId).toList());
        assertEquals(LocalTime.of(6,15),trips.tripStops(a.tripId()).get(1).arrivalAt().toLocalTime());
        assertEquals("RESERVED",jdbc.queryForObject("SELECT status FROM booking WHERE id=?",String.class,booking.bookingId()));
        var changed=trips.trip(a.tripId(),false);assertEquals(changed.departureAt().minusHours(12),changed.bookingOpening().regularOpensAt());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM user_notification WHERE user_id=? AND trip_id=? AND read_at IS NULL",Integer.class,user,a.tripId()));
    }
    @Test void conflictsRollBackBothCommonTimesAndNewTrips(){
        var first=create(1,1,"51A-11111","Driver A",List.of(time("FIRST_12_WEEKS","05:45","06:45")));
        var second=create(1,2,"51A-11111","Driver B",List.of(time("FIRST_12_WEEKS","09:00","09:20")));
        assertEquals(409,assertThrows(ApiException.class,()->calendar.saveTripTimings(semester.semesterId(),2,List.of(time("FIRST_12_WEEKS","06:30","07:00")))).status);
        assertTime(second.tripId(),"09:00","09:20");assertEquals(LocalTime.of(9,0),calendar.settings(semester.semesterId()).firstTwelveWeeks().get(1).departureTime());
        assertThrows(ApiException.class,()->transport.createBatch(new Contracts.BatchTrips(route,null,List.of(semester.startDate().plusDays(2),semester.startDate().plusDays(1)),1,"51A-11111",5,null,"Driver C",null,null,semester.semesterId(),List.of(time("FIRST_12_WEEKS","05:30","06:30")))));
        assertTime(first.tripId(),"05:45","06:45");assertEquals(LocalTime.of(5,45),calendar.settings(semester.semesterId()).firstTwelveWeeks().getFirst().departureTime());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM trip WHERE semester_id=?",Integer.class,semester.semesterId()));
    }
    @Test void recurringTripsUseConfiguredTimesAcrossBothCalendarPhases(){
        jdbc.update("UPDATE app_user SET role='ADMIN' WHERE id=?",user);
        var start=semester.startDate().plusDays(80);
        var times=List.of(time("FIRST_12_WEEKS","08:10","09:20"),time("PAIRED_SLOTS","08:50","09:50"));
        var result=recurrence.create(user,new RecurrenceContracts.Create(route,null,start,2,"51A-11111",5,null,"Driver A",1,List.of(1,2,3,4,5,6,7),"WEEKS",null,null,"recurrence-test-"+suffix,null,2,null,semester.semesterId(),times));
        @SuppressWarnings("unchecked") var created=(List<TransportRepository.TripView>)result.get("trips");
        assertEquals(14,created.size());
        for(var t:created)assertTime(t.tripId(),LocalDate.parse(t.date()).isBefore(semester.startDate().plusDays(84))?"08:10":"08:50",LocalDate.parse(t.date()).isBefore(semester.startDate().plusDays(84))?"09:20":"09:50");
    }
    private List<SemesterService.CalendarPeriod> split(int day){
        return List.of(new SemesterService.CalendarPeriod("FIRST_12_WEEKS",semester.startDate(),semester.startDate().plusDays(day-1)),new SemesterService.CalendarPeriod("PAIRED_SLOTS",semester.startDate().plusDays(day),semester.endDate()));
    }
    private void savePeriods(List<SemesterService.CalendarPeriod> periods){calendar.save(new AcademicCalendarService.Input(null,semester.semesterId(),null,null,periods));}
    @Test void configurablePeriodsChangeDailySlotsAndRetimeOnlyAffectedFutureTrips(){
        var changed=create(70,2,"51A-11111","Driver A",null);
        var unchanged=create(20,2,"51A-22222","Driver B",null);
        var started=create(71,2,"51A-33333","Driver C",null);
        jdbc.update("UPDATE trip SET execution_status='IN_PROGRESS' WHERE id=?",started.tripId());
        var stopIds=trips.tripStops(changed.tripId()).stream().map(TransportRepository.TripStopView::tripStopId).toList();
        savePeriods(split(56));
        assertEquals(4,calendar.day(semester.semesterId(),semester.startDate().plusDays(55)).slots().size());
        assertEquals("PAIRED_SLOTS",calendar.day(semester.semesterId(),semester.startDate().plusDays(56)).phase());
        assertEquals(3,calendar.day(semester.semesterId(),semester.startDate().plusDays(56)).slots().size());
        assertTime(changed.tripId(),"08:45","09:45");assertTime(unchanged.tripId(),"08:15","09:15");assertTime(started.tripId(),"08:15","09:15");
        assertEquals(stopIds,trips.tripStops(changed.tripId()).stream().map(TransportRepository.TripStopView::tripStopId).toList());
        assertEquals(split(56),semesters.get(semester.semesterId()).calendarPeriods());
        var next=semesters.save(null,new SemesterService.Input("SPRING",semester.year()+1,null,null));
        assertEquals(next.startDate().plusDays(84),next.calendarPeriods().getLast().startDate());
    }
    @Test void periodChangesCannotStrandTripsOrCauseVehicleConflicts(){
        var four=create(70,4,"51A-44444","Driver D",null);
        assertEquals(409,assertThrows(ApiException.class,()->savePeriods(split(56))).status);
        assertEquals(4,calendar.day(semester.semesterId(),semester.startDate().plusDays(70)).slots().size());
        jdbc.update("UPDATE trip SET status='CANCELLED' WHERE id=?",four.tripId());
        var two=create(70,2,"51A-11111","Driver A",null);
        create(70,3,"51A-11111","Driver B",List.of(time("FIRST_12_WEEKS","09:30","10:30")));
        calendar.saveTripTimings(semester.semesterId(),3,List.of(time("PAIRED_SLOTS","09:30","10:30")));
        assertEquals(409,assertThrows(ApiException.class,()->savePeriods(split(56))).status);
        assertTime(two.tripId(),"08:15","09:15");assertEquals(semester.startDate().plusDays(84),semesters.get(semester.semesterId()).calendarPeriods().getLast().startDate());
    }
    @Test void periodRangesMustCoverSemesterWithoutGapsOverlapsOrDuplicates(){
        var normal=split(56);
        for(var invalid:List.of(
            List.of(normal.getFirst(),new SemesterService.CalendarPeriod("PAIRED_SLOTS",semester.startDate().plusDays(57),semester.endDate())),
            List.of(normal.getFirst(),new SemesterService.CalendarPeriod("PAIRED_SLOTS",semester.startDate().plusDays(55),semester.endDate())),
            List.of(new SemesterService.CalendarPeriod("FIRST_12_WEEKS",semester.startDate().minusDays(1),semester.endDate())),
            List.of(normal.getFirst(),new SemesterService.CalendarPeriod("FIRST_12_WEEKS",semester.startDate().plusDays(56),semester.endDate()))
        ))assertEquals(400,assertThrows(ApiException.class,()->savePeriods(invalid)).status);
        assertEquals(semester.startDate().plusDays(84),semesters.get(semester.semesterId()).calendarPeriods().getLast().startDate());
    }
    @Test void oneScheduleCanCoverWholeSemesterAndShortSemestersHaveValidDefaults(){
        savePeriods(List.of(new SemesterService.CalendarPeriod("PAIRED_SLOTS",semester.startDate(),semester.endDate())));
        assertEquals(3,calendar.day(semester.semesterId(),semester.startDate()).slots().size());
        assertEquals(3,calendar.day(semester.semesterId(),semester.endDate()).slots().size());
        var start=semester.startDate().plusYears(1);
        var shorter=semesters.save(null,new SemesterService.Input("SPRING",start.getYear(),start,start.plusDays(39)));
        assertEquals(List.of(new SemesterService.CalendarPeriod("FIRST_12_WEEKS",start,start.plusDays(39))),shorter.calendarPeriods());
        assertEquals(4,calendar.day(shorter.semesterId(),shorter.endDate()).slots().size());
    }
    @Test void periodChangesProtectActiveWishlistAndSemesterDateEditsPreserveCoverage(){
        var points=trips.route(route).stops();
        jdbc.update("INSERT INTO trip_wishlist(user_id,route_id,boarding_stop_id,alighting_stop_id,travel_date,slot,created_at,semester_id) VALUES (?,?,?,?,?,?,?,?)",user,route,points.getFirst().stopId(),points.getLast().stopId(),semester.startDate().plusDays(70),4,LocalDateTime.now(),semester.semesterId());
        assertEquals(409,assertThrows(ApiException.class,()->savePeriods(split(56))).status);
        jdbc.update("UPDATE trip_wishlist SET status='CANCELLED' WHERE user_id=?",user);
        savePeriods(split(56));
        var updated=semesters.save(semester.semesterId(),new SemesterService.Input("SPRING",semester.year(),semester.startDate().plusDays(2),semester.endDate().minusDays(2)));
        assertEquals(updated.startDate(),updated.calendarPeriods().getFirst().startDate());
        assertEquals(semester.startDate().plusDays(56),updated.calendarPeriods().getLast().startDate());
        assertEquals(updated.endDate(),updated.calendarPeriods().getLast().endDate());
    }
}
