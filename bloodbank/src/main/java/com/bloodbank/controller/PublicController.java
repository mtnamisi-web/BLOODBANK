package com.bloodbank.controller;
import com.bloodbank.model.*;
import com.bloodbank.repository.*;
import com.bloodbank.service.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.*;
@RestController @RequestMapping("/api")
public class PublicController {
  final FacilityRepo facilities; final InventoryService inventory; final DriveStatsService driveStats;
  final RequestRepo requests; final CampaignRepo campaigns;
  @Value("${app.public-backend-url:}") String publicOverride;
  PublicController(FacilityRepo f, InventoryService i, DriveStatsService d, RequestRepo r, CampaignRepo c){
    facilities=f; inventory=i; driveStats=d; requests=r; campaigns=c;
  }
  @GetMapping("/facilities") List<Facility> listFacilities(){ return facilities.findAll(); }
  @GetMapping("/public/config")
  public Map<String,Object> config(HttpServletRequest req){
    String origin=resolveOrigin(req);
    String host=origin.replaceFirst("^https?://","");
    String ws=(origin.startsWith("https:")?"wss://":"ws://")+host+"/ws";
    Map<String,Object> m=new LinkedHashMap<>();
    m.put("ok",true); m.put("httpOrigin",origin); m.put("wsUrl",ws);
    m.put("sseUrl",origin+"/api/public/stream");
    m.put("originSource",publicOverride!=null && !publicOverride.isBlank()?"env":guessSource(req));
    m.put("serverTime",LocalDateTime.now().toString());
    m.put("facilities",facilities.findAll());
    return m;
  }
  String guessSource(HttpServletRequest req){
    String xfh=req.getHeader("X-Forwarded-Host");
    if (xfh!=null && !xfh.isBlank()) return "X-Forwarded-Host";
    return req.getHeader("Host")!=null ? "Host" : "serverName";
  }
  String first(String value){ return value==null ? "" : value.split(",")[0].trim(); }
  String resolveOrigin(HttpServletRequest req){
    if (publicOverride!=null && !publicOverride.isBlank()) return publicOverride.replaceAll("/+$","");
    String xfProto=first(req.getHeader("X-Forwarded-Proto"));
    String xfHost=first(req.getHeader("X-Forwarded-Host"));
    String host=req.getHeader("Host");
    String scheme=req.getScheme();
    List<String[]> candidates=new ArrayList<>();
    if (!xfHost.isBlank() && !xfHost.contains("127.0.0.1"))
      candidates.add(new String[]{xfProto.isBlank()?"https":xfProto, xfHost});
    if (host!=null && !host.isBlank())
      candidates.add(new String[]{xfProto.isBlank()?scheme:xfProto, host});
    if (!xfHost.isBlank()) candidates.add(new String[]{xfProto.isBlank()?"https":xfProto, xfHost});
    if (host!=null && !host.isBlank()) candidates.add(new String[]{scheme, host});
    for (String[] c:candidates){
      String h=c[1];
      if (h.endsWith(".vercel.app") || h.startsWith("localhost") || h.startsWith("127.0.0.1")) continue;
      return c[0]+"://"+h;
    }
    return scheme+"://"+(host==null?"localhost:8080":host);
  }
  @GetMapping("/public/board")
  public Map<String,Object> board(@RequestParam(required=false) Long facilityId){
    Map<String,Object> m=new LinkedHashMap<>();
    m.put("serverTime",LocalDateTime.now().toString());
    m.put("facilityId",facilityId);
    m.put("facilityName",facilityId==null?"All connected facilities":facilities.findById(facilityId)
      .map(Facility::getName).orElse("Blood bank network"));
    m.put("facilities",facilities.findAll());
    Map<String,Long> s=inventory.summary(facilityId);
    long total=s.values().stream().mapToLong(Long::longValue).sum();
    m.put("summary",s); m.put("totalAvailable",total);
    m.put("lowStock",inventory.lowStockGroups(facilityId,s));
    m.put("drives",driveStats.liveDrives(facilityId));
    List<Map<String,Object>> urgent=new ArrayList<>();
    for (BloodRequest r:requests.findAll()){
      if (facilityId!=null && r.getFacilityId()!=null && !facilityId.equals(r.getFacilityId())) continue;
      if (Set.of("Approved","Fulfilled","Rejected","Cancelled").contains(r.getStatus())) continue;
      if (!"Critical".equalsIgnoreCase(r.getUrgency()) && !"Emergency".equalsIgnoreCase(r.getUrgency())
          && !"Urgent".equalsIgnoreCase(r.getUrgency())) continue;
      Map<String,Object> item=new LinkedHashMap<>();
      item.put("requestId",r.getRequestId()); item.put("bloodGroup",r.getBloodGroup());
      item.put("unitsNeeded",r.getUnitsNeeded()); item.put("urgency",r.getUrgency());
      item.put("hospitalName",r.getHospitalName()); item.put("hospitalCity",r.getHospitalCity());
      item.put("status",r.getStatus()); item.put("requestedAt",r.getRequestedAt());
      item.put("facilityId",r.getFacilityId());
      urgent.add(item);
      if (urgent.size()>=10) break;
    }
    Collections.reverse(urgent);
    m.put("urgentRequests",urgent);
    List<Map<String,Object>> active=new ArrayList<>();
    for (Campaign c:campaigns.findTop30ByOrderByIdDesc()){
      if (facilityId!=null && c.getFacilityId()!=null && !facilityId.equals(c.getFacilityId())) continue;
      if (c.getStartedAt()!=null && c.getStartedAt().isBefore(LocalDateTime.now().minusHours(12))) continue;
      Map<String,Object> item=new LinkedHashMap<>();
      item.put("campaignId",c.getId()); item.put("requestId",c.getRequestId());
      item.put("bloodGroup",c.getBloodGroup()); item.put("urgency",c.getUrgency());
      item.put("matched",c.getMatchedCount()); item.put("sent",c.getSentCount());
      item.put("responded",c.getRespondedCount()); item.put("status",c.getStatus());
      item.put("mode",c.getMode()); item.put("facilityId",c.getFacilityId());
      active.add(item);
      if (active.size()>=6) break;
    }
    m.put("campaigns",active);
    return m;
  }
}
