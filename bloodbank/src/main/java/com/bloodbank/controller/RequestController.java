package com.bloodbank.controller;
import com.bloodbank.model.*;
import com.bloodbank.repository.*;
import com.bloodbank.service.*;
import com.bloodbank.websocket.RealtimeService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.*;
@RestController @RequestMapping("/api")
public class RequestController {
  final RequestRepo reqs; final RealtimeService rt; final MobilizationService mobilization;
  final AuditService audit; final UserRepo users;
  RequestController(RequestRepo r, RealtimeService t, MobilizationService m, AuditService a, UserRepo u){
    reqs=r; rt=t; mobilization=m; audit=a; users=u;
  }
  Long uid(Authentication auth){ return auth!=null && auth.getPrincipal() instanceof Number n ? n.longValue() : null; }
  @PostMapping("/requests")
  BloodRequest create(@RequestBody BloodRequest r, Authentication auth,
      @RequestParam(required=false) String autoMobilize){
    Long actor=uid(auth);
    r.setRequestId(null); r.setRequesterId(actor); r.setStatus("Pending");
    r.setRequestedAt(LocalDateTime.now()); r.setUpdatedAt(LocalDateTime.now());
    var user=actor==null?Optional.<AppUser>empty():users.findById(actor);
    if (r.getFacilityId()==null) r.setFacilityId(user.map(AppUser::getFacilityId).orElse(1L));
    r.setRequesterFacilityId(user.map(AppUser::getFacilityId).orElse(null));
    var s=reqs.save(r);
    rt.requestCreated(s);
    audit.record(actor,"REQUEST_CREATED","BloodRequest",s.getRequestId(),null,s.getStatus(),
      (s.getUrgency()==null?"Normal":s.getUrgency())+" · "+s.getBloodGroup()+" × "+s.getUnitsNeeded()
      +" · "+(s.getHospitalName()==null?"":s.getHospitalName()), s.getFacilityId());
    boolean critical="Critical".equalsIgnoreCase(String.valueOf(s.getUrgency()))
      || "Emergency".equalsIgnoreCase(String.valueOf(s.getUrgency()));
    if (critical && !"false".equalsIgnoreCase(autoMobilize)){
      try { mobilization.start(s.getRequestId(), actor); }
      catch (Exception e){ System.err.println("[Mobilization] auto-start failed: "+e.getMessage()); }
    }
    return s;
  }
  @PostMapping("/requests/{id}/mobilize")
  Map<String,Object> mobilize(@PathVariable Long id, Authentication auth){
    return mobilization.start(id, uid(auth));
  }
  @GetMapping("/requests")
  List<BloodRequest> mine(Authentication auth, @RequestParam(required=false) Long facilityId){
    Long actor=uid(auth);
    return reqs.findByRequesterId(actor==null?-1L:actor).stream()
      .filter(r->InventoryService.matchesFacility(r.getFacilityId(),facilityId)).toList();
  }
  @GetMapping("/admin/requests")
  List<BloodRequest> all(@RequestParam(required=false) Long facilityId){
    if (facilityId==null) return reqs.findAll();
    return reqs.findAll().stream().filter(r->InventoryService.matchesFacility(r.getFacilityId(),facilityId)).toList();
  }
  @GetMapping("/staff/requests")
  List<BloodRequest> staffAll(@RequestParam(required=false) Long facilityId){ return all(facilityId); }
  @PutMapping("/admin/requests/{id}")
  BloodRequest set(@PathVariable Long id, @RequestParam String status,
      @RequestParam(required=false) String notes, Authentication auth){
    return update(id,status,notes,uid(auth));
  }
  @PutMapping("/staff/requests/{id}")
  BloodRequest staffSet(@PathVariable Long id, @RequestParam String status,
      @RequestParam(required=false) String notes, Authentication auth){
    return update(id,status,notes,uid(auth));
  }
  BloodRequest update(Long id, String status, String notes, Long actor){
    var r=reqs.findById(Objects.requireNonNull(id)).orElseThrow();
    String before=r.getStatus();
    if (notes!=null && !notes.isBlank()) r.setNotes(notes);
    r.setStatus(status); r.setUpdatedAt(LocalDateTime.now());
    if ("Approved".equalsIgnoreCase(status)) r.setApprovedBy("staff");
    var s=reqs.save(r);
    audit.record(actor,"REQUEST_STATUS","BloodRequest",s.getRequestId(),before,s.getStatus(),
      s.getBloodGroup()+" × "+s.getUnitsNeeded(),s.getFacilityId());
    rt.requestUpdated(s);
    return s;
  }
}
