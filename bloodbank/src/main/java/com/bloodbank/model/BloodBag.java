package com.bloodbank.model;
import jakarta.persistence.*; import lombok.Data; import java.time.*;
@Data @Entity @Table(name="blood_inventory")
public class BloodBag {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long bagId;
  Long donorId; String bloodGroup, componentType, storageLocation, status="Quarantine";
  Integer volumeMl=450; LocalDate collectionDate, expirationDate;
  Long facilityId, driveId, reservedRequestId;
  @Version Long version;
  LocalDateTime addedAt=LocalDateTime.now(), updatedAt=LocalDateTime.now(), screenedAt;
  String screenedBy, screeningNotes;
}
