package com.bloodbank.model;
import jakarta.persistence.*; import lombok.Data; import java.time.LocalDateTime;
@Data @Entity @Table(name="blood_requests")
public class BloodRequest {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long requestId;
  Long requesterId; String patientName, hospitalName, hospitalCity, bloodGroup, componentType, urgency="Normal", status="Pending";
  Integer unitsNeeded; LocalDateTime requestedAt=LocalDateTime.now(), updatedAt;
  Long facilityId, requesterFacilityId;
  String approvedBy, notes;
  Integer matchedDonors=0, notifiedDonors=0, respondedDonors=0;
  LocalDateTime lastMobilizedAt;
}
