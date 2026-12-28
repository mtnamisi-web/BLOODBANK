package com.bloodbank.controller;
import com.bloodbank.model.Appointment;
import com.bloodbank.repository.ApptRepo;
import com.bloodbank.repository.UserRepo;
import com.bloodbank.service.*;
import com.bloodbank.websocket.RealtimeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate; import java.time.LocalDateTime; import java.util.*;
@RestController @RequestMapping("/api/appointments")
public class AppointmentController {
  final ApptRepo appts; final UserRepo users;
  @Autowired(required=false) RealtimeService rt;
  @Autowired(required=false) AuditService audit;
  @Autowired(required=false) DriveStatsService driveStats;
  @Autowired(required=false) MobilizationService mobilization;
  AppointmentController(ApptRepo a, UserRepo u){ appts=a; users=u; }
  @PostMapping ResponseEntity<?> book(@RequestBody Appointment a, Authentication auth){
    Long uid = (Long) Objects.requireNonNull(auth.getPrincipal()); var u = users.findById(Objects.requireNonNull(uid)).orElseThrow();
    if (!u.isEligible()) return ResponseEntity.status(422).body(Map.of("error","You can donate again on "+u.getLastDonationDate().plusDays(56)+" (56-day rule)."));
    if (a.getAppointmentDate()==null || a.getAppointmentDate().isBefore(java.time.LocalDateTime.now())) return ResponseEntity.badRequest().body(Map.of("error","Choose a future date and time."));
    if (a.getWeightKg()!=null && a.getWeightKg()<50) return ResponseEntity.status(422).body(Map.of("error","Enter your weight; donors must weigh at least 50 kg."));
    a.setDonorId(uid); a.setStatus("Scheduled");
    a.setQrToken(StaffController.newCode());
    a.setFacilityId(a.getFacilityId()==null ? (u.getFacilityId()==null?1L:u.getFacilityId()) : a.getFacilityId());
    a.setUpdatedAt(LocalDateTime.now());
    var saved=appts.save(a);
    if (rt!=null) rt.appointmentChanged(saved,"booked",u.getFullName());
    if (driveStats!=null && saved.getDriveId()!=null) driveStats.broadcast(saved.getDriveId());
    if (audit!=null) audit.record(uid,"APPOINTMENT_BOOKED","Appointment",saved.getAppointmentId(),
      null,"Scheduled",saved.getCenterName(),saved.getFacilityId());
    if (mobilization!=null) mobilization.recordResponse(u, saved.getFacilityId());
    return ResponseEntity.ok(saved);
  }
  @GetMapping("/all") List<Appointment> all(){ return appts.findAll(); }
  @GetMapping("/mine") List<Appointment> mine(Authentication auth){ return appts.findByDonorId((Long) Objects.requireNonNull(auth.getPrincipal())); }
  @PutMapping("/{id}/complete") @Transactional ResponseEntity<?> complete(@PathVariable Long id){
    var a = appts.findById(Objects.requireNonNull(id)).orElseThrow();
    if (!"Scheduled".equals(a.getStatus())) return ResponseEntity.status(409).body(Map.of("error","Only scheduled appointments can be completed."));
    if (a.getAppointmentDate()==null || a.getAppointmentDate().isAfter(LocalDateTime.now()))
      return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(Map.of("error","An appointment cannot be completed before its scheduled date and time."));
    a.setStatus("Completed"); a.setUpdatedAt(LocalDateTime.now()); appts.save(a);
    var u = users.findById(Objects.requireNonNull(a.getDonorId())).orElseThrow();
    u.setLastDonationDate(LocalDate.now());
    u.setTotalDonations((u.getTotalDonations()==null?0:u.getTotalDonations())+1);
    users.save(u);
    if (rt!=null) rt.appointmentChanged(a,"completed",u.getFullName());
    if (driveStats!=null && a.getDriveId()!=null) driveStats.broadcast(a.getDriveId());
    if (audit!=null) audit.record(null,"APPOINTMENT_COMPLETED","Appointment",a.getAppointmentId(),
      "Scheduled","Completed",u.getFullName()+" ("+u.getBloodGroup()+")",a.getFacilityId());
    if (mobilization!=null && a.getDriveId()!=null) mobilization.recordResponse(u, a.getFacilityId());
    return ResponseEntity.ok(a);
  }
}
