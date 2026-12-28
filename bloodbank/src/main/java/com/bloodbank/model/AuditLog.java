package com.bloodbank.model;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;
@Data @Entity @Table(name="audit_logs")
public class AuditLog {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
  LocalDateTime at=LocalDateTime.now();
  String actorEmail, actorRole, action, entityType;
  Long entityId, facilityId;
  String fromStatus, toStatus;
  @Column(length=1000) String details;
}
