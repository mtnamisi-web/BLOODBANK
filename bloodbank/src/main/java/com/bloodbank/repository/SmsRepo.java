package com.bloodbank.repository;
import com.bloodbank.model.SmsMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface SmsRepo extends JpaRepository<SmsMessage,Long>{
  List<SmsMessage> findTop100ByOrderByIdDesc();
}
