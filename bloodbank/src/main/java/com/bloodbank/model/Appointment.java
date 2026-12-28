package com.bloodbank.model;
import jakarta.persistence.*; import lombok.Data; import java.time.LocalDateTime;
@Data @Entity @Table(name="appointments")
public class Appointment {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long appointmentId;
  Long donorId; String centerName, status="Scheduled"; LocalDateTime appointmentDate;
  Double weightKg, hemoglobinLevel;
  Long facilityId, driveId;
  String qrToken, notes, screeningNotes;
  LocalDateTime checkedInAt, updatedAt=LocalDateTime.now();
}
