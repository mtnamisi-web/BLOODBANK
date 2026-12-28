package com.bloodbank.controller;
import com.bloodbank.service.ConflictException;
import com.bloodbank.service.InventoryService;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.NoSuchElementException;
@RestControllerAdvice
public class ApiExceptionHandler {
  final InventoryService inventory;
  ApiExceptionHandler(InventoryService i){ inventory=i; }
  @ExceptionHandler(ConflictException.class)
  ResponseEntity<?> conflict(ConflictException e){ return ResponseEntity.status(409).body(Map.of("error",e.getMessage())); }
  @ExceptionHandler(OptimisticLockingFailureException.class)
  ResponseEntity<?> lock(OptimisticLockingFailureException e){
    try { inventory.broadcast(null); } catch (Exception ignored){}
    return ResponseEntity.status(409).body(Map.of("error",
      "This bag or record was just changed by another staff member. Live data has been refreshed \u2014 please retry."));
  }
  @ExceptionHandler({IllegalArgumentException.class, NoSuchElementException.class})
  ResponseEntity<?> bad(Exception e){ return ResponseEntity.badRequest().body(Map.of("error",e.getMessage())); }
}
