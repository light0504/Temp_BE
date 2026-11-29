package vn.fbus.academic;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static vn.fbus.common.ApiException.require;

/** Transport slots are consecutive windows, not individual lesson numbers. */
public final class AcademicSlots {
    private AcademicSlots() {}
    public record Slot(int slot,String label,LocalTime startsAt,LocalTime endsAt,List<Integer> lessonSlots) {}
    public record Day(LocalDate date,int week,String phase,List<Slot> slots) {}
    private static Slot slot(int number,String label,String start,String end,Integer... lessons) {
        return new Slot(number,label,LocalTime.parse(start),LocalTime.parse(end),List.of(lessons));
    }
    public static final List<Slot> FIRST_TWELVE = List.of(
        slot(1,"Slot 1","07:00","09:15",1), slot(2,"Slot 2","09:30","11:45",2),
        slot(3,"Slot 3","12:30","14:45",3), slot(4,"Slot 4","15:00","17:15",4));
    public static final List<Slot> AFTER_TWELVE = List.of(
        slot(1,"Slot 1–2","07:00","10:00",1,2),
        slot(2,"Slot 3–4","10:00","14:00",3,4),
        slot(3,"Slot 5–6","14:00","17:00",5,6));
    public static Day day(LocalDate semesterStart,LocalDate date) {
        require(!date.isBefore(semesterStart),400,"Ngày chạy trước ngày bắt đầu học kỳ.");
        int week=(int)(ChronoUnit.DAYS.between(semesterStart,date)/7)+1;
        return new Day(date,week,week<=12?"FIRST_12_WEEKS":"PAIRED_SLOTS",week<=12?FIRST_TWELVE:AFTER_TWELVE);
    }
    public static Slot find(LocalDate semesterStart,LocalDate date,int number) {
        return day(semesterStart,date).slots().stream().filter(s->s.slot()==number).findFirst()
            .orElseThrow(()->new vn.fbus.common.ApiException(400,"Ngày "+date+" không có khung xe số "+number+"."));
    }
    public static LocalDateTime departure(LocalDate date,Slot slot,int travelMinutes,int bufferMinutes) {
        require(travelMinutes>0 && bufferMinutes>=0,400,"Thời gian di chuyển hoặc khoảng đệm không hợp lệ.");
        var result=date.atTime(slot.startsAt()).minusMinutes((long)travelMinutes+bufferMinutes);
        require(result.toLocalDate().equals(date),400,"Thời gian tuyến quá dài để khởi hành trong ngày học.");
        return result;
    }
}
