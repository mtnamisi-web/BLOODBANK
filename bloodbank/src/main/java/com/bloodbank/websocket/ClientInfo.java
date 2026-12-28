package com.bloodbank.websocket;
import com.bloodbank.model.AppUser;
import com.bloodbank.repository.UserRepo;
import com.bloodbank.security.Jwt;
import java.util.Optional;
/** Identity and room membership of a connected browser (WebSocket or SSE). */
public class ClientInfo {
  public Long userId;
  public String role, email, facilityId="all";
  public boolean matchesFacility(Long facility){
    if (facility==null || facilityId==null || "all".equals(facilityId)) return true;
    return String.valueOf(facility).equals(facilityId);
  }
  public boolean isBloodBankStaff(){ return "admin".equalsIgnoreCase(role) || "doctor".equalsIgnoreCase(role); }
  public boolean isHospital(){ return "hospital".equalsIgnoreCase(role); }
  public boolean isUser(Long uid){ return uid!=null && uid.equals(userId); }
  public static ClientInfo from(String token, String facilityId, Jwt jwt, UserRepo users){
    ClientInfo c=new ClientInfo();
    boolean explicit = facilityId!=null && !facilityId.isBlank() && !"null".equalsIgnoreCase(facilityId);
    if (explicit) c.facilityId=facilityId.trim();
    if (token!=null && !token.isBlank() && jwt!=null) try {
      var claims=jwt.read(token.trim());
      Object uid=claims.get("uid");
      if (uid instanceof Number n) c.userId=n.longValue();
      Object r=claims.get("role");
      if (r!=null) c.role=r.toString().toLowerCase();
      if (claims.getSubject()!=null){
        c.email=claims.getSubject();
        Optional<AppUser> found=users.findByEmail(c.email);
        if (!explicit && found.isPresent() && found.get().getFacilityId()!=null && "all".equals(c.facilityId))
          c.facilityId=String.valueOf(found.get().getFacilityId());
      }
    } catch (Exception ignored){ c.userId=null; c.role=null; c.email=null; }
    return c;
  }
}
