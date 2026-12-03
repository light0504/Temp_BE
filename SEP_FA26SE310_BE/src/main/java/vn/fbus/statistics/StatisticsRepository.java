package vn.fbus.statistics;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.*;
import java.util.*;

@Repository
public class StatisticsRepository {
    public record Scope(long semesterId,LocalDate from,LocalDate to,Long routeId) {
        String where(){return " t.semester_id=? AND t.departure_at>=? AND t.departure_at<?"+(routeId==null?"":" AND t.route_id=?");}
        Object[] args(){var args=new ArrayList<Object>(List.of(semesterId,from.atStartOfDay(),to.plusDays(1).atStartOfDay()));if(routeId!=null)args.add(routeId);return args.toArray();}
    }
    public record TripRow(long id,String code,long routeId,LocalDateTime departure,LocalDateTime arrival,int slot,
                          String slotLabel,String vehicle,Long driverId,String driver,int capacity,String status,
                          String execution,LocalDateTime startedAt) {}
    public record StopRow(long id,long tripId,long stopId,String name,int position,LocalDateTime arrivalAt) {}
    public record Event(long tripId,String action,int position,LocalDateTime at) {}
    public record Booking(long id,long tripId,Long userId,String studentCode,String seatCode,int from,int to,
                          String status,String cancellationReason,LocalDateTime checkedInAt,LocalDateTime alightedAt) {}
    private final JdbcTemplate jdbc;
    public StatisticsRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public List<TripRow> trips(Scope scope){
        return jdbc.query("SELECT t.* FROM trip t WHERE "+scope.where()+" ORDER BY t.departure_at,t.id",(r,n)->new TripRow(
            r.getLong("id"),r.getString("code"),r.getLong("route_id"),r.getObject("departure_at",LocalDateTime.class),r.getObject("arrival_at",LocalDateTime.class),r.getInt("slot"),r.getString("slot_label"),r.getString("vehicle"),r.getObject("driver_id",Long.class),r.getString("driver"),r.getInt("capacity"),r.getString("status"),r.getString("execution_status"),r.getObject("started_at",LocalDateTime.class)),scope.args());
    }
    public List<StopRow> stops(Scope scope){
        return jdbc.query("SELECT p.*,s.name FROM trip_stop p JOIN stop s ON s.id=p.stop_id JOIN trip t ON t.id=p.trip_id WHERE "+scope.where()+" ORDER BY p.trip_id,p.position",(r,n)->new StopRow(r.getLong("id"),r.getLong("trip_id"),r.getLong("stop_id"),r.getString("name"),r.getInt("position"),r.getObject("arrival_at",LocalDateTime.class)),scope.args());
    }
    public List<Event> events(Scope scope){
        return jdbc.query("SELECT e.* FROM crew_event e JOIN trip t ON t.id=e.trip_id WHERE "+scope.where()+" AND e.action IN ('START','DEPART','ARRIVE') ORDER BY e.trip_id,e.created_at,e.id",(r,n)->new Event(r.getLong("trip_id"),r.getString("action"),r.getInt("stop_position"),r.getObject("created_at",LocalDateTime.class)),scope.args());
    }
    public List<Booking> bookings(Scope scope){
        return jdbc.query("SELECT b.*,s.code AS seat_code FROM booking b JOIN seat s ON s.id=b.seat_id JOIN trip t ON t.id=b.trip_id WHERE "+scope.where()+" ORDER BY b.trip_id,b.id",(r,n)->new Booking(r.getLong("id"),r.getLong("trip_id"),r.getObject("user_id",Long.class),r.getString("walk_in_student_code"),r.getString("seat_code"),r.getInt("boarding_position"),r.getInt("alighting_position"),r.getString("status"),r.getString("cancellation_reason"),r.getObject("checked_in_at",LocalDateTime.class),r.getObject("alighted_at",LocalDateTime.class)),scope.args());
    }
}
