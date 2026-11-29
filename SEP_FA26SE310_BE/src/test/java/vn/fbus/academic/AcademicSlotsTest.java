package vn.fbus.academic;

import org.junit.jupiter.api.Test;
import vn.fbus.common.ApiException;
import java.time.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class AcademicSlotsTest {
    private final LocalDate start=LocalDate.of(2030,1,7);
    @Test void firstTwelveWeeksHaveFour135MinuteLessons() {
        var day=AcademicSlots.day(start,start.plusDays(83));
        assertEquals(12,day.week());assertEquals(4,day.slots().size());
        assertEquals(List.of("07:00","09:30","12:30","15:00"),day.slots().stream().map(s->s.startsAt().toString()).toList());
        assertEquals(List.of("09:15","11:45","14:45","17:15"),day.slots().stream().map(s->s.endsAt().toString()).toList());
        day.slots().forEach(s->assertEquals(135,Duration.between(s.startsAt(),s.endsAt()).toMinutes()));
    }
    @Test void day84StartsWeek13WithThreePairedTransportWindows() {
        var day=AcademicSlots.day(start,start.plusDays(84));
        assertEquals(13,day.week());assertEquals(3,day.slots().size());
        assertEquals(List.of("07:00","10:00","14:00"),day.slots().stream().map(s->s.startsAt().toString()).toList());
        assertEquals(List.of(List.of(1,2),List.of(3,4),List.of(5,6)),day.slots().stream().map(AcademicSlots.Slot::lessonSlots).toList());
    }
    @Test void sameWindowGetsDateSpecificDepartureAcrossTheBoundary() {
        var early=start.plusDays(83);var late=start.plusDays(84);
        assertEquals(LocalTime.of(8,15),AcademicSlots.departure(early,AcademicSlots.find(start,early,2),60,15).toLocalTime());
        assertEquals(LocalTime.of(8,45),AcademicSlots.departure(late,AcademicSlots.find(start,late,2),60,15).toLocalTime());
    }
    @Test void arrivalIsBeforeClassByConfiguredBuffer() {
        var departure=AcademicSlots.departure(start,AcademicSlots.find(start,start,1),95,20);
        assertEquals(LocalTime.of(5,5),departure.toLocalTime());
        assertEquals(start.atTime(6,40),departure.plusMinutes(95));
    }
    @Test void invalidWindowAndDatesAreRejected() {
        assertThrows(ApiException.class,()->AcademicSlots.find(start,start.plusDays(84),4));
        assertThrows(ApiException.class,()->AcademicSlots.day(start,start.minusDays(1)));
    }
    @Test void journeysCannotSilentlyMoveToThePreviousDay() {
        assertThrows(ApiException.class,()->AcademicSlots.departure(start,AcademicSlots.find(start,start,1),430,15));
    }
}
