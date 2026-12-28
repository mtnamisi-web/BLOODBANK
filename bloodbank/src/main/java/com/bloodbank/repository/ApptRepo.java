package com.bloodbank.repository;
import com.bloodbank.model.Appointment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ApptRepo extends JpaRepository<Appointment,Long>{
  List<Appointment> findByDonorId(Long id);
  List<Appointment> findByDriveId(Long driveId);
  List<Appointment> findByQrToken(String qrToken);
}
