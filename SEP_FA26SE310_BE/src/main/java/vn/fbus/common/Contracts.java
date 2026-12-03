package vn.fbus.common;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import vn.fbus.academic.AcademicCalendarService.TripTime;

public final class Contracts {
    private Contracts() {}
    public record Login(@NotBlank @Size(max=254) String username, @NotBlank @Size(max=72) String password) {}
    public record Refresh(@NotBlank @Size(max=200) String refreshToken) {}
    public record NewStop(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,60}") String stopCode,
                          @NotBlank @Size(max=150) String name, @NotBlank @Size(max=300) String address) {}
    public record RoutePoint(@NotNull @Positive Long stopId, @Min(0) @Max(1440) Integer offsetMinutes) {}
    public record NewRoute(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,60}") String routeCode,
                           @NotBlank @Size(max=150) String name,
                           @NotNull @Size(min=2,max=30) List<@NotNull @Valid RoutePoint> stops) {}
    public interface TripVehicle {
        Long vehicleId(); String vehicle(); Integer capacity(); Long driverId(); String driver();
    }
    public record BookingOpening(@NotNull LocalDateTime staffOpensAt,@NotNull LocalDateTime priorityStudentOpensAt,@NotNull LocalDateTime regularOpensAt) {}
    public record BookingOpeningLead(@Min(1) @Max(8783) Integer staffHours,
                                     @Min(1) @Max(8783) Integer priorityStudentHours,
                                     @Min(1) @Max(8783) Integer regularHours) {}
    public record BookingOpeningUpdate(@Valid BookingOpening bookingOpening, @Valid BookingOpeningLead bookingOpeningLead) {}
    public interface TripBooking extends TripVehicle {
        Long semesterId();
        BookingOpening bookingOpening();
        BookingOpeningLead bookingOpeningLead();
        List<TripTime> slotTimings();
    }
    public record NewTrip(@NotNull @Positive Long routeId, @Positive Long vehicleId,
                          @NotNull LocalDate date, @NotNull @Min(1) @Max(6) Integer slot,
                          @Size(max=30) String vehicle, @Min(1) @Max(100) Integer capacity,
                          @Positive Long driverId, @Size(max=150) String driver,
                          @Valid BookingOpening bookingOpening,
                          @Valid BookingOpeningLead bookingOpeningLead, @Positive Long semesterId,
                          @Valid @Size(max=2) List<@NotNull TripTime> slotTimings) implements TripBooking {}
    public record BatchTrips(@NotNull @Positive Long routeId, @Positive Long vehicleId,
                             @NotNull @Size(min=1,max=90) List<@NotNull LocalDate> dates,
                             @NotNull @Min(1) @Max(6) Integer slot,
                             @Size(max=30) String vehicle, @Min(1) @Max(100) Integer capacity,
                             @Positive Long driverId, @Size(max=150) String driver,
                             @Valid BookingOpening bookingOpening,
                          @Valid BookingOpeningLead bookingOpeningLead, @Positive Long semesterId,
                          @Valid @Size(max=2) List<@NotNull TripTime> slotTimings) implements TripBooking {}
    public record VehicleInput(@NotBlank @Size(max=30) String licensePlate,
                               @NotNull @Min(1) @Max(100) Integer capacity,
                               @NotNull @Positive Long driverId,
                               @NotNull @Pattern(regexp="ACTIVE|INACTIVE") String status) {}
    public record NewUser(@NotBlank @Pattern(regexp="[A-Za-z0-9_.-]{3,100}") String username,
                          @NotBlank @Email @Size(max=254) String email,
                          @NotBlank @Size(min=8,max=72) String password,
                          @NotBlank @Size(max=150) String fullName,
                          @NotNull @Pattern(regexp="STUDENT|DRIVER|LECTURER") String role) {}
    public record CancelTrip(@NotBlank @Size(max=500) String reason) {}
    public record TripStatus(@NotNull @Pattern(regexp="SCHEDULED|PAUSED") String status) {}
    public record NewBooking(@NotNull @Positive Long tripId, @NotNull @Positive Long boardingTripStopId,
                             @NotNull @Positive Long alightingTripStopId, @NotNull @Positive Long seatId,
                             @NotBlank @Pattern(regexp="[A-Za-z0-9_-]{16,100}") String idempotencyKey) {}
    public record PreferredStop(@NotNull @Positive Long stopId) {}
}
