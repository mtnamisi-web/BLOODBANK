package com.bloodbank.model;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;
@Data @Entity @Table(name="donor_campaigns")
public class Campaign {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
  Long requestId, facilityId;
  String bloodGroup, componentType, urgency, mode="SIMULATED", status="Running";
  Integer matchedCount=0, sentCount=0, failedCount=0, respondedCount=0, donatedCount=0;
  Integer maxRecipients=50;
  LocalDateTime startedAt=LocalDateTime.now(), finishedAt, lastMobilizedAt;
}
