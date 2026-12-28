package com.bloodbank.websocket;
import com.bloodbank.repository.UserRepo;
import com.bloodbank.security.Jwt;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
@RestController @RequestMapping("/api/public")
public class SseController {
  final SseHub hub; final Jwt jwt; final UserRepo users;
  SseController(SseHub h, Jwt j, UserRepo u){ hub=h; jwt=j; users=u; }
  @GetMapping(value="/stream", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter stream(@RequestParam(required=false) String token,
      @RequestParam(required=false) String facilityId,
      @RequestParam(required=false) String board){
    return hub.connect(ClientInfo.from(token, facilityId, jwt, users));
  }
}
