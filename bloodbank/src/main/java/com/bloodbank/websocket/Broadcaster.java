package com.bloodbank.websocket;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
@Component
public class Broadcaster extends TextWebSocketHandler {
  private final Map<WebSocketSession,ClientInfo> sessions=new ConcurrentHashMap<>();
  @Override public void afterConnectionEstablished(WebSocketSession s){
    Object info=s.getAttributes().get("bb.client");
    sessions.put(s, info instanceof ClientInfo c ? c : new ClientInfo());
  }
  @Override public void afterConnectionClosed(WebSocketSession s, CloseStatus status){ sessions.remove(s); }
  @Override protected void handleTextMessage(WebSocketSession s, TextMessage message) throws Exception {
    ClientInfo info=sessions.get(s); if(info==null) return;
    Map<String,Object> m=Json.parse(message.getPayload());
    String type=String.valueOf(m.getOrDefault("type",""));
    if ("ping".equals(type)){
      sendOne(s, Json.obj().put("type","pong").put("t",m.get("t")).put("serverTime",System.currentTimeMillis()).toString());
    } else if ("subscribe".equals(type)){
      Object fid=m.get("facilityId");
      info.facilityId = fid==null ? "all" : String.valueOf(fid);
      sendOne(s, Json.obj().put("type","subscribed").put("facilityId",info.facilityId).put("role",info.role==null?"public":info.role).toString());
    }
  }
  public void sendPublic(String json, Long facilityId){ deliver(c->c.matchesFacility(facilityId), json); }
  public void sendStaff(String json, Long facilityId){ deliver(c->c.isBloodBankStaff() && c.matchesFacility(facilityId), json); }
  public void sendUser(Long userId, String json){ deliver(c->c.isUser(userId), json); }
  public void sendAll(String json){ deliver(c->true, json); }
  public int size(){ return sessions.size(); }
  private void deliver(Predicate<ClientInfo> filter, String json){
    for (var entry : sessions.entrySet()){
      if (filter.test(entry.getValue())) sendOne(entry.getKey(), json);
    }
  }
  private void sendOne(WebSocketSession s, String json){
    try { synchronized(s){ if(s.isOpen()) s.sendMessage(new TextMessage(json)); } }
    catch (Exception e){ sessions.remove(s); }
  }
}
