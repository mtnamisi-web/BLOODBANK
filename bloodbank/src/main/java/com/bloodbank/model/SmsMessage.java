package com.bloodbank.model;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;
@Data @Entity @Table(name="sms_messages")
public class SmsMessage {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
  LocalDateTime at=LocalDateTime.now();
  @com.fasterxml.jackson.annotation.JsonIgnore String recipientPhone;
  String recipientMasked, recipientName, bloodGroup;
  @Column(length=600) String message;
  String status, provider;
  Long requestId, campaignId, relatedUserId, facilityId;
}
