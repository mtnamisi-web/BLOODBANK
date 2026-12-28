package com.bloodbank.repository;
import com.bloodbank.model.BloodDrive;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate; import java.util.List;
public interface DriveRepo extends JpaRepository<BloodDrive,Long>{
  List<BloodDrive> findByDriveDateGreaterThanEqualOrderByDriveDate(LocalDate d);
  List<BloodDrive> findAllByOrderByDriveDateDesc();
}
