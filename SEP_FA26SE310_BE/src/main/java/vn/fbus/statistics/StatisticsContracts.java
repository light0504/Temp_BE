package vn.fbus.statistics;

import java.time.*;
import java.util.List;
import vn.fbus.academic.AcademicSlots;

public final class StatisticsContracts {
    private StatisticsContracts() {}
    public record Stop(String id,String name) {}
    public record Route(String id,String name,List<String> stopIds) {}
    public record Vehicle(String id,String plate) {}
    public record Driver(String id,String name) {}
    public record TripStop(String id,String stopId,String name,int position,LocalDateTime scheduledArrivalAt,
                           LocalDateTime actualArrivalAt,LocalDateTime actualDepartureAt) {}
    public record Boarding(String passengerId,String seatCode,int fromIndex,int toIndex,
                           LocalDateTime checkedInAt,LocalDateTime alightedAt,boolean walkIn) {}
    public record Reservation(String id,int fromIndex,int toIndex,String status,String cancellationReason,boolean walkIn) {}
    public record Trip(String id,String code,LocalDate date,int slot,String slotLabel,String phase,String routeId,
                       String vehicleId,String driverId,int capacity,String status,LocalDateTime startedAt,
                       double scheduledDeparture,double scheduledArrival,Double actualDeparture,Double actualArrival,
                       Double drivingMinutes,Double distanceKm,Double utilization,List<TripStop> stops,
                       List<Boarding> boardings,List<Reservation> reservations) {}
    public record Dataset(LocalDate from,LocalDate to,String semesterName,List<AcademicSlots.Day> calendar,
                          List<Stop> stops,List<Route> routes,List<Vehicle> vehicles,List<Driver> drivers,
                          List<Trip> trips,String source,Instant generatedAt) {}
}
