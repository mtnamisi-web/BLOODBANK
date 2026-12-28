package com.bloodbank.repository;
import com.bloodbank.model.BloodRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface RequestRepo extends JpaRepository<BloodRequest,Long>{
  List<BloodRequest> findByRequesterId(Long id);
}
