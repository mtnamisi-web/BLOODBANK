package com.bloodbank.service;
import com.bloodbank.model.*;
import com.bloodbank.repository.*;
import com.bloodbank.websocket.RealtimeService;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.util.*;
@Service
public class DriveStatsService {
  final DriveRepo drives; final ApptRepo appts; final BagRepo bags; final RealtimeService rt;
  DriveStatsService(DriveRepo d, ApptRepo a, BagRepo b, RealtimeService t){ drives=d; appts=a; bags=b; rt=t; }
  public Map<String,Object> statsFor(Long driveId){
    BloodDrive d=drives.findById(driveId).orElse(null);
    Map<String,Object> m=new LinkedHashMap<>();
    if (d==null) return Map.of("driveId",driveId,"error","Drive not found");
    m.put("driveId",d.getDriveId()); m.put("title",d.getTitle());
    m.put("venueAddress",d.getVenueAddress()); m.put("city",d.getCity());
    m.put("driveDate",d.getDriveDate()); m.put("startTime",d.getStartTime());
    m.put("endTime",d.getEndTime()); m.put("facilityId",d.getFacilityId());
    m.put("targetUnits",d.getTargetUnits()==null?100:d.getTargetUnits());
    m.put("organizer",d.getOrganizer());
    int registered=0, checkedIn=0, screened=0, completed=0, deferred=0;
    for (Appointment a:appts.findByDriveId(driveId)){
      registered++;
      String st=a.getStatus();
      if (Set.of("CheckedIn","Screened","Completed").contains(st)) checkedIn++;
      if (Set.of("Screened","Completed").contains(st)) screened++;
      if ("Completed".equals(st)) completed++;
      if ("Deferred".equals(st)) deferred++;
    }
    m.put("registered",registered); m.put("checkedIn",checkedIn);
    m.put("screened",screened); m.put("completed",completed); m.put("deferred",deferred);
    Map<String,Integer> byGroup=new TreeMap<>();
    int unitsCollected=0;
    for (BloodBag b:bags.findAll()){
      if (!driveId.equals(b.getDriveId()) || "Discarded".equals(b.getStatus()) || "Expired".equals(b.getStatus())) continue;
      unitsCollected++;
      byGroup.merge(b.getBloodGroup()==null?"?":b.getBloodGroup(),1,Integer::sum);
    }
    m.put("unitsCollected",unitsCollected); m.put("byGroup",byGroup);
    return m;
  }
  public List<Map<String,Object>> liveDrives(Long facilityId){
    LocalDate floor=LocalDate.now().minusDays(30);
    List<Map<String,Object>> out=new ArrayList<>();
    for (BloodDrive d:drives.findAllByOrderByDriveDateDesc()){
      if (d.getDriveDate()!=null && d.getDriveDate().isBefore(floor)) continue;
      if (facilityId!=null && d.getFacilityId()!=null && !facilityId.equals(d.getFacilityId())) continue;
      out.add(statsFor(d.getDriveId()));
    }
    return out;
  }
  public void broadcast(Long driveId){
    Map<String,Object> stats=statsFor(driveId);
    Object fid=stats.get("facilityId");
    rt.driveStats(fid instanceof Long l ? l : null, stats);
  }
}
