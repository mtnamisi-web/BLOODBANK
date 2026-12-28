package com.bloodbank.repository;
import com.bloodbank.model.Facility;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface FacilityRepo extends JpaRepository<Facility,Long>{
  Optional<Facility> findByNameIgnoreCase(String name);
}
