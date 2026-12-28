package com.bloodbank.websocket;
import com.bloodbank.repository.UserRepo;
import com.bloodbank.security.Jwt;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.socket.WebSocketHandler;
import java.util.Map;
@Configuration @EnableWebSocket
public class WsConfig implements WebSocketConfigurer {
  final Broadcaster broadcaster; final Jwt jwt; final UserRepo users;
  WsConfig(Broadcaster b, Jwt j, UserRepo u){ broadcaster=b; jwt=j; users=u; }
  @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry r){
    r.addHandler(broadcaster, "/ws")
      .setAllowedOriginPatterns("*")
      .addInterceptors(new HandshakeInterceptor(){
        @Override public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler wsHandler, Map<String,Object> attributes){
          String query=request.getURI().getRawQuery();
          String token=null, facilityId=null;
          if (query!=null) for (String part:query.split("&")){
            String[] kv=part.split("=",2);
            if (kv.length==2){
              String k=java.net.URLDecoder.decode(kv[0], java.nio.charset.StandardCharsets.UTF_8);
              String v=java.net.URLDecoder.decode(kv[1], java.nio.charset.StandardCharsets.UTF_8);
              if ("token".equals(k)) token=v;
              if ("facilityId".equals(k)) facilityId=v;
            }
          }
          attributes.put("bb.client", ClientInfo.from(token, facilityId, jwt, users));
          return true;
        }
        @Override public void afterHandshake(ServerHttpRequest r, ServerHttpResponse s, WebSocketHandler h, Exception e){}
      });
  }
}
