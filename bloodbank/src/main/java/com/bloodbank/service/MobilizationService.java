package com.bloodbank.service;
import com.bloodbank.model.*;
import com.bloodbank.repository.*;
import com.bloodbank.websocket.Json;
import com.bloodbank.websocket.RealtimeService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
@Service
public class MobilizationService {
  final CampaignRepo campaigns; final RequestRepo requests; final UserRepo users;
  final SmsService sms; final RealtimeService rt;
  @Value("${app.sms.max-recipients:50}") int maxRecipients;
  final ExecutorService pool=Executors.newFixedThreadPool(2, r->{
    Thread t=new Thread(r,"bb-mobilize"); t.setDaemon(true); return t;
  });
  MobilizationService(CampaignRepo c, RequestRepo r, UserRepo u, SmsService s, RealtimeService t){
    campaigns=c; requests=r; users=u; sms=s; rt=t;
  }
  public Map<String,Object> start(Long requestId, Long actorUid){
    BloodRequest req=requests.findById(requestId).orElseThrow(()->new IllegalArgumentException("Request not found."));
    List<String> donorGroups=compatibleDonorGroups(req.getBloodGroup());
    List<AppUser> donors=new ArrayList<>();
    if (!donorGroups.isEmpty() && req.getUnitsNeeded()!=null && req.getUnitsNeeded()>0){
      for (AppUser u:users.findAll()){
        if ("donor".equalsIgnoreCase(u.getRole()) && donorGroups.contains(u.getBloodGroup())
            && u.getPhone()!=null && !u.getPhone().isBlank() && u.isEligible()) donors.add(u);
      }
    }
    int cap=Math.max(1, maxRecipients);
    if (donors.size()>cap) donors=new ArrayList<>(donors.subList(0,cap));
    Campaign c=new Campaign();
    c.setRequestId(req.getRequestId()); c.setFacilityId(req.getFacilityId());
    c.setBloodGroup(req.getBloodGroup()); c.setComponentType(req.getComponentType());
    c.setUrgency(req.getUrgency()); c.setMode(sms.mode()); c.setStatus("Running");
    c.setMatchedCount(donors.size()); c.setMaxRecipients(cap);
    c=campaigns.save(c);
    req.setMatchedDonors(donors.size()); req.setNotifiedDonors(0); req.setRespondedDonors(0);
    req.setLastMobilizedAt(LocalDateTime.now());
    requests.save(req);
    rt.requestUpdated(req);
    rt.mobilization(c, req.getRequesterId(), req.getBloodGroup(), req.getUrgency());
    rt.alert(req.getFacilityId(),"info",false,"SMS donor mobilization started",
      "Notifying "+donors.size()+" eligible "+String.join("/",donorGroups)+" donor(s) for "
      +(req.getUnitsNeeded()==null?1:req.getUnitsNeeded())+" unit(s) of "+req.getBloodGroup()
      +" ("+sms.mode()+").","mobilization");
    final Campaign campaign=c;
    final BloodRequest request=req;
    final List<AppUser> recipients=donors;
    pool.submit(()->{
      String link="https://bloodbank-pme5.vercel.app/donor.html";
      String hospital=request.getHospitalName()==null||request.getHospitalName().isBlank()
        ? "A local hospital" : request.getHospitalName();
      int units=request.getUnitsNeeded()==null?1:request.getUnitsNeeded();
      for (AppUser donor:recipients){
        try {
          String text="URGENT: "+hospital+" needs "+units+" unit(s) of "+request.getBloodGroup()
            +" blood ("+request.getUrgency()+"). If you are an eligible "+donor.getBloodGroup()
            +" donor, book a donation slot now: "+link;
          SmsMessage sent=sms.send(donor.getPhone(), text, donor.getFullName(),
            donor.getBloodGroup(), request.getRequestId(), campaign.getId(),
            donor.getUserId(), request.getFacilityId());
          if ("Failed".equals(sent.getStatus())) campaign.setFailedCount(campaign.getFailedCount()+1);
          else campaign.setSentCount(campaign.getSentCount()+1);
        } catch (Exception e){
          campaign.setFailedCount(campaign.getFailedCount()+1);
        }
        campaign.setLastMobilizedAt(LocalDateTime.now());
        campaigns.save(campaign);
        rt.mobilization(campaign, request.getRequesterId(), request.getBloodGroup(), request.getUrgency());
        req.setNotifiedDonors(campaign.getSentCount());
        requests.save(req);
        rt.requestUpdated(req);
      }
      campaign.setStatus("Completed"); campaign.setFinishedAt(LocalDateTime.now());
      campaigns.save(campaign);
      rt.mobilization(campaign, request.getRequesterId(), request.getBloodGroup(), request.getUrgency());
      rt.alert(request.getFacilityId(),"success",false,"Donor SMS campaign completed",
        campaign.getSentCount()+" donor(s) contacted for "+request.getBloodGroup()
        +" · "+campaign.getMode()+" · "+campaign.getRespondedCount()+" booked so far.","mobilization");
    });
    return Map.of("campaignId", c.getId(), "matched", donors.size(), "mode", sms.mode(),
      "status", "Running", "compatibleDonorGroups", donorGroups);
  }
  /** Donors whose blood group is compatible with a recipient of {@code recipientGroup}. */
  public static List<String> compatibleDonorGroups(String recipientGroup){
    List<String> canReceive=InventoryService.CAN_RECEIVE_FROM.get(recipientGroup);
    if (canReceive==null) return List.of();
    return InventoryService.GROUPS.stream().filter(canReceive::contains).toList();
  }
  /** Called when a donor books a slot; updates every active/recent campaign in real time. */
  public void recordResponse(AppUser donor, Long facilityId){
    LocalDateTime since=LocalDateTime.now().minusHours(24);
    for (Campaign c:campaigns.findAll()){
      if (c.getStartedAt()==null || c.getStartedAt().isBefore(since)) continue;
      if (c.getFacilityId()!=null && facilityId!=null && !c.getFacilityId().equals(facilityId)) continue;
      boolean matches = compatibleDonorGroups(c.getBloodGroup()).contains(donor.getBloodGroup());
      if (!matches) continue;
      c.setRespondedCount(c.getRespondedCount()+1);
      campaigns.save(c);
      var req=requests.findById(c.getRequestId());
      rt.mobilization(c, req.isPresent()?req.get().getRequesterId():null,
        c.getBloodGroup(), c.getUrgency());
      if (req.isPresent()){
        var r=req.get();
        r.setRespondedDonors((r.getRespondedDonors()==null?0:r.getRespondedDonors())+1);
        requests.save(r);
        rt.requestUpdated(r);
      }
      rt.alert(c.getFacilityId(),"success",false,"Donor responded to SMS alert",
        donor.getFullName()+" ("+donor.getBloodGroup()+") booked a donation slot.","mobilization");
    }
  }
  public List<Campaign> recent(){ return campaigns.findTop30ByOrderByIdDesc(); }
  public String publicLink(){ return "https://bloodbank-pme5.vercel.app/donor.html"; }
  public String json(Campaign c){
    return Json.obj().put("campaignId",c.getId()).put("requestId",c.getRequestId())
      .put("status",c.getStatus()).put("mode",c.getMode()).put("matched",c.getMatchedCount())
      .put("sent",c.getSentCount()).put("failed",c.getFailedCount())
      .put("responded",c.getRespondedCount()).put("donated",c.getDonatedCount()).toString();
  }
}
