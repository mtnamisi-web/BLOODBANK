package com.bloodbank.repository;
import com.bloodbank.model.Campaign;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface CampaignRepo extends JpaRepository<Campaign,Long>{
  List<Campaign> findTop30ByOrderByIdDesc();
}
