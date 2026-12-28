package com.bloodbank.service;
import com.bloodbank.model.*;
import com.bloodbank.repository.*;
import com.bloodbank.websocket.Broadcaster;
import com.bloodbank.websocket.RealtimeService;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
@Service
public class InventoryService {
  public static final List<String> GROUPS = List.of("A+","A-","B+","B-","AB+","AB-","O+","O-");
  public static final Map<String,List<String>> CAN_RECEIVE_FROM = Map.of(
    "A+",List.of("A+","A-","O+","O-"), "A-",List.of("A-","O-"),
    "B+",List.of("B+","B-","O+","O-"), "B-",List.of("B-","O-"),
    "AB+",GROUPS, "AB-",List.of("A-","B-","AB-","O-"),
    "O+",List.of("O+","O-"), "O-",List.of("O-"));
  public static final Map<String,Integer> SHELF_DAYS = Map.of(
    "Platelets",5,"Red Blood Cells",42,"Whole Blood",42,"Plasma",365);
  public static final Map<String,List<String>> NEXT_STATUS = Map.of(
    "Quarantine",List.of("Available","Discarded","Expired"),
    "Available",List.of("Reserved","Discarded","Expired"),
    "Reserved",List.of("Issued","Dispatched","Available","Discarded","Expired"),
    "Issued",List.of(), "Dispatched",List.of(), "Expired",List.of(), "Discarded",List.of());
  public static final List<String> VALID_STATUSES = List.of("Quarantine","Available","Reserved","Issued","Dispatched","Expired","Discarded");
  final BagRepo bags; final FacilityRepo facilities; final RealtimeService rt; final AuditService audit;
  InventoryService(BagRepo b, FacilityRepo f, RealtimeService t, AuditService a){ bags=b; facilities=f; rt=t; audit=a; }
  public static boolean matchesFacility(Long bagFacility, Long filter){
    return filter==null || bagFacility==null || filter.equals(bagFacility);
  }
  public Map<String,Long> summary(){ return summary(null); }
  public Map<String,Long> summary(Long facilityId){
    bags.expireNonIssued(LocalDate.now());
    Map<String,Long> m=new LinkedHashMap<>(); GROUPS.forEach(g->m.put(g,0L));
    for (var b : bags.findByStatus("Available"))
      if (matchesFacility(b.getFacilityId(),facilityId))
        m.merge(b.getBloodGroup(),1L,Long::sum);
    return m;
  }
  public List<BloodBag> all(){ return all(null); }
  public List<BloodBag> all(Long facilityId){
    bags.expireNonIssued(LocalDate.now());
    if (facilityId==null) return bags.findAll();
    return bags.findAll().stream().filter(b->matchesFacility(b.getFacilityId(),facilityId)).toList();
  }
  public Map<String,Object> search(String group){ return search(group,null); }
  public Map<String,Object> search(String group, Long facilityId){
    var groups=CAN_RECEIVE_FROM.get(group); if (groups==null) return null;
    bags.expireNonIssued(LocalDate.now()); Map<String,Long> counts=new TreeMap<>();
    for (var b : bags.findByStatusAndBloodGroupIn("Available",groups))
      if (matchesFacility(b.getFacilityId(),facilityId))
        counts.merge(b.getBloodGroup()+" \u2014 "+b.getComponentType(),1L,Long::sum);
    return Map.of("requested",group,"compatibleGroups",groups,"available",counts);
  }
  public BloodBag add(BloodBag b){ return add(b,null,false,null); }
  public BloodBag add(BloodBag b, Long defaultFacilityId, boolean screened, Long actorUid){
    if (!GROUPS.contains(b.getBloodGroup())) throw new ConflictException("Choose a valid blood group.");
    if (b.getComponentType()==null || !SHELF_DAYS.containsKey(b.getComponentType()))
      throw new ConflictException("Choose a valid blood component.");
    if (b.getCollectionDate()==null) b.setCollectionDate(LocalDate.now());
    b.setExpirationDate(b.getCollectionDate().plusDays(SHELF_DAYS.getOrDefault(b.getComponentType(),42)));
    b.setStatus(screened ? "Available" : "Quarantine");
    if (screened){
      b.setScreenedAt(LocalDateTime.now());
      b.setScreenedBy(actorUid==null?"staff":String.valueOf(actorUid));
      b.setScreeningNotes("Released on entry (screening confirmed)");
    }
    if (b.getFacilityId()==null) b.setFacilityId(defaultFacilityId);
    b.setAddedAt(LocalDateTime.now()); b.setUpdatedAt(LocalDateTime.now());
    var saved=bags.save(b);
    audit.record(actorUid, screened?"BAG_ADDED_SCREENED":"BAG_COLLECTED", "BloodBag", saved.getBagId(),
      null, saved.getStatus(), saved.getBloodGroup()+" "+saved.getComponentType()
      +" (drive "+(saved.getDriveId()==null?"none":saved.getDriveId())+")", saved.getFacilityId());
    broadcast(saved.getFacilityId());
    return saved;
  }
  /** Mandatory laboratory screening gate before a quarantined bag may be issued. */
  public BloodBag screen(Long id, boolean negative, String notes, Long actorUid){
    BloodBag b=bags.findById(id).orElseThrow(()->new ConflictException("Blood bag not found."));
    if (!"Quarantine".equals(b.getStatus()))
      throw new ConflictException("Only bags in Quarantine can be screened. This bag is "+b.getStatus()+".");
    String before=b.getStatus();
    b.setScreenedAt(LocalDateTime.now());
    b.setScreenedBy(actorUid==null?"staff":String.valueOf(actorUid));
    b.setScreeningNotes(notes==null||notes.isBlank()
      ? (negative?"HIV / Hep B / Hep C / Syphilis non-reactive": "Reactive on screening")
      : notes);
    b.setStatus(negative?"Available":"Discarded");
    b.setUpdatedAt(LocalDateTime.now());
    var saved=bags.save(b);
    audit.record(actorUid, negative?"BAG_RELEASED":"BAG_DISCARDED_REACTIVE","BloodBag",saved.getBagId(),
      before,saved.getStatus(),saved.getScreeningNotes(),saved.getFacilityId());
    if (!negative) rt.alert(saved.getFacilityId(),"critical",false,"Reactive screening result",
      "Bag #"+saved.getBagId()+" ("+saved.getBloodGroup()+") was discarded after reactive screening.","screening");
    broadcast(saved.getFacilityId());
    return saved;
  }
  public BloodBag setStatus(Long id, String requested){ return setStatus(id,requested,false,null); }
  public BloodBag setStatus(Long id, String requested, boolean screenedOverride, Long actorUid){
    BloodBag b=bags.findById(id).orElseThrow(()->new ConflictException("Blood bag not found."));
    String from=b.getStatus()==null?"Unknown":b.getStatus();
    String to=canonical(requested);
    if (to==null) throw new ConflictException("Unknown blood bag status: "+requested);
    List<String> allowed=NEXT_STATUS.getOrDefault(from,List.of());
    if (!allowed.contains(to))
      throw new ConflictException("Cannot change bag from "+from+" to "+to
        +". Allowed next state(s): "+(allowed.isEmpty()?"none (terminal)":String.join(", ",allowed))+".");
    if ("Quarantine".equals(from) && "Available".equals(to) && !screenedOverride)
      throw new ConflictException("A quarantined bag must pass TTI screening before it can become Available. Use 'Screen & release'.");
    b.setStatus(to); b.setUpdatedAt(LocalDateTime.now());
    if ("Available".equals(to)){
      if (screenedOverride && b.getScreenedAt()==null){
        b.setScreenedAt(LocalDateTime.now());
        b.setScreenedBy(actorUid==null?"staff":String.valueOf(actorUid));
        b.setScreeningNotes("Screening confirmed by staff");
      }
      if ("Reserved".equals(from)) b.setReservedRequestId(null);
    }
    var saved=bags.save(b);
    audit.record(actorUid,"BAG_STATUS","BloodBag",saved.getBagId(),from,to,
      saved.getBloodGroup()+" "+saved.getComponentType(),saved.getFacilityId());
    broadcast(saved.getFacilityId());
    return saved;
  }
  static String canonical(String status){
    if (status==null) return null;
    for (String s:VALID_STATUSES) if (s.equalsIgnoreCase(status.trim())) return s;
    return null;
  }
  public long quarantineCount(Long facilityId){
    return bags.findByStatus("Quarantine").stream().filter(b->matchesFacility(b.getFacilityId(),facilityId)).count();
  }
  public long expiringSoonCount(Long facilityId){
    LocalDate today=LocalDate.now();
    return bags.findByStatus("Available").stream()
      .filter(b->matchesFacility(b.getFacilityId(),facilityId))
      .filter(b->b.getExpirationDate()!=null)
      .filter(b->{
        long days=java.time.temporal.ChronoUnit.DAYS.between(today,b.getExpirationDate());
        return days>=0 && days<=("Platelets".equals(b.getComponentType())?2:7);
      }).count();
  }
  public int lowStockThreshold(Long facilityId){
    return facilityId==null ? 3 : facilities.findById(facilityId)
      .map(f->f.getLowStockThreshold()==null?3:f.getLowStockThreshold()).orElse(3);
  }
  public List<String> lowStockGroups(Long facilityId, Map<String,Long> summary){
    int threshold=lowStockThreshold(facilityId);
    return GROUPS.stream().filter(g->summary.getOrDefault(g,0L)<=threshold).toList();
  }
  public void broadcast(Long facilityId){
    Map<String,Long> s=summary(facilityId);
    rt.inventoryChanged(facilityId, s, lowStockGroups(facilityId,s),
      quarantineCount(facilityId), expiringSoonCount(facilityId));
  }
}
