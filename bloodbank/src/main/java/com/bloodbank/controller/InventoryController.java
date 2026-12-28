package com.bloodbank.controller;
import com.bloodbank.model.BloodBag;
import com.bloodbank.service.*;
import com.bloodbank.websocket.RealtimeService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequestMapping("/api")
public class InventoryController {
  final InventoryService svc; final RealtimeService rt;
  InventoryController(InventoryService s, RealtimeService t){ svc=s; rt=t; }
  @GetMapping("/inventory/summary") Map<String,Long> summary(@RequestParam(required=false) Long facilityId){
    return svc.summary(facilityId); }
  @GetMapping("/inventory/search")
  ResponseEntity<?> search(@RequestParam("blood_group") String g, @RequestParam(required=false) Long facilityId){
    var r=svc.search(g,facilityId);
    return r==null ? ResponseEntity.badRequest().body(Map.of("error","Unknown blood group.")) : ResponseEntity.ok(r); }
  @PostMapping("/admin/inventory")
  ResponseEntity<?> add(@RequestBody BloodBag b, @RequestParam(required=false) Boolean screened,
      @RequestParam(required=false) Long facilityId, Authentication auth){
    Long uid=auth!=null && auth.getPrincipal() instanceof Number n ? n.longValue() : null;
    return ResponseEntity.ok(svc.add(b, facilityId!=null?facilityId:b.getFacilityId(), Boolean.TRUE.equals(screened), uid));
  }
  @GetMapping("/admin/inventory") List<BloodBag> all(@RequestParam(required=false) Long facilityId){
    return svc.all(facilityId); }
  @PutMapping("/admin/inventory/{id}")
  ResponseEntity<?> status(@PathVariable Long id, @RequestParam String status,
      @RequestParam(required=false) Boolean screened, Authentication auth){
    Long uid=auth!=null && auth.getPrincipal() instanceof Number n ? n.longValue() : null;
    return ResponseEntity.ok(svc.setStatus(id,status,Boolean.TRUE.equals(screened),uid));
  }
  @PostMapping("/admin/inventory/{id}/screen")
  ResponseEntity<?> screen(@PathVariable Long id, @RequestBody(required=false) Map<String,Object> body,
      Authentication auth){
    Long uid=auth!=null && auth.getPrincipal() instanceof Number n ? n.longValue() : null;
    boolean negative=body==null || !"reactive".equalsIgnoreCase(String.valueOf(body.getOrDefault("result","negative")));
    return ResponseEntity.ok(svc.screen(id, negative, body==null?null:String.valueOf(body.get("notes")==null?"":body.get("notes")), uid));
  }
}
