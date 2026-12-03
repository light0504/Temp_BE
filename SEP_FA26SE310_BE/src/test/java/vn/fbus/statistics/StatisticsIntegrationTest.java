package vn.fbus.statistics;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.web.servlet.MockMvc;
import vn.fbus.auth.AuthService;
import vn.fbus.common.*;
import vn.fbus.semester.SemesterService;
import vn.fbus.transport.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@AutoConfigureMockMvc
@TestExecutionListeners(listeners=DependencyInjectionTestExecutionListener.class,mergeMode=TestExecutionListeners.MergeMode.REPLACE_DEFAULTS)
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:real-statistics-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","app.jwt-secret=isolated-real-statistics-integration-test-secret"})
class StatisticsIntegrationTest {
    @Autowired StatisticsService statistics;
    @Autowired SemesterService semesters;
    @Autowired TransportService transport;
    @Autowired TransportRepository trips;
    @Autowired JdbcTemplate jdbc;
    @Autowired Database db;
    @Autowired PasswordEncoder passwords;
    @Autowired AuthService auth;
    @Autowired MockMvc mvc;
    private static final AtomicInteger YEARS=new AtomicInteger(2080);
    private SemesterService.Semester semester;
    private long route,student,other,admin;
    private String suffix,passwordHash;
    @BeforeEach void fixture(){
        suffix=UUID.randomUUID().toString().substring(0,8);passwordHash=passwords.encode("TestPassword123");
        semester=semesters.save(null,new SemesterService.Input("SPRING",YEARS.getAndIncrement(),null,null));
        var points=new ArrayList<Contracts.RoutePoint>();
        for(int i=0;i<3;i++)points.add(new Contracts.RoutePoint(transport.createStop(new Contracts.NewStop("STATS"+i+suffix,"Point "+i,"Address")).stopId(),null));
        route=transport.createRoute(new Contracts.NewRoute("STATS"+suffix,"Real route "+suffix,points)).routeId();
        student=user("student","STUDENT");other=user("other","STUDENT");admin=user("admin","ADMIN");
    }
    private long user(String name,String role){
        String email=name+suffix+"@test.local";
        long id=db.insert("INSERT INTO app_user(username,email,password_hash,full_name,role) VALUES (?,?,?,?,?)",name+suffix,email,passwordHash,name,role);
        if(!role.equals("ADMIN"))jdbc.update("INSERT INTO email_access(email,full_name,role) VALUES (?,?,?)",email,name,role);
        return id;
    }
    private TransportRepository.TripView trip(int day){return transport.createTrip(new Contracts.NewTrip(route,null,semester.startDate().plusDays(day),1,"51A-11111",5,null,"Driver "+suffix,null,null,semester.semesterId(),null));}
    private void event(long trip,String action,int position,LocalDateTime at){jdbc.update("INSERT INTO crew_event(trip_id,user_id,action,stop_position,created_at) VALUES (?,?,?,?,?)",trip,admin,action,position,at);}
    private void booking(long trip,Long user,String code,int from,int to,String status,String reason,LocalDateTime in,LocalDateTime out){
        var stops=trips.tripStops(trip);long seat=trips.seats(trip,from,to).getFirst().seatId();
        jdbc.update("INSERT INTO booking(code,user_id,walk_in_student_code,trip_id,boarding_trip_stop_id,alighting_trip_stop_id,boarding_position,alighting_position,seat_id,status,cancellation_reason,idempotency_key,reserved_at,checked_in_at,alighted_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID().toString(),user,code,trip,stops.get(from).tripStopId(),stops.get(to).tripStopId(),from,to,seat,status,reason,UUID.randomUUID().toString(),semester.startDate().atStartOfDay(),in,out);
    }
    private StatisticsContracts.Trip onlyTrip(){return statistics.dataset(semester.semesterId(),null,null,null).trips().getFirst();}

    @Test void datasetReadsActualTripsReservationsCheckinsAndWalkIns(){
        var created=trip(1);var date=LocalDate.parse(created.date());
        booking(created.tripId(),student,null,0,1,"CHECKED_IN",null,date.atTime(5,40),date.atTime(6,6));
        booking(created.tripId(),other,null,1,2,"CHECKED_IN",null,date.atTime(6,10),date.atTime(6,46));
        booking(created.tripId(),null,"SE123456",0,2,"CHECKED_IN",null,date.atTime(5,42),date.atTime(6,46));
        booking(created.tripId(),student,null,0,2,"RESERVED",null,null,null);
        booking(created.tripId(),other,null,0,2,"CANCELLED","NO_SHOW",null,null);
        booking(created.tripId(),other,null,0,2,"CANCELLED","USER_CANCELLED",null,null);
        var data=statistics.dataset(semester.semesterId(),null,null,null);var actual=data.trips().getFirst();
        assertEquals("DATABASE",data.source());assertEquals(1,data.trips().size());assertEquals(6,actual.reservations().size());assertEquals(3,actual.boardings().size());
        assertEquals(3,actual.boardings().stream().map(StatisticsContracts.Boarding::passengerId).distinct().count());
        assertEquals(1,actual.boardings().stream().filter(StatisticsContracts.Boarding::walkIn).count());
        assertEquals("SCHEDULED",actual.status());assertEquals(5,actual.capacity());assertNull(actual.distanceKm());assertNull(actual.utilization());
        assertEquals(Long.toString(created.tripId()),actual.id());assertTrue(data.routes().stream().anyMatch(r->r.id().equals(Long.toString(route))));
    }
    @Test void movementUsesDepartureEventsAndExcludesStopsAndUnloading(){
        var created=trip(2);var date=LocalDate.parse(created.date());
        event(created.tripId(),"START",0,date.atTime(5,30));event(created.tripId(),"DEPART",0,date.atTime(5,45));
        event(created.tripId(),"ARRIVE",1,date.atTime(6,5));event(created.tripId(),"DEPART",1,date.atTime(6,15));event(created.tripId(),"ARRIVE",2,date.atTime(6,45));
        jdbc.update("UPDATE trip SET execution_status='COMPLETED',started_at=?,completed_at=? WHERE id=?",date.atTime(5,30),date.atTime(6,50),created.tripId());
        var actual=onlyTrip();assertEquals("COMPLETED",actual.status());assertEquals(345.0,actual.actualDeparture());assertEquals(405.0,actual.actualArrival());assertEquals(50.0,actual.drivingMinutes());
        assertEquals(date.atTime(5,30),actual.stops().getFirst().actualArrivalAt());assertEquals(date.atTime(5,45),actual.stops().getFirst().actualDepartureAt());
    }
    @Test void missingAndIncompleteMeasurementsStayNull(){
        var created=trip(3);var date=LocalDate.parse(created.date());
        jdbc.update("UPDATE trip SET execution_status='COMPLETED',completed_at=? WHERE id=?",date.atTime(7,0),created.tripId());
        var actual=onlyTrip();assertNull(actual.actualDeparture());assertNull(actual.actualArrival());assertNull(actual.drivingMinutes());
        event(created.tripId(),"DEPART",0,date.atTime(5,45));
        actual=onlyTrip();assertEquals(345.0,actual.actualDeparture());assertNull(actual.drivingMinutes());assertNull(actual.actualArrival());
    }
    @Test void cancellationsRetainRecordedBoardingsAndPartialTravel(){
        var created=trip(4);var date=LocalDate.parse(created.date());
        booking(created.tripId(),student,null,0,2,"CANCELLED","TRIP_CANCELLED",date.atTime(5,40),null);
        event(created.tripId(),"START",0,date.atTime(5,30));event(created.tripId(),"DEPART",0,date.atTime(5,45));event(created.tripId(),"ARRIVE",1,date.atTime(6,5));
        jdbc.update("UPDATE trip SET status='CANCELLED',execution_status='IN_PROGRESS',started_at=? WHERE id=?",date.atTime(5,30),created.tripId());
        var actual=onlyTrip();assertEquals("CANCELLED",actual.status());assertEquals(1,actual.boardings().size());assertEquals(20.0,actual.drivingMinutes());assertNull(actual.actualArrival());
    }
    @Test void semesterDateRouteFiltersAndLegacySlotsRemainAccurate(){
        var a=trip(1);var b=trip(2);
        jdbc.update("UPDATE trip SET slot=6,slot_label=NULL WHERE id=?",b.tripId());
        var all=statistics.dataset(semester.semesterId(),null,null,route);assertEquals(2,all.trips().size());
        var legacy=all.trips().stream().filter(t->t.id().equals(Long.toString(b.tripId()))).findFirst().orElseThrow();assertEquals("LEGACY",legacy.phase());assertEquals("Slot 6",legacy.slotLabel());
        var selected=statistics.dataset(semester.semesterId(),LocalDate.parse(a.date()),LocalDate.parse(a.date()),route);assertEquals(1,selected.trips().size());assertEquals(Long.toString(a.tripId()),selected.trips().getFirst().id());
        var next=semesters.save(null,new SemesterService.Input("SPRING",semester.year()+100,null,null));assertTrue(statistics.dataset(next.semesterId(),null,null,null).trips().isEmpty());
        assertThrows(ApiException.class,()->statistics.dataset(semester.semesterId(),semester.startDate().minusDays(1),semester.endDate(),null));
        assertThrows(ApiException.class,()->statistics.dataset(semester.semesterId(),semester.endDate(),semester.startDate(),null));
    }
    @Test void statisticsEndpointRequiresAdminAndReturnsDatabaseSource()throws Exception{
        var url="/api/admin/statistics?semesterId="+semester.semesterId();
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        var studentToken=auth.login(new Contracts.Login("student"+suffix,"TestPassword123")).token();
        mvc.perform(get(url).header("Authorization","Bearer "+studentToken)).andExpect(status().isForbidden());
        var adminToken=auth.login(new Contracts.Login("admin"+suffix,"TestPassword123")).token();
        mvc.perform(get(url).header("Authorization","Bearer "+adminToken)).andExpect(status().isOk()).andExpect(jsonPath("$.data.source").value("DATABASE")).andExpect(jsonPath("$.data.trips").isEmpty());
        var created=trip(1);
        mvc.perform(get(url).header("Authorization","Bearer "+adminToken)).andExpect(status().isOk()).andExpect(jsonPath("$.data.trips[0].id").value(Long.toString(created.tripId()))).andExpect(jsonPath("$.data.trips[0].capacity").value(5)).andExpect(jsonPath("$.data.trips[0].status").value("SCHEDULED")).andExpect(jsonPath("$.data.trips[0].distanceKm").isEmpty()).andExpect(jsonPath("$.data.trips[0].drivingMinutes").isEmpty());
    }
}
