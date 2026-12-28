package com.bloodbank.model;
import jakarta.persistence.*; import lombok.Data; import java.time.LocalDate;
@Data @Entity @Table(name="blood_inventory")
public class BloodBag {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long bagId;
  Long donorId; String bloodGroup, componentType, storageLocation, status="Available";
  Integer volumeMl=450; LocalDate collectionDate, expirationDate;
}
