package com.bloodbank.model;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;
@Data @Entity @Table(name="facilities")
public class Facility {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
  @Column(nullable=false, unique=true) String name;
  String type; String city, county, address, phone;
  Integer lowStockThreshold=3;
  LocalDateTime createdAt=LocalDateTime.now();
}
