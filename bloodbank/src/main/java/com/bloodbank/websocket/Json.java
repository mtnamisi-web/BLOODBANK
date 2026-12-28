package com.bloodbank.websocket;
import java.util.*;
/** Dependency-free JSON writer for small real-time payloads. */
public final class Json {
  private Json(){}
  public static Obj obj(){ return new Obj(); }
  public static String str(Object value){
    if (value==null) return "null";
    String s = String.valueOf(value);
    StringBuilder b = new StringBuilder(s.length()+2).append('"');
    for (int i=0;i<s.length();i++){
      char c=s.charAt(i);
      switch(c){
        case '"' -> b.append("\\\"");
        case '\\' -> b.append("\\\\");
        case '\n' -> b.append("\\n");
        case '\r' -> b.append("\\r");
        case '\t' -> b.append("\\t");
        default -> { if (c<0x20) b.append(String.format("\\u%04x",(int)c)); else b.append(c); }
      }
    }
    return b.append('"').toString();
  }
  public static String value(Object v){
    if (v==null) return "null";
    if (v instanceof Number || v instanceof Boolean) return String.valueOf(v);
    if (v instanceof CharSequence) return str(v);
    if (v instanceof Map<?,?> m) return map(m);
    if (v instanceof Collection<?> c) return list(c);
    if (v.getClass().isArray()){
      int n=java.lang.reflect.Array.getLength(v);
      List<Object> l=new ArrayList<>(n);
      for(int i=0;i<n;i++) l.add(java.lang.reflect.Array.get(v,i));
      return list(l);
    }
    return str(v);
  }
  public static String map(Map<?,?> m){
    StringBuilder b=new StringBuilder("{");
    boolean first=true;
    for (var e:m.entrySet()){
      if(!first) b.append(',');
      first=false;
      b.append(str(String.valueOf(e.getKey()))).append(':').append(value(e.getValue()));
    }
    return b.append('}').toString();
  }
  public static String list(Collection<?> c){
    StringBuilder b=new StringBuilder("[");
    boolean first=true;
    for(Object o:c){ if(!first) b.append(','); first=false; b.append(value(o)); }
    return b.append(']').toString();
  }
  public static final class Obj {
    final LinkedHashMap<String,Object> fields=new LinkedHashMap<>();
    public Obj put(String key,Object value){ fields.put(key,value); return this; }
    public String toString(){ return map(fields); }
  }
  /** Minimal JSON object parser for client ping/subscribe messages. */
  public static Map<String,Object> parse(String text){
    Map<String,Object> out=new HashMap<>();
    if (text==null) return out;
    String s=text.trim();
    if (!s.startsWith("{") || !s.endsWith("}")) return out;
    s=s.substring(1,s.length()-1);
    int i=0;
    while(i<s.length()){
      while(i<s.length() && (s.charAt(i)==' '||s.charAt(i)==',')) i++;
      if(i>=s.length()) break;
      int colon=s.indexOf(':',i);
      if(colon<0) break;
      String key=unquote(s.substring(i,colon).trim());
      int start=colon+1;
      while(start<s.length() && s.charAt(start)==' ') start++;
      Object val;
      if(start<s.length() && s.charAt(start)=='"'){
        int j=start+1; StringBuilder sb=new StringBuilder();
        while(j<s.length()){
          char c=s.charAt(j++);
          if(c=='"') break;
          if(c=='\\' && j<s.length()) c=s.charAt(j++);
          sb.append(c);
        }
        val=sb.toString(); i=j;
      } else {
        int j=start;
        while(j<s.length() && s.charAt(j)!=',' && s.charAt(j)!='}') j++;
        String raw=s.substring(start,j).trim(); i=j;
        try { val=Long.valueOf(raw); } catch(Exception e){ try { val=Double.valueOf(raw); } catch(Exception e2){ val=raw; } }
      }
      out.put(key,val);
    }
    return out;
  }
  static String unquote(String s){ return s.startsWith("\"") && s.endsWith("\"") && s.length()>1 ? s.substring(1,s.length()-1) : s; }
}
