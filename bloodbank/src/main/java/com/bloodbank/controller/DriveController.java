package com.bloodbank.controller;
import com.bloodbank.model.BloodDrive;
import com.bloodbank.repository.DriveRepo;
import com.bloodbank.service.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
@RestController @RequestMapping("/api")
public class DriveController {
  final DriveRepo drives; final DriveStatsService stats; final AuditService audit;
  DriveController(DriveRepo d, DriveStatsService s, AuditService a){ drives=d; stats=s; audit=a; }
  @GetMapping("/drives")
  List<BloodDrive> upcoming(@RequestParam(required=false) Long facilityId){
    var list=drives.findByDriveDateGreaterThanEqualOrderByDriveDate(LocalDate.now());
    if (facilityId==null) return list;
    return list.stream().filter(d->InventoryService.matchesFacility(d.getFacilityId(),facilityId)).toList();
  }
  @GetMapping("/public/drives/live")
  List<java.util.Map<String,Object>> live(@RequestParam(required=false) Long facilityId){
    return stats.liveDrives(facilityId);
  }
  @PostMapping("/admin/drives")
  BloodDrive add(@RequestBody BloodDrive d, Authentication auth){
    d.setDriveId(null);
    if (d.getFacilityId()==null) d.setFacilityId(1L);
    if (d.getTargetUnits()==null || d.getTargetUnits()<1) d.setTargetUnits(100);
    var saved=drives.save(d);
    Long uid=auth!=null && auth.getPrincipal() instanceof Number n ? n.longValue() : null;
    audit.record(uid,"DRIVE_PUBLISHED","BloodDrive",saved.getDriveId(),null,"Published",
      saved.getTitle()+" · "+saved.getDriveDate(), saved.getFacilityId());
    stats.broadcast(saved.getDriveId());
    return saved;
  }
}
