package ua.ukraine.weather;
import android.content.*; import org.json.*; import java.util.*;
final class Place {
 static SharedPreferences p(Context c){return c.getSharedPreferences("places",0);}
 static String name(Context c){return p(c).getString("name","Херсон");}
 static String lat(Context c){return p(c).getString("lat","46.6354");}
 static String lon(Context c){return p(c).getString("lon","32.6169");}
 static String scope(Context c,String base){return base+"_"+lat(c)+"_"+lon(c);}
 static boolean isKherson(Context c){return Math.abs(Double.parseDouble(lat(c))-46.6354)<0.05 && Math.abs(Double.parseDouble(lon(c))-32.6169)<0.05;}
 static String url(Context c,String u){return u.replace("46.6354",lat(c)).replace("32.6169",lon(c));}
 static JSONArray favorites(Context c){try{return new JSONArray(p(c).getString("favorites","[{\"name\":\"Херсон\",\"lat\":46.6354,\"lon\":32.6169}]"));}catch(Exception e){return new JSONArray();}}
 static void save(Context c,String n,double a,double b){if(!Double.isFinite(a)||!Double.isFinite(b))return;String x=String.format(Locale.US,"%.4f",a),y=String.format(Locale.US,"%.4f",b);try{JSONArray old=favorites(c), next=new JSONArray();next.put(new JSONObject().put("name",n).put("lat",a).put("lon",b));for(int i=0;i<old.length()&&next.length()<20;i++){JSONObject r=old.getJSONObject(i);if(!n.equals(r.optString("name")))next.put(r);}p(c).edit().putString("name",n).putString("lat",x).putString("lon",y).putString("favorites",next.toString()).commit();}catch(Exception e){}}
}