package com.bloodbank.service;
import com.bloodbank.model.Facility;
import com.bloodbank.repository.FacilityRepo;
import com.bloodbank.websocket.RealtimeService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
@Service
public class LiveMonitorService {
  final InventoryService inventory; final FacilityRepo facilities; final RealtimeService rt;
  final Map<String,Long> lastAlert=new ConcurrentHashMap<>();
  LiveMonitorService(InventoryService i, FacilityRepo f, RealtimeService t){ inventory=i; facilities=f; rt=t; }
  /** Live low-stock and expiry alarms with cooldown so staff are alerted once, not spammed. */
  @Scheduled(fixedDelay=45000, initialDelay=20000)
  public void checkAlerts(){
    Set<Long> ids=new LinkedHashSet<>(); ids.add(1L);
    facilities.findAll().forEach(f->ids.add(f.getId()));
    long now=System.currentTimeMillis();
    for (Long fid:ids){
      String name=facilities.findById(fid).map(Facility::getName).orElse("Blood bank");
      Map<String,Long> s=inventory.summary(fid);
      for (String g:InventoryService.GROUPS){
        long count=s.getOrDefault(g,0L);
        if (count>inventory.lowStockThreshold(fid)) continue;
        String key=fid+":low:"+g;
        Long prev=lastAlert.get(key);
        if (prev!=null && now-prev<300000L) continue;
        lastAlert.put(key,now);
        rt.alert(fid, count==0?"critical":"warning", count==0,
          (count==0?"OUT OF STOCK":"LOW STOCK")+" · "+g,
          count+" available unit(s) of "+g+" at "+name+". Consider donor mobilization or inter-facility transfer.",
          "lowStock");
        if (count==0) rt.publicAlert(fid,"warning",false,"Blood stock alert",
          g+" currently has 0 available units.");
      }
      long expiring=inventory.expiringSoonCount(fid);
      String ekey=fid+":expiry";
      Long eprev=lastAlert.get(ekey);
      if (expiring>0 && (eprev==null || now-eprev>900000L)){
        lastAlert.put(ekey,now);
        rt.alert(fid,"warning",false,"Expiry watch · "+name,
          expiring+" available unit(s) expire within 7 days (Platelets: 2 days). Review stock rotation now.",
          "expiry");
      }
    }
  }
  /** Periodic full-snapshot push so every connected screen converges even after a network blip. */
  @Scheduled(fixedDelay=60000, initialDelay=30000)
  public void converge(){
    try {
      inventory.broadcast(null);
      for (Facility f:facilities.findAll()) inventory.broadcast(f.getId());
    } catch (Exception e){ System.err.println("[LiveMonitor] convergence: "+e.getMessage()); }
  }
}
