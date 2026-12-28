package com.bloodbank.websocket;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
/** Server-Sent Events fallback so real-time works even where WebSocket upgrades are blocked. */
@Component
public class SseHub {
  private final Map<SseEmitter,ClientInfo> emitters=new ConcurrentHashMap<>();
  public SseEmitter connect(ClientInfo info){
    SseEmitter emitter=new SseEmitter(0L);
    emitters.put(emitter, info);
    Runnable remove=()->emitters.remove(emitter);
    emitter.onCompletion(remove); emitter.onTimeout(remove); emitter.onError(e->remove.run());
    sendOne(emitter, Json.obj().put("type","connected").put("mode","sse")
      .put("facilityId",info.facilityId).put("role",info.role==null?"public":info.role)
      .put("serverTime",System.currentTimeMillis()).toString());
    return emitter;
  }
  public void sendPublic(String json, Long facilityId){ deliver(c->c.matchesFacility(facilityId), json); }
  public void sendStaff(String json, Long facilityId){ deliver(c->c.isBloodBankStaff() && c.matchesFacility(facilityId), json); }
  public void sendUser(Long userId, String json){ deliver(c->c.isUser(userId), json); }
  public void sendAll(String json){ deliver(c->true, json); }
  public int size(){ return emitters.size(); }
  private void deliver(Predicate<ClientInfo> filter, String json){
    for (var e:emitters.entrySet()) if (filter.test(e.getValue())) sendOne(e.getKey(), json);
  }
  private void sendOne(SseEmitter emitter, String json){
    try { emitter.send(SseEmitter.event().data(json)); }
    catch (Exception e){ emitters.remove(emitter); }
  }
}
