package com.bloodbank.repository;
import com.bloodbank.model.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface AuditRepo extends JpaRepository<AuditLog,Long>{
  List<AuditLog> findTop150ByOrderByIdDesc();
}
