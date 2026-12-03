package vn.fbus.statistics;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import vn.fbus.academic.AcademicCalendarService;
import vn.fbus.semester.SemesterService;
import vn.fbus.transport.TransportRepository;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import static vn.fbus.common.ApiException.require;
import static vn.fbus.statistics.StatisticsContracts.*;

@Service
public class StatisticsService {
    private final StatisticsRepository repository;
    private final SemesterService semesters;
    private final AcademicCalendarService calendar;
    private final TransportRepository transport;
    private final Clock clock;
    public StatisticsService(StatisticsRepository repository,SemesterService semesters,AcademicCalendarService calendar,TransportRepository transport,Clock clock){this.repository=repository;this.semesters=semesters;this.calendar=calendar;this.transport=transport;this.clock=clock;}

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Dataset dataset(long semesterId,LocalDate from,LocalDate to,Long routeId){
        require(semesterId>0&&(routeId==null||routeId>0),400,"Bộ lọc không hợp lệ.");
        var semester=semesters.get(semesterId);
        if(from==null)from=semester.startDate();if(to==null)to=semester.endDate();
        semesters.resolve(semesterId,from,to);
        if(routeId!=null)transport.route(routeId);
        var scope=new StatisticsRepository.Scope(semesterId,from,to,routeId);
        var rawTrips=repository.trips(scope);
        var stops=repository.stops(scope).stream().collect(Collectors.groupingBy(StatisticsRepository.StopRow::tripId));
        var events=repository.events(scope).stream().collect(Collectors.groupingBy(StatisticsRepository.Event::tripId));
        var bookings=repository.bookings(scope).stream().collect(Collectors.groupingBy(StatisticsRepository.Booking::tripId));
        var vehicles=new LinkedHashMap<String,Vehicle>();var drivers=new LinkedHashMap<String,Driver>();
        var trips=new ArrayList<Trip>();
        for(var row:rawTrips){
            var tripStops=stops.getOrDefault(row.id(),List.of());var tripEvents=events.getOrDefault(row.id(),List.of());
            var actualStops=tripStops.stream().map(s->new TripStop(Long.toString(s.id()),Long.toString(s.stopId()),s.name(),s.position(),s.arrivalAt(),first(tripEvents,s.position(),"START","ARRIVE"),first(tripEvents,s.position(),"DEPART"))).toList();
            String vehicleKey="plate:"+normalized(row.vehicle());
            String driverKey=row.driverId()==null?"manual:"+normalized(row.driver()):"driver:"+row.driverId();
            vehicles.putIfAbsent(vehicleKey,new Vehicle(vehicleKey,row.vehicle()));drivers.putIfAbsent(driverKey,new Driver(driverKey,row.driver()));
            var rawBookings=bookings.getOrDefault(row.id(),List.of());
            var boardings=rawBookings.stream().filter(b->b.checkedInAt()!=null&&!"NO_SHOW".equals(b.cancellationReason())).map(b->new Boarding(b.userId()==null?"student:"+normalized(b.studentCode()):"user:"+b.userId(),b.seatCode(),b.from(),b.to(),b.checkedInAt(),b.alightedAt(),b.userId()==null)).toList();
            var reservations=rawBookings.stream().map(b->new Reservation(Long.toString(b.id()),b.from(),b.to(),b.status(),b.cancellationReason(),b.userId()==null)).toList();
            String status=row.status().equals("CANCELLED")?"CANCELLED":switch(row.execution()){case "COMPLETED"->"COMPLETED";case "IN_PROGRESS"->"IN_PROGRESS";default->row.status();};
            var actualDeparture=actualStops.isEmpty()?null:actualStops.getFirst().actualDepartureAt();
            var actualArrival=actualStops.isEmpty()?null:actualStops.getLast().actualArrivalAt();
            String label=row.slotLabel()==null||row.slotLabel().isBlank()?"Slot "+row.slot():row.slotLabel();
            String phase=row.slotLabel()==null||row.slotLabel().isBlank()?"LEGACY":label.matches("Slot (1[–-]2|3[–-]4|5[–-]6)")?"PAIRED_SLOTS":"FIRST_12_WEEKS";
            trips.add(new Trip(Long.toString(row.id()),row.code(),row.departure().toLocalDate(),row.slot(),label,phase,Long.toString(row.routeId()),vehicleKey,driverKey,row.capacity(),status,row.startedAt(),minutes(row.departure(),row.departure()),minutes(row.departure(),row.arrival()),minutes(row.departure(),actualDeparture),minutes(row.departure(),actualArrival),drivingMinutes(actualStops,status),null,null,actualStops,boardings,reservations));
        }
        var routes=transport.routes().stream().map(r->new Route(Long.toString(r.routeId()),r.name(),r.stops().stream().map(s->Long.toString(s.stopId())).toList())).toList();
        var catalogStops=transport.stops().stream().map(s->new Stop(Long.toString(s.stopId()),s.name())).toList();
        return new Dataset(from,to,semester.name(),calendar.range(semesterId,from,to),catalogStops,routes,List.copyOf(vehicles.values()),List.copyOf(drivers.values()),trips,"DATABASE",clock.instant());
    }
    private static String normalized(String text){return text==null?"":text.replaceAll("\\s+","").toUpperCase(Locale.ROOT);}
    private static LocalDateTime first(List<StatisticsRepository.Event> events,int position,String... actions){
        var accepted=Set.of(actions);
        return events.stream().filter(e->e.position()==position&&accepted.contains(e.action())).map(StatisticsRepository.Event::at).min(Comparator.naturalOrder()).orElse(null);
    }
    private static Double minutes(LocalDateTime plannedDeparture,LocalDateTime actual){
        return actual==null?null:Duration.between(plannedDeparture.toLocalDate().atStartOfDay(),actual).toSeconds()/60.0;
    }
    private static Double drivingMinutes(List<TripStop> stops,String status){
        if(stops.size()<2)return null;
        int departures=0,legs=0;long seconds=0;
        for(int i=0;i<stops.size()-1;i++){
            var departure=stops.get(i).actualDepartureAt();var arrival=stops.get(i+1).actualArrivalAt();
            if(departure==null)continue;
            departures++;
            if(arrival==null||arrival.isBefore(departure))continue;
            legs++;seconds+=Duration.between(departure,arrival).toSeconds();
        }
        if(departures==0||departures!=legs||status.equals("COMPLETED")&&legs!=stops.size()-1)return null;
        return seconds/60.0;
    }
}
