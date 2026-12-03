package vn.fbus.academic;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.fbus.common.*;
import vn.fbus.priority.BookingOpeningService;
import vn.fbus.semester.SemesterService;
import vn.fbus.semester.SemesterService.CalendarPeriod;
import vn.fbus.transport.TransportRepository;
import vn.fbus.transport.TransportRepository.TripRow;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static vn.fbus.common.ApiException.require;

@Service
public class AcademicCalendarService {
    public record ConfiguredSlot(int slot,String label,LocalTime startsAt,LocalTime endsAt,List<Integer> lessonSlots,LocalTime departureTime,LocalTime arrivalTime) {}
    public record Settings(Long semesterId,int arrivalBufferMinutes,List<ConfiguredSlot> firstTwelveWeeks,List<ConfiguredSlot> pairedSlots,List<CalendarPeriod> calendarPeriods) {}
    public record SlotInput(@NotNull Integer slot,@NotNull LocalTime startsAt,@NotNull LocalTime endsAt,LocalTime departureTime,LocalTime arrivalTime) {}
    public record Input(@Min(0) @Max(180) Integer arrivalBufferMinutes,@Positive Long semesterId,
                        @Valid List<@NotNull SlotInput> firstTwelveWeeks,@Valid List<@NotNull SlotInput> pairedSlots,
                        @Valid @Size(min=1,max=2) List<@NotNull CalendarPeriod> calendarPeriods) {}
    public record TripTime(@NotNull @Pattern(regexp="FIRST_12_WEEKS|PAIRED_SLOTS") String phase,@NotNull LocalTime departureTime,@NotNull LocalTime arrivalTime) {}
    public record PreviewInput(@NotNull @Positive Long semesterId,@NotNull @Positive Long routeId,
        @NotNull @Min(1) @Max(4) Integer slot,@NotNull @Size(min=1,max=90) List<@NotNull LocalDate> dates,
        @Valid @Size(max=2) List<@NotNull TripTime> slotTimings) {}
    public record Timing(LocalDate date,int week,String phase,int slot,String slotLabel,LocalDateTime classStartsAt,LocalDateTime classEndsAt,
                         LocalDateTime departureAt,LocalDateTime arrivalAt,int travelMinutes,int arrivalBufferMinutes) {}
    private final JdbcTemplate jdbc;
    private final SemesterService semesters;
    private final TransportRepository routes;
    private final Clock clock;
    public AcademicCalendarService(JdbcTemplate jdbc,SemesterService semesters,TransportRepository routes,Clock clock) {
        this.jdbc=jdbc;this.semesters=semesters;this.routes=routes;this.clock=clock;
    }
    private int buffer(){return jdbc.queryForObject("SELECT arrival_buffer_minutes FROM academic_schedule_settings WHERE id=1",Integer.class);}
    private static List<AcademicSlots.Slot> defaults(String phase){
        require(phase!=null&&Set.of("FIRST_12_WEEKS","PAIRED_SLOTS").contains(phase),400,"Giai đoạn lịch không hợp lệ.");
        return phase.equals("FIRST_12_WEEKS")?AcademicSlots.FIRST_TWELVE:AcademicSlots.AFTER_TWELVE;
    }
    private List<ConfiguredSlot> slots(Long semesterId,String phase){
        var base=defaults(phase);
        if(semesterId==null)return base.stream().map(s->new ConfiguredSlot(s.slot(),s.label(),s.startsAt(),s.endsAt(),s.lessonSlots(),null,null)).toList();
        return jdbc.query("SELECT * FROM semester_slot_schedule WHERE semester_id=? AND phase=? ORDER BY slot",(r,n)->{
            var s=base.get(r.getInt("slot")-1);
            return new ConfiguredSlot(s.slot(),s.label(),r.getObject("starts_at",LocalTime.class),r.getObject("ends_at",LocalTime.class),s.lessonSlots(),r.getObject("departure_time",LocalTime.class),r.getObject("arrival_time",LocalTime.class));
        },semesterId,phase);
    }
    public Settings settings(Long semesterId){
        if(semesterId!=null)semesters.get(semesterId);
        return new Settings(semesterId,buffer(),slots(semesterId,"FIRST_12_WEEKS"),slots(semesterId,"PAIRED_SLOTS"),semesterId==null?List.of():semesters.periods(semesterId));
    }
    public static void validateHours(LocalTime start,LocalTime end,LocalTime departure,LocalTime arrival){
        require(start!=null&&end!=null&&start.isBefore(end),400,"Giờ học bắt đầu phải trước giờ kết thúc.");
        require((departure==null)==(arrival==null),400,"Điền đủ thời gian xuất phát và thời gian đến.");
        if(departure!=null)require(departure.isBefore(arrival)&&!arrival.isAfter(start),400,"Thời gian xuất phát phải trước thời gian đến và không muộn hơn giờ bắt đầu slot.");
    }
    private void validateSlots(String phase,List<SlotInput> input){
        require(input!=null&&input.size()==defaults(phase).size()&&input.stream().allMatch(s->s!=null&&s.slot()!=null),400,"Điền đủ các slot của lịch.");
        var ordered=input.stream().sorted(Comparator.comparing(SlotInput::slot)).toList();
        for(int i=0;i<ordered.size();i++){
            var s=ordered.get(i);require(s.slot()==i+1,400,"Slot bị trùng hoặc không hợp lệ.");
            validateHours(s.startsAt(),s.endsAt(),s.departureTime(),s.arrivalTime());
            if(i>0)require(!s.startsAt().isBefore(ordered.get(i-1).endsAt()),400,"Các slot học không được chồng giờ.");
        }
    }
    @Transactional public Settings save(Input input){
        semesters.lock();
        if(input.arrivalBufferMinutes()!=null)jdbc.update("UPDATE academic_schedule_settings SET arrival_buffer_minutes=? WHERE id=1",input.arrivalBufferMinutes());
        var changed=new HashSet<String>();
        var changedDates=new HashSet<LocalDate>();
        if(input.calendarPeriods()!=null){
            require(input.semesterId()!=null,400,"Chọn học kỳ.");
            var semester=semesters.get(input.semesterId());var old=semester.calendarPeriods();var periods=input.calendarPeriods();
            validatePeriods(semester,periods);
            semester.startDate().datesUntil(semester.endDate().plusDays(1)).filter(date->!phase(old,date).equals(phase(periods,date))).forEach(changedDates::add);
            validatePendingRequests(input.semesterId(),changedDates,old,periods);
            jdbc.update("DELETE FROM semester_calendar_period WHERE semester_id=?",input.semesterId());
            for(var p:periods)jdbc.update("INSERT INTO semester_calendar_period(semester_id,phase,start_date,end_date) VALUES (?,?,?,?)",input.semesterId(),p.phase(),p.startDate(),p.endDate());
        }
        if(input.firstTwelveWeeks()!=null||input.pairedSlots()!=null){
            require(input.semesterId()!=null,400,"Chọn học kỳ.");semesters.get(input.semesterId());
            validateSlots("FIRST_12_WEEKS",input.firstTwelveWeeks());validateSlots("PAIRED_SLOTS",input.pairedSlots());
            for(String phase:List.of("FIRST_12_WEEKS","PAIRED_SLOTS")){
                var old=slots(input.semesterId(),phase);
                var values=phase.equals("FIRST_12_WEEKS")?input.firstTwelveWeeks():input.pairedSlots();
                for(var s:values){
                    var previous=old.get(s.slot()-1);
                    if(!Objects.equals(previous.startsAt(),s.startsAt())||!Objects.equals(previous.endsAt(),s.endsAt())||!Objects.equals(previous.departureTime(),s.departureTime())||!Objects.equals(previous.arrivalTime(),s.arrivalTime()))changed.add(phase+":"+s.slot());
                    jdbc.update("UPDATE semester_slot_schedule SET starts_at=?,ends_at=?,departure_time=?,arrival_time=? WHERE semester_id=? AND phase=? AND slot=?",s.startsAt(),s.endsAt(),s.departureTime(),s.arrivalTime(),input.semesterId(),phase,s.slot());
                }
            }
        }
        if(input.semesterId()!=null)retime(input.semesterId(),changed,changedDates);
        return settings(input.semesterId());
    }
    private static String phase(List<CalendarPeriod> periods,LocalDate date){
        return periods.stream().filter(p->!date.isBefore(p.startDate())&&!date.isAfter(p.endDate())).map(CalendarPeriod::phase).findFirst().orElseThrow(()->new ApiException(400,"Ngày chưa có loại lịch áp dụng."));
    }
    private static void validatePeriods(SemesterService.Semester semester,List<CalendarPeriod> periods){
        require(!periods.isEmpty()&&periods.size()<=2&&periods.stream().allMatch(p->p!=null&&p.phase()!=null&&p.startDate()!=null&&p.endDate()!=null),400,"Điền đủ thời gian áp dụng lịch.");
        require(periods.stream().map(CalendarPeriod::phase).distinct().count()==periods.size(),400,"Loại lịch bị trùng.");
        var ordered=periods.stream().sorted(Comparator.comparing(CalendarPeriod::startDate)).toList();
        require(ordered.getFirst().startDate().equals(semester.startDate())&&ordered.getLast().endDate().equals(semester.endDate()),400,"Thời gian áp dụng phải bao phủ học kỳ.");
        for(int i=0;i<ordered.size();i++){
            var p=ordered.get(i);defaults(p.phase());
            require(!p.endDate().isBefore(p.startDate())&&!p.startDate().isBefore(semester.startDate())&&!p.endDate().isAfter(semester.endDate()),400,"Thời gian áp dụng phải nằm trong học kỳ.");
            if(i>0)require(p.startDate().equals(ordered.get(i-1).endDate().plusDays(1)),400,"Thời gian áp dụng không được chồng lấn hoặc bỏ trống ngày.");
        }
    }
    private void validatePendingRequests(long semesterId,Set<LocalDate> changedDates,List<CalendarPeriod> old,List<CalendarPeriod> periods){
        if(changedDates.isEmpty())return;
        record Request(LocalDate date,int slot) {}
        var requests=jdbc.query("SELECT travel_date,slot FROM trip_wishlist WHERE semester_id=? AND status='ACTIVE' AND travel_date>=?",(r,n)->new Request(r.getObject(1,LocalDate.class),r.getInt(2)),semesterId,LocalDate.now(clock));
        requests.addAll(jdbc.query("SELECT d.travel_date,p.slot FROM booking_plan_day d JOIN booking_plan p ON p.id=d.plan_id WHERE p.semester_id=? AND p.status='ACTIVE' AND d.status<>'CANCELLED' AND d.travel_date>=?",(r,n)->new Request(r.getObject(1,LocalDate.class),r.getInt(2)),semesterId,LocalDate.now(clock)));
        for(var request:requests)if(changedDates.contains(request.date())&&request.slot()<=defaults(phase(old,request.date())).size())
            require(request.slot()<=defaults(phase(periods,request.date())).size(),409,"Còn wishlist hoặc lịch đặt dài hạn dùng slot không có trong lịch mới.");
    }
    public AcademicSlots.Day day(Long semesterId,LocalDate date){
        var semester=semesters.resolve(semesterId,date,date);var phase=phase(semester.calendarPeriods(),date);
        int week=(int)(ChronoUnit.DAYS.between(semester.startDate(),date)/7)+1;
        return new AcademicSlots.Day(date,week,phase,slots(semester.semesterId(),phase).stream().map(s->new AcademicSlots.Slot(s.slot(),s.label(),s.startsAt(),s.endsAt(),s.lessonSlots())).toList());
    }
    public List<AcademicSlots.Day> range(long semesterId,LocalDate from,LocalDate to){
        require(!to.isBefore(from)&&ChronoUnit.DAYS.between(from,to)<=366,400,"Khoảng ngày lịch học không hợp lệ.");
        var semester=semesters.get(semesterId);
        return from.datesUntil(to.plusDays(1)).map(date->date.isBefore(semester.startDate())||date.isAfter(semester.endDate())?new AcademicSlots.Day(date,0,"OUTSIDE_SEMESTER",List.of()):day(semesterId,date)).toList();
    }
    public boolean supports(long semesterId,LocalDate date,int slot){return day(semesterId,date).slots().stream().anyMatch(s->s.slot()==slot);}
    public Timing timing(Long semesterId,long routeId,LocalDate date,int slot){return timing(semesterId,routeId,date,slot,null);}
    public Timing timing(Long semesterId,long routeId,LocalDate date,int slot,List<TripTime> overrides){
        var semester=semesters.resolve(semesterId,date,date);var day=day(semester.semesterId(),date);
        var selected=slots(semester.semesterId(),day.phase()).stream().filter(s->s.slot()==slot).findFirst().orElseThrow(()->new ApiException(400,"Ngày này không có slot đã chọn."));
        var route=routes.route(routeId);int duration=route.stops().getLast().offsetMinutes();
        LocalTime departure=selected.departureTime(),arrival=selected.arrivalTime();
        if(overrides!=null){
            require(overrides.stream().map(TripTime::phase).distinct().count()==overrides.size(),400,"Giai đoạn giờ xe bị trùng.");
            var override=overrides.stream().filter(t->t.phase().equals(day.phase())).findFirst();
            if(override.isPresent()){departure=override.get().departureTime();arrival=override.get().arrivalTime();}
        }
        if(departure==null){
            var calculated=AcademicSlots.departure(date,new AcademicSlots.Slot(slot,selected.label(),selected.startsAt(),selected.endsAt(),selected.lessonSlots()),duration,buffer());
            departure=calculated.toLocalTime();arrival=calculated.plusMinutes(duration).toLocalTime();
        }
        validateHours(selected.startsAt(),selected.endsAt(),departure,arrival);
        var start=date.atTime(departure);var end=date.atTime(arrival);
        return new Timing(date,day.week(),day.phase(),slot,selected.label(),date.atTime(selected.startsAt()),date.atTime(selected.endsAt()),start,end,(int)Duration.between(start,end).toMinutes(),(int)Duration.between(end,date.atTime(selected.startsAt())).toMinutes());
    }
    @Transactional public void saveTripTimings(long semesterId,int slot,List<TripTime> values){
        if(values==null||values.isEmpty())return;
        semesters.lock();semesters.get(semesterId);var changed=new HashSet<String>();
        for(var t:values){
            require(changed.add(t.phase()+":"+slot),400,"Giai đoạn giờ xe bị trùng.");
            var selected=slots(semesterId,t.phase()).stream().filter(s->s.slot()==slot).findFirst().orElseThrow(()->new ApiException(400,"Slot không hợp lệ."));
            validateHours(selected.startsAt(),selected.endsAt(),t.departureTime(),t.arrivalTime());
            jdbc.update("UPDATE semester_slot_schedule SET departure_time=?,arrival_time=? WHERE semester_id=? AND phase=? AND slot=?",t.departureTime(),t.arrivalTime(),semesterId,t.phase(),slot);
        }
        retime(semesterId,changed,Set.of());
    }
    public static LocalDateTime stopTime(Timing time,int offset,int total){
        require(total>0&&offset>=0&&offset<=total,400,"Thứ tự điểm dừng không hợp lệ.");
        return time.departureAt().plusSeconds(Duration.between(time.departureAt(),time.arrivalAt()).toSeconds()*offset/total);
    }
    private static String normalized(String text){return text==null?"":text.replaceAll("\\s+","").toUpperCase(Locale.ROOT);}
    private static boolean sharedResource(TripRow a,TripRow b){
        return normalized(a.vehicle()).equals(normalized(b.vehicle()))||(a.vehicleId()!=null&&a.vehicleId().equals(b.vehicleId()))
            ||(a.driverId()!=null&&a.driverId().equals(b.driverId()))||((a.driverId()==null||b.driverId()==null)&&normalized(a.driver()).equals(normalized(b.driver())));
    }
    private void retime(long semesterId,Set<String> changed,Set<LocalDate> changedDates){
        if(changed.isEmpty()&&changedDates.isEmpty())return;
        var now=LocalDateTime.now(clock);var ids=jdbc.queryForList("SELECT id FROM trip WHERE semester_id=? AND status<>'CANCELLED' AND execution_status='READY' AND departure_at>? ORDER BY id FOR UPDATE",Long.class,semesterId,now);
        var planned=new LinkedHashMap<Long,Timing>();var targets=new LinkedHashMap<Long,TripRow>();
        for(long id:ids){
            var trip=routes.trip(id,false);var date=trip.departureAt().toLocalDate();var phase=day(semesterId,date).phase();
            if(!changed.contains(phase+":"+trip.slot())&&!changedDates.contains(date))continue;
            require(supports(semesterId,date,trip.slot()),409,"Lịch mới không có slot "+trip.slot()+" của chuyến "+trip.code()+". Xử lý chuyến trước khi đổi lịch.");
            var time=timing(semesterId,trip.routeId(),date,trip.slot());require(time.departureAt().isAfter(now),409,"Giờ mới của chuyến sắp tới đã qua.");
            BookingOpeningService.resolve(trip.bookingOpeningLead()==null?trip.bookingOpening():null,trip.bookingOpeningLead(),time.departureAt());
            planned.put(id,time);targets.put(id,trip);
        }
        var all=routes.trips();
        for(var a:targets.values())for(var b:all){
            if(a.id()==b.id()||b.status().equals("CANCELLED")||!sharedResource(a,b))continue;
            var at=planned.get(a.id());var bt=planned.get(b.id());var bd=bt==null?b.departureAt():bt.departureAt();var ba=bt==null?b.arrivalAt():bt.arrivalAt();
            require(!at.departureAt().isBefore(ba)||!bd.isBefore(at.arrivalAt()),409,"Giờ mới trùng lịch xe hoặc tài xế. Chưa thay đổi giờ.");
        }
        for(var trip:targets.values()){
            var time=planned.get(trip.id());var opening=BookingOpeningService.resolve(trip.bookingOpeningLead()==null?trip.bookingOpening():null,trip.bookingOpeningLead(),time.departureAt());
            jdbc.update("UPDATE trip SET departure_at=?,arrival_at=?,slot_label=?,class_starts_at=?,class_ends_at=?,staff_booking_opens_at=?,priority_student_booking_opens_at=?,regular_booking_opens_at=? WHERE id=?",time.departureAt(),time.arrivalAt(),time.slotLabel(),time.classStartsAt(),time.classEndsAt(),opening==null?null:opening.staffOpensAt(),opening==null?null:opening.priorityStudentOpensAt(),opening==null?null:opening.regularOpensAt(),trip.id());
            var route=routes.route(trip.routeId());int total=route.stops().getLast().offsetMinutes();
            for(int i=0;i<route.stops().size();i++)jdbc.update("UPDATE trip_stop SET arrival_at=? WHERE trip_id=? AND position=?",stopTime(time,route.stops().get(i).offsetMinutes(),total),trip.id(),i);
            if(!trip.departureAt().equals(time.departureAt())||!trip.arrivalAt().equals(time.arrivalAt())){
                jdbc.update("DELETE FROM booking_checkin_qr WHERE booking_id IN (SELECT id FROM booking WHERE trip_id=?)",trip.id());
                String message="Chuyến "+trip.code()+" đổi giờ: "+time.departureAt().toLocalTime()+"–"+time.arrivalAt().toLocalTime()+".";
                for(long user:jdbc.queryForList("SELECT DISTINCT user_id FROM booking WHERE trip_id=? AND user_id IS NOT NULL AND status='RESERVED'",Long.class,trip.id())){
                    if(jdbc.update("UPDATE user_notification SET message=?,created_at=?,read_at=NULL WHERE user_id=? AND trip_id=?",message,now,user,trip.id())==0)jdbc.update("INSERT INTO user_notification(user_id,trip_id,message,created_at) VALUES (?,?,?,?)",user,trip.id(),message,now);
                }
            }
        }
    }
}
