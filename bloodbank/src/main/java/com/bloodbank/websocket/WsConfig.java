package com.bloodbank.websocket;
import org.springframework.context.annotation.Configuration; import org.springframework.web.socket.config.annotation.*;
import java.util.Objects;
@Configuration @EnableWebSocket
public class WsConfig implements WebSocketConfigurer {
  final Broadcaster b; WsConfig(Broadcaster b){ this.b=b; }
  @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry r){ r.addHandler(Objects.requireNonNull(b),"/ws"); }
}
