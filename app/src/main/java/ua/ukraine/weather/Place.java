package ua.ukraine.weather;
import android.content.*; import org.json.*; import java.util.*;
final class Place {
 static SharedPreferences p(Context c){return c.getSharedPreferences("places",0);}
 static String name(Context c){return p(c).getString("name","Херсон");}
 static String lat(Context c){return p(c).getString("lat","46.6354");}
 static String lon(Context c){return p(c).getString("lon","32.6169");}
 static boolean cityMode(Context c){return p(c).getBoolean("city_statistics",false);}
 static void setCityMode(Context c,boolean enabled){p(c).edit().putBoolean("city_statistics",enabled).commit();}
 static String cityKey(Context c){
  String n=name(c).trim();
  if(n.equalsIgnoreCase("Херсон")) n="Херсон · Херсонська область";
  if(!n.contains(" · ") || n.startsWith("GPS")) return null;
  String normalized=java.text.Normalizer.normalize(n,java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
  return android.util.Base64.encodeToString(normalized.getBytes(java.nio.charset.StandardCharsets.UTF_8),android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP|android.util.Base64.NO_PADDING);
 }
 static String scope(Context c,String base){
  if(cityMode(c) && (base.equals("weather_accuracy") || base.equals("weather_observations"))){String key=cityKey(c);if(key!=null)return base+"_city_"+key;}
  return base+"_"+lat(c)+"_"+lon(c);
 }
 static boolean isKherson(Context c){return Math.abs(Double.parseDouble(lat(c))-46.6354)<0.05 && Math.abs(Double.parseDouble(lon(c))-32.6169)<0.05;}
 static String url(Context c,String u){return u.replace("46.6354",lat(c)).replace("32.6169",lon(c));}
 static JSONArray favorites(Context c){try{return new JSONArray(p(c).getString("favorites","[{\"name\":\"Херсон\",\"lat\":46.6354,\"lon\":32.6169}]"));}catch(Exception e){return new JSONArray();}}
 static void save(Context c,String n,double a,double b){if(!Double.isFinite(a)||!Double.isFinite(b))return;String x=String.format(Locale.US,"%.4f",a),y=String.format(Locale.US,"%.4f",b);try{JSONArray old=favorites(c), next=new JSONArray();next.put(new JSONObject().put("name",n).put("lat",a).put("lon",b));for(int i=0;i<old.length()&&next.length()<20;i++){JSONObject r=old.getJSONObject(i);if(!n.equals(r.optString("name")))next.put(r);}p(c).edit().putString("name",n).putString("lat",x).putString("lon",y).putString("favorites",next.toString()).commit();}catch(Exception e){}}
}