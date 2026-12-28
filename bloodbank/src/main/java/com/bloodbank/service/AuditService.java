package com.bloodbank.service;
import com.bloodbank.model.*;
import com.bloodbank.repository.*;
import com.bloodbank.websocket.RealtimeService;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.List;
@Service
public class AuditService {
  final AuditRepo repo; final UserRepo users; final RealtimeService rt;
  AuditService(AuditRepo r, UserRepo u, RealtimeService t){ repo=r; users=u; rt=t; }
  public void record(Long actorUid, String action, String entityType, Long entityId,
      String fromStatus, String toStatus, String details, Long facilityId){
    String email="system", role="system";
    if (actorUid!=null) {
      var u=users.findById(actorUid);
      if (u.isPresent()){ email=u.get().getEmail(); role=u.get().getRole(); }
    }
    save(email, role, action, entityType, entityId, fromStatus, toStatus, details, facilityId);
  }
  public void recordSystem(String action, String entityType, Long entityId,
      String fromStatus, String toStatus, String details, Long facilityId){
    save("system@bloodbank.local", "system", action, entityType, entityId, fromStatus, toStatus, details, facilityId);
  }
  void save(String email, String role, String action, String entityType, Long entityId,
      String fromStatus, String toStatus, String details, Long facilityId){
    AuditLog e=new AuditLog();
    e.setAt(LocalDateTime.now()); e.setActorEmail(email); e.setActorRole(role);
    e.setAction(action); e.setEntityType(entityType); e.setEntityId(entityId);
    e.setFromStatus(fromStatus); e.setToStatus(toStatus); e.setDetails(details);
    e.setFacilityId(facilityId);
    e=repo.save(e);
    rt.audit(e);
  }
  public List<AuditLog> recent(){ return repo.findTop150ByOrderByIdDesc(); }
}
