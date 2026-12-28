package com.bloodbank.controller;
import com.bloodbank.model.*;
import com.bloodbank.repository.*;
import com.bloodbank.service.*;
import com.bloodbank.websocket.Json;
import com.bloodbank.websocket.RealtimeService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
@RestController @RequestMapping("/api/staff")
public class StaffController {
  final FacilityRepo facilities; final InventoryService inventory; final DriveStatsService driveStats;
  final AuditService audit; final SmsRepo smsRepo; final CampaignRepo campaigns;
  final ApptRepo appts; final UserRepo users; final RequestRepo requests; final RealtimeService rt;
  final SmsService sms; final MobilizationService mobilization;
  StaffController(FacilityRepo f, InventoryService i, DriveStatsService d, AuditService a,
      SmsRepo s, CampaignRepo c, ApptRepo ap, UserRepo u, RequestRepo rq, RealtimeService t,
      SmsService sm, MobilizationService m){
    facilities=f; inventory=i; driveStats=d; audit=a; smsRepo=s; campaigns=c;
    appts=ap; users=u; requests=rq; rt=t; sms=sm; mobilization=m;
  }
  static final SecureRandom RANDOM=new SecureRandom();
  static final String CHARS="ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  public static String newCode(){
    StringBuilder b=new StringBuilder("BB");
    for(int i=0;i<7;i++) b.append(CHARS.charAt(RANDOM.nextInt(CHARS.length())));
    return b.toString();
  }
  Long uid(Authentication auth){ return auth!=null && auth.getPrincipal() instanceof Number n ? n.longValue() : null; }
  @GetMapping("/overview")
  public Map<String,Object> overview(@RequestParam(required=false) Long facilityId){
    Map<String,Object> m=new LinkedHashMap<>();
    Map<String,Long> s=inventory.summary(facilityId);
    m.put("serverTime",LocalDateTime.now().toString());
    m.put("facilityId",facilityId);
    m.put("facilities",facilities.findAll());
    m.put("summary",s);
    m.put("totalAvailable",s.values().stream().mapToLong(Long::longValue).sum());
    m.put("lowStock",inventory.lowStockGroups(facilityId,s));
    m.put("quarantine",inventory.quarantineCount(facilityId));
    m.put("expiringSoon",inventory.expiringSoonCount(facilityId));
    var allRequests=requestsFor(facilityId);
    m.put("pendingRequests",allRequests.stream().filter(r->"Pending".equals(r.getStatus())).count());
    m.put("criticalRequests",allRequests.stream().filter(r->
      ("Critical".equalsIgnoreCase(r.getUrgency())||"Emergency".equalsIgnoreCase(r.getUrgency()))
      && !Set.of("Fulfilled","Rejected","Cancelled").contains(r.getStatus())).count());
    m.put("campaigns",campaigns.findTop30ByOrderByIdDesc());
    m.put("smsMode",sms.mode());
    m.put("smsSent",smsRepo.count());
    Map<String,Long> eligible=new TreeMap<>();
    for (AppUser u:users.findAll())
      if ("donor".equalsIgnoreCase(u.getRole()) && u.getBloodGroup()!=null && u.isEligible())
        eligible.merge(u.getBloodGroup(),1L,Long::sum);
    m.put("eligibleDonorsByGroup",eligible);
    m.put("drives",driveStats.liveDrives(facilityId));
    List<Map<String,Object>> auditList=new ArrayList<>();
    for (AuditLog e:audit.recent()){
      Map<String,Object> row=new LinkedHashMap<>();
      row.put("id",e.getId()); row.put("at",e.getAt()); row.put("actorEmail",e.getActorEmail());
      row.put("actorRole",e.getActorRole()); row.put("action",e.getAction());
      row.put("entityType",e.getEntityType()); row.put("entityId",e.getEntityId());
      row.put("fromStatus",e.getFromStatus()); row.put("toStatus",e.getToStatus());
      row.put("details",e.getDetails()); row.put("facilityId",e.getFacilityId());
      auditList.add(row);
      if (auditList.size()>=25) break;
    }
    m.put("audit",auditList);
    return m;
  }
  List<BloodRequest> requestsFor(Long facilityId){
    if (facilityId==null) return requests.findAll();
    return requests.findAll().stream()
      .filter(r->InventoryService.matchesFacility(r.getFacilityId(),facilityId)).toList();
  }
  @GetMapping("/audit") List<AuditLog> audit(){ return audit.recent(); }
  @GetMapping("/sms") List<SmsMessage> sms(){ return smsRepo.findTop100ByOrderByIdDesc(); }
  @GetMapping("/campaigns") List<Campaign> campaignList(){ return campaigns.findTop30ByOrderByIdDesc(); }
  @PostMapping("/facilities")
  Facility addFacility(@RequestBody Facility f, Authentication auth){
    f.setId(null);
    if (f.getLowStockThreshold()==null || f.getLowStockThreshold()<0) f.setLowStockThreshold(3);
    var saved=facilities.save(f);
    audit.record(uid(auth),"FACILITY_ADDED","Facility",saved.getId(),null,saved.getType(),saved.getName(),saved.getId());
    rt.all(Json.obj().put("type","facilities").toString());
    return saved;
  }
  @PutMapping("/facilities/{id}/threshold")
  Facility threshold(@PathVariable Long id, @RequestParam int value, Authentication auth){
    var f=facilities.findById(id).orElseThrow(()->new ConflictException("Facility not found."));
    f.setLowStockThreshold(Math.max(0,value));
    var saved=facilities.save(f);
    audit.record(uid(auth),"THRESHOLD_CHANGED","Facility",saved.getId(),
      null,String.valueOf(value),"Low-stock alert threshold",saved.getId());
    inventory.broadcast(saved.getId());
    return saved;
  }
  @PostMapping("/alerts")
  Map<String,Object> alert(@RequestBody Map<String,Object> body, Authentication auth){
    String level=String.valueOf(body.getOrDefault("level","warning"));
    String title=String.valueOf(body.getOrDefault("title","Blood bank notice"));
    String message=String.valueOf(body.getOrDefault("message",""));
    Long fid=body.get("facilityId") instanceof Number n ? n.longValue() : null;
    boolean sound=Boolean.TRUE.equals(body.get("sound"));
    boolean pub=Boolean.TRUE.equals(body.get("public"));
    rt.alert(fid,level,sound,title,message,"staff");
    if (pub) rt.publicAlert(fid,level,sound,title,message);
    audit.record(uid(auth),"ALERT_BROADCAST","Alert",null,level,title,message,fid);
    return Map.of("ok",true,"sent",pub?"staff and public screens":"staff screens");
  }
  @PostMapping("/inventory/{id}/screen")
  BloodBag screen(@PathVariable Long id, @RequestBody(required=false) Map<String,Object> body, Authentication auth){
    boolean negative=body==null || !"reactive".equalsIgnoreCase(String.valueOf(body.getOrDefault("result","negative")));
    return inventory.screen(id, negative, body==null?null:String.valueOf(body.getOrDefault("notes","")), uid(auth));
  }
  @PutMapping("/inventory/{id}/status")
  BloodBag bagStatus(@PathVariable Long id, @RequestParam String status,
      @RequestParam(required=false) Boolean screened, Authentication auth){
    return inventory.setStatus(id,status,Boolean.TRUE.equals(screened),uid(auth));
  }
  /** QR / pass code check-in and donation workflow at a drive or blood bank desk. */
  @PostMapping("/checkin")
  Map<String,Object> checkin(@RequestBody Map<String,Object> body, Authentication auth){
    String code=String.valueOf(body.getOrDefault("code","")).trim();
    String action=String.valueOf(body.getOrDefault("action","look")).trim().toLowerCase();
    String center=body.get("centerName")==null?null:String.valueOf(body.get("centerName"));
    Long driveId=body.get("driveId") instanceof Number n ? n.longValue() : null;
    Long actor=uid(auth);
    if (code.isEmpty()) throw new IllegalArgumentException("Scan or enter a donor QR pass code.");
    Appointment a=resolve(code,actor,center,driveId);
    AppUser donor=a.getDonorId()==null?null:users.findById(a.getDonorId()).orElse(null);
    String before=a.getStatus();
    String note=body.get("notes")==null?null:String.valueOf(body.get("notes"));
    if (!"look".equals(action)){
      switch(action){
        case "checkin" -> {
          if (!"Scheduled".equals(before)) throw new ConflictException("Appointment is already '"+before+"'; cannot check in.");
          a.setStatus("CheckedIn"); a.setCheckedInAt(LocalDateTime.now());
        }
        case "screen" -> {
          if (!Set.of("Scheduled","CheckedIn").contains(before)) throw new ConflictException("Cannot mark '"+before+"' as screened.");
          a.setStatus("Screened");
          if (note!=null && !note.isBlank()) a.setScreeningNotes(note);
        }
        case "defer" -> {
          if ("Completed".equals(before) || "Deferred".equals(before)) throw new ConflictException("Cannot defer a "+before+" appointment.");
          a.setStatus("Deferred"); if (note!=null && !note.isBlank()) a.setScreeningNotes(note);
        }
        case "complete" -> {
          if (!Set.of("Scheduled","CheckedIn","Screened").contains(before)) throw new ConflictException("Cannot complete a "+before+" appointment.");
          a.setStatus("Completed");
          if (donor!=null){
            donor.setLastDonationDate(LocalDate.now());
            donor.setTotalDonations((donor.getTotalDonations()==null?0:donor.getTotalDonations())+1);
            users.save(donor);
          }
        }
        case "cancel" -> a.setStatus("Cancelled");
        default -> throw new IllegalArgumentException("Unknown desk action: "+action);
      }
      a.setUpdatedAt(LocalDateTime.now());
      appts.save(a);
      audit.record(actor,"APPOINTMENT_"+action.toUpperCase(Locale.ROOT),"Appointment",a.getAppointmentId(),
        before,a.getStatus(),(donor==null?"":donor.getFullName())+" · "+(donor==null?"":donor.getBloodGroup()),a.getFacilityId());
      rt.appointmentChanged(a,action,donor==null?null:donor.getFullName());
      if (a.getDriveId()!=null) driveStats.broadcast(a.getDriveId());
      if ("complete".equals(action) && donor!=null && a.getDriveId()!=null)
        mobilization.recordResponse(donor, a.getFacilityId());
    }
    Map<String,Object> out=new LinkedHashMap<>();
    out.put("appointmentId",a.getAppointmentId()); out.put("status",a.getStatus());
    out.put("fromStatus",before); out.put("action",action);
    out.put("donorName",donor==null?null:donor.getFullName());
    out.put("bloodGroup",donor==null?null:donor.getBloodGroup());
    out.put("phone",donor==null?null:SmsService.mask(donor.getPhone()));
    out.put("eligible",donor!=null && donor.isEligible());
    out.put("lastDonationDate",donor==null?null:donor.getLastDonationDate());
    out.put("totalDonations",donor==null?null:donor.getTotalDonations());
    out.put("driveId",a.getDriveId()); out.put("centerName",a.getCenterName());
    out.put("qrToken",a.getQrToken());
    out.put("message", donor==null ? "Appointment found." : donor.getFullName()
      +" ("+donor.getBloodGroup()+") — "+(donor.isEligible()?"eligible by 56-day rule":"in 56-day deferral")
      +" · status: "+a.getStatus());
    return out;
  }
  @PutMapping("/appointments/{id}")
  Map<String,Object> appointmentAction(@PathVariable Long id, @RequestParam String status,
      @RequestParam(required=false) String notes, Authentication auth){
    var a=appts.findById(id).orElseThrow(()->new ConflictException("Appointment not found."));
    String action=switch(status){
      case "CheckedIn","CheckIn" -> "checkin";
      case "Screened" -> "screen";
      case "Deferred" -> "defer";
      case "Completed" -> "complete";
      case "Cancelled" -> "cancel";
      default -> throw new IllegalArgumentException("Unsupported appointment status: "+status);
    };
    return checkin(Map.of("code","APPT:"+id,"action",action,"notes",notes==null?"":notes), auth);
  }
  Appointment resolve(String code, Long actorUid, String center, Long driveId){
    if (code.toUpperCase(Locale.ROOT).startsWith("APPT:")){
      long id=Long.parseLong(code.substring(5).trim());
      return appts.findById(id).orElseThrow(()->new ConflictException("No appointment #"+id+"."));
    }
    if (code.toUpperCase(Locale.ROOT).startsWith("DONOR:")){
      long donorId=Long.parseLong(code.substring(6).trim());
      AppUser donor=users.findById(donorId).orElseThrow(()->new ConflictException("No donor #"+donorId+"."));
      String token=newCode();
      Appointment a=new Appointment();
      a.setDonorId(donorId); a.setCenterName(center==null||center.isBlank()?"Blood donation centre":center);
      a.setAppointmentDate(LocalDateTime.now().minusMinutes(1)); a.setStatus("Scheduled");
      a.setQrToken(token); a.setDriveId(driveId);
      a.setFacilityId(donor.getFacilityId()==null?1L:donor.getFacilityId());
      a=appts.save(a);
      rt.appointmentChanged(a,"walkin",donor.getFullName());
      if (driveId!=null) driveStats.broadcast(driveId);
      audit.record(actorUid,"WALKIN_CHECKIN","Appointment",a.getAppointmentId(),null,"Scheduled",
        donor.getFullName()+" ("+donor.getBloodGroup()+")",a.getFacilityId());
      return a;
    }
    var byToken=appts.findByQrToken(code.toUpperCase(Locale.ROOT));
    if (!byToken.isEmpty()) return byToken.get(0);
    try {
      long id=Long.parseLong(code);
      return appts.findById(id).orElseThrow(()->new ConflictException("No appointment #"+id+"."));
    } catch (NumberFormatException e){
      throw new IllegalArgumentException("Unrecognized pass code '"+code+"'. Use a BB... QR code, APPT:id, or DONOR:id.");
    }
  }
}
