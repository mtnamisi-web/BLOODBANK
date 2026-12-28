package com.bloodbank.websocket;
import com.bloodbank.model.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.*;
/** Single entry point for every real-time event (pushes to both WebSocket rooms and SSE fallback). */
@Service
public class RealtimeService {
  final Broadcaster ws; final SseHub sse;
  RealtimeService(Broadcaster w, SseHub s){ ws=w; sse=s; }
  public void publicEvent(String json, Long facilityId){ ws.sendPublic(json,facilityId); sse.sendPublic(json,facilityId); }
  public void staffEvent(String json, Long facilityId){ ws.sendStaff(json,facilityId); sse.sendStaff(json,facilityId); }
  public void userEvent(Long userId, String json){ ws.sendUser(userId,json); sse.sendUser(userId,json); }
  public void all(String json){ ws.sendAll(json); sse.sendAll(json); }
  public void connected(Long facilityId){
    all(Json.obj().put("type","connected").put("mode","ws")
      .put("facilityId",facilityId==null?"all":String.valueOf(facilityId))
      .put("serverTime",System.currentTimeMillis()).toString());
  }
  public void inventoryChanged(Long facilityId, Map<String,Long> summary, List<String> lowStock,
      long quarantine, long expiringSoon){
    long total=summary.values().stream().mapToLong(Long::longValue).sum();
    String json=Json.obj().put("type","inventory").put("facilityId",facilityId)
      .put("summary",summary).put("total",total).put("updatedAt",LocalDateTime.now().toString()).toString();
    publicEvent(json, facilityId);
    if (facilityId==null) publicEvent(json, 1L);
    staffEvent(Json.obj().put("type","stockHealth").put("facilityId",facilityId)
      .put("quarantine",quarantine).put("expiringSoon",expiringSoon).put("lowStock",lowStock)
      .put("updatedAt",LocalDateTime.now().toString()).toString(), facilityId);
  }
  public void alert(Long facilityId, String level, boolean sound, String title, String message, String source){
    String json=Json.obj().put("type","alert").put("level",level).put("sound",sound)
      .put("title",title).put("message",message).put("source",source)
      .put("facilityId",facilityId).put("at",LocalDateTime.now().toString()).toString();
    staffEvent(json, facilityId);
    if (facilityId==null) staffEvent(json, 1L);
  }
  public void publicAlert(Long facilityId, String level, boolean sound, String title, String message){
    String json=Json.obj().put("type","publicAlert").put("level",level).put("sound",sound)
      .put("title",title).put("message",message).put("facilityId",facilityId)
      .put("at",LocalDateTime.now().toString()).toString();
    publicEvent(json, facilityId);
    if (facilityId==null) publicEvent(json, 1L);
  }
  public void requestCreated(BloodRequest r){
    Map<String,Object> m=new LinkedHashMap<>();
    m.put("type","request"); m.put("requestId",r.getRequestId()); m.put("patientName",r.getPatientName());
    m.put("hospitalName",r.getHospitalName()); m.put("hospitalCity",r.getHospitalCity());
    m.put("bloodGroup",r.getBloodGroup()); m.put("componentType",r.getComponentType());
    m.put("units",r.getUnitsNeeded()); m.put("unitsNeeded",r.getUnitsNeeded());
    m.put("urgency",r.getUrgency()); m.put("status",r.getStatus());
    m.put("facilityId",r.getFacilityId()); m.put("requestedAt",r.getRequestedAt());
    String json=Json.map(m);
    staffEvent(json, r.getFacilityId());
    if (r.getFacilityId()==null) staffEvent(json, 1L);
    if (r.getRequesterId()!=null) userEvent(r.getRequesterId(), Json.obj()
      .put("type","myRequest").put("action","created").put("requestId",r.getRequestId())
      .put("status",r.getStatus()).put("urgency",r.getUrgency()).put("bloodGroup",r.getBloodGroup())
      .put("unitsNeeded",r.getUnitsNeeded()).toString());
    Map<String,Object> pub=new LinkedHashMap<>();
    pub.put("type","publicRequest"); pub.put("bloodGroup",r.getBloodGroup());
    pub.put("units",r.getUnitsNeeded()); pub.put("urgency",r.getUrgency());
    pub.put("hospitalName",r.getHospitalName()); pub.put("hospitalCity",r.getHospitalCity());
    pub.put("facilityId",r.getFacilityId()); pub.put("requestedAt",r.getRequestedAt());
    boolean critical="Critical".equalsIgnoreCase(r.getUrgency()) || "Emergency".equalsIgnoreCase(r.getUrgency());
    publicEvent(Json.map(pub), r.getFacilityId());
    if (critical){
      String msg=(r.getUnitsNeeded()==null?1:r.getUnitsNeeded())+" unit(s) of "+r.getBloodGroup()+" needed at "
        +(r.getHospitalName()==null?"a local hospital":r.getHospitalName());
      alert(r.getFacilityId(),"critical",true,"CRITICAL BLOOD REQUEST",msg,"request");
      publicEvent(Json.obj().put("type","publicAlert").put("level","critical").put("sound",true)
        .put("title","URGENT BLOOD NEED").put("message",r.getBloodGroup()+" · "
          +(r.getUnitsNeeded()==null?1:r.getUnitsNeeded())+" unit(s) · "+r.getUrgency())
        .put("facilityId",r.getFacilityId()).put("at",LocalDateTime.now().toString()).toString(), r.getFacilityId());
    }
  }
  public void requestUpdated(BloodRequest r){
    Map<String,Object> m=new LinkedHashMap<>();
    m.put("type","requestUpdate"); m.put("requestId",r.getRequestId());
    m.put("status",r.getStatus()); m.put("urgency",r.getUrgency());
    m.put("bloodGroup",r.getBloodGroup()); m.put("unitsNeeded",r.getUnitsNeeded());
    m.put("hospitalName",r.getHospitalName()); m.put("facilityId",r.getFacilityId());
    m.put("matchedDonors",r.getMatchedDonors()); m.put("notifiedDonors",r.getNotifiedDonors());
    m.put("respondedDonors",r.getRespondedDonors());
    staffEvent(Json.map(m), r.getFacilityId());
    if (r.getRequesterId()!=null) userEvent(r.getRequesterId(), Json.obj()
      .put("type","myRequest").put("action","updated").put("requestId",r.getRequestId())
      .put("status",r.getStatus()).put("notifiedDonors",r.getNotifiedDonors())
      .put("respondedDonors",r.getRespondedDonors()).toString());
  }
  public void appointmentChanged(Appointment a, String action, String donorName){
    Map<String,Object> m=new LinkedHashMap<>();
    m.put("type","appointment"); m.put("action",action); m.put("appointmentId",a.getAppointmentId());
    m.put("donorId",a.getDonorId()); m.put("donorName",donorName);
    m.put("centerName",a.getCenterName()); m.put("status",a.getStatus());
    m.put("appointmentDate",a.getAppointmentDate()); m.put("driveId",a.getDriveId());
    m.put("facilityId",a.getFacilityId()); m.put("at",LocalDateTime.now().toString());
    staffEvent(Json.map(m), a.getFacilityId());
    if (a.getDonorId()!=null) userEvent(a.getDonorId(), Json.obj().put("type","myAppointment")
      .put("appointmentId",a.getAppointmentId()).put("status",a.getStatus()).put("action",action).toString());
    publicEvent(Json.obj().put("type","driveEvent").put("action",action)
      .put("driveId",a.getDriveId()).put("status",a.getStatus())
      .put("at",LocalDateTime.now().toString()).toString(), a.getFacilityId());
  }
  public void audit(AuditLog entry){
    staffEvent(Json.obj().put("type","audit").put("id",entry.getId()).put("at",entry.getAt())
      .put("actorEmail",entry.getActorEmail()).put("actorRole",entry.getActorRole())
      .put("action",entry.getAction()).put("entityType",entry.getEntityType())
      .put("entityId",entry.getEntityId()).put("facilityId",entry.getFacilityId())
      .put("fromStatus",entry.getFromStatus()).put("toStatus",entry.getToStatus())
      .put("details",entry.getDetails()).toString(), entry.getFacilityId());
  }
  public void mobilization(Campaign c, Long requesterId, String bloodGroup, String urgency){
    Map<String,Object> m=new LinkedHashMap<>();
    m.put("type","mobilization"); m.put("campaignId",c.getId()); m.put("requestId",c.getRequestId());
    m.put("facilityId",c.getFacilityId()); m.put("bloodGroup",bloodGroup); m.put("urgency",urgency);
    m.put("status",c.getStatus()); m.put("mode",c.getMode());
    m.put("matched",c.getMatchedCount()); m.put("sent",c.getSentCount());
    m.put("failed",c.getFailedCount()); m.put("responded",c.getRespondedCount());
    m.put("donated",c.getDonatedCount()); m.put("startedAt",c.getStartedAt());
    String json=Json.map(m);
    staffEvent(json, c.getFacilityId());
    if (requesterId!=null) userEvent(requesterId, json);
  }
  public void smsSent(SmsMessage sms, Long facilityId){
    staffEvent(Json.obj().put("type","sms").put("id",sms.getId()).put("requestId",sms.getRequestId())
      .put("campaignId",sms.getCampaignId()).put("recipientMasked",sms.getRecipientMasked())
      .put("recipientName",sms.getRecipientName()).put("bloodGroup",sms.getBloodGroup())
      .put("status",sms.getStatus()).put("provider",sms.getProvider())
      .put("at",sms.getAt()).toString(), facilityId);
  }
  public void driveStats(Long facilityId, Map<String,Object> stats){
    String json=Json.obj().put("type","driveStats").put("facilityId",facilityId).put("stats",stats).toString();
    publicEvent(json, facilityId);
    if (facilityId==null) publicEvent(json, 1L);
  }
  @Scheduled(fixedRate=15000)
  public void heartbeat(){
    all(Json.obj().put("type","heartbeat").put("t",System.currentTimeMillis())
      .put("connections",ws.size()+sse.size()).toString());
  }
}
