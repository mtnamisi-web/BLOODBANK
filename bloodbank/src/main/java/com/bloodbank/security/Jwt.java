package com.bloodbank.security;
import com.bloodbank.model.AppUser;
import io.jsonwebtoken.*; import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value; import org.springframework.stereotype.Component;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;
@Component
public class Jwt {
  private final SecretKey key; private final long hours;
  Jwt(@Value("${app.jwt.secret:}") String s, @Value("${app.jwt.hours:12}") long h){
    key=Keys.hmacShaKeyFor(resolveSecret(s).getBytes(StandardCharsets.UTF_8)); hours=h;
  }
  /** Never ship a hardcoded secret in a public repo: generate and persist a random one locally. */
  static synchronized String resolveSecret(String configured){
    if (configured!=null && configured.length()>=64 && !configured.startsWith("change-this"))
      return configured;
    try {
      Path dir=Paths.get(System.getProperty("user.home"),".bloodbank");
      Files.createDirectories(dir);
      Path file=dir.resolve("jwt-secret.key");
      if (Files.exists(file)){
        String existing=Files.readString(file).trim();
        if (existing.length()>=64) return existing;
      }
      byte[] bytes=new byte[48]; new SecureRandom().nextBytes(bytes);
      String generated=Base64.getEncoder().encodeToString(bytes);
      Files.writeString(file, generated, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
      try { Files.setPosixFilePermissions(file, Set.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ)); }
      catch (Exception ignored){}
      System.out.println("[BLOODY ONLINE] Generated strong local JWT secret at "+file);
      return generated;
    } catch (Exception e){
      throw new IllegalStateException("Cannot initialize JWT signing secret: "+e.getMessage(), e);
    }
  }
  public String make(AppUser u){ return Jwts.builder().subject(u.getEmail()).claim("role",u.getRole()).claim("uid",u.getUserId())
    .expiration(new Date(System.currentTimeMillis()+hours*3600000)).signWith(key).compact(); }
  public Claims read(String t){ return Jwts.parser().verifyWith(key).build().parseSignedClaims(t).getPayload(); }
}
