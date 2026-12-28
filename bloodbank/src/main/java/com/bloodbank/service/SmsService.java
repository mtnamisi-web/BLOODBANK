package com.bloodbank.service;
import com.bloodbank.model.SmsMessage;
import com.bloodbank.repository.SmsRepo;
import com.bloodbank.websocket.Json;
import com.bloodbank.websocket.RealtimeService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
@Service
public class SmsService {
  @Value("${africastalking.api-key:}") String apiKey;
  @Value("${africastalking.username:}") String atUsername;
  @Value("${africastalking.sender:}") String sender;
  @Value("${app.sms.simulate-delay-ms:180}") long simulateDelayMs;
  final SmsRepo smsRepo; final RealtimeService rt;
  SmsService(SmsRepo r, RealtimeService t){ smsRepo=r; rt=t; }
  public boolean isLive(){
    return apiKey!=null && apiKey.length()>10 && atUsername!=null && !atUsername.isBlank();
  }
  public String mode(){ return isLive() ? "Africa's Talking" : "SIMULATED"; }
  public SmsMessage send(String phone, String message, String recipientName, String bloodGroup,
      Long requestId, Long campaignId, Long relatedUserId, Long facilityId){
    String to=normalizePhone(phone);
    String provider=mode();
    boolean delivered=false;
    if (isLive()){
      try {
        String body="username="+encode(atUsername)+"&to="+encode(to)+"&message="+encode(message)
          +(sender!=null && !sender.isBlank() ? "&from="+encode(sender) : "");
        HttpRequest req=HttpRequest.newBuilder(URI.create("https://api.africastalking.com/version1/messaging"))
          .timeout(Duration.ofSeconds(10)).header("apiKey", apiKey)
          .header("Content-Type","application/x-www-form-urlencoded")
          .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> res=HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
        delivered = res.statusCode()>=200 && res.statusCode()<300
          && (res.body().contains("SUCCESS") || res.body().contains("Queued"));
      } catch (Exception e){
        System.err.println("[SMS] Africa's Talking delivery failed: "+e.getMessage());
      }
    } else {
      try { Thread.sleep(Math.max(0, simulateDelayMs)); } catch (InterruptedException ignored){}
      delivered=true;
    }
    SmsMessage s=new SmsMessage();
    s.setRecipientPhone(to); s.setRecipientMasked(mask(to));
    s.setRecipientName(recipientName); s.setBloodGroup(bloodGroup);
    s.setMessage(message); s.setProvider(provider);
    s.setStatus(delivered ? (isLive() ? "Sent" : "Simulated") : "Failed");
    s.setRequestId(requestId); s.setCampaignId(campaignId);
    s.setRelatedUserId(relatedUserId); s.setFacilityId(facilityId);
    s=smsRepo.save(s);
    rt.smsSent(s, facilityId);
    return s;
  }
  public static String normalizePhone(String phone){
    if (phone==null) return "";
    String p=phone.replaceAll("[\\s\\-()]","");
    if (p.matches("0[71][0-9]{8}")) return "+254"+p.substring(1);
    if (p.matches("254[71][0-9]{8}")) return "+"+p;
    return p;
  }
  public static String mask(String phone){
    if (phone==null || phone.length()<7) return "***";
    int keep=3;
    return phone.substring(0, Math.min(5, phone.length()-keep))+"***"+phone.substring(phone.length()-keep);
  }
  static String encode(String s){
    try { return java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8); }
    catch (Exception e){ return s; }
  }
}
