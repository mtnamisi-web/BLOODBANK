package com.bloodbank.model;
import jakarta.persistence.*; import lombok.Data; import java.time.*;
@Data @Entity @Table(name="blood_drives")
public class BloodDrive {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long driveId;
  String title, venueAddress, city, contactPhone; LocalDate driveDate; LocalTime startTime, endTime;
  Long facilityId;
  Integer targetUnits=100;
  String organizer;
}
