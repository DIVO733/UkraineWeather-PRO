package ua.ukraine.weather;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONObject;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/**
 * Meteostat public station catalog and hourly CSV archives (no API key).
 * Retain a single station per coordinate scope so model errors never mix
 * observations from different stations or from a home thermometer.
 */
final class StationObservations {
    private static final String BASE = "https://data.meteostat.net/";
    private static final long HOUR = 3600000L;
    private static final long DAY = 24 * HOUR;
    private static final double MAX_KM = 50.0;
    private static final int MAX_CANDIDATES = 5;
    private static final long CATALOG_MAX = 160L * 1024 * 1024;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(Place.scope(c,"station_observations"), Context.MODE_PRIVATE);
    }
    static JSONObject observations(Context c) { return observations(prefs(c)); }
    private static JSONObject observations(SharedPreferences p) {
        try { return new JSONObject(p.getString("rows","{}")); }
        catch(Exception e) { return new JSONObject(); }
    }
    static String status(Context c) {
        return prefs(c).getString("status","Метеостанция: ожидаем автоматический поиск");
    }
    static String label(Context c) {
        SharedPreferences p=prefs(c);
        String id=p.getString("id","");
        if (id.isEmpty()) return "Метеостанция Meteostat";
        String name=p.getString("name","");
        return "Meteostat · "+(name.isEmpty()?id:name+" ("+id+")")+" · "
            +String.format(Locale.ROOT,"%.1f",p.getFloat("distance",0))+" км";
    }
    static long latestTime(Context c) { return prefs(c).getLong("latest",0); }
    static double latestTemperature(Context c) { return prefs(c).getFloat("temperature",Float.NaN); }
    private static void status(SharedPreferences p,String message) { p.edit().putString("status",message).apply(); }

    static synchronized int fetch(Context c) {
        final SharedPreferences p;
        final double lat,lon;
        synchronized (WeatherWorker.LOCK) {
            p=prefs(c);
            lat=Double.parseDouble(Place.lat(c));
            lon=Double.parseDouble(Place.lon(c));
        }
        long now=System.currentTimeMillis();
        long last=p.getLong("attempt",0);
        if (now>=last && now-last < 6*HOUR) return 0;
        p.edit().putLong("attempt",now).apply();
        try {
            ArrayList<Station> stations=nearby(c,lat,lon,now);
            if(stations.isEmpty()) {
                status(p,"Метеостанция: нет станций в радиусе 50 км");
                return 0;
            }
            // Prefer the same station while it is still reporting.
            String old=p.getString("id","");
            stations.sort((a,b)->{
                if(a.id.equals(old) != b.id.equals(old)) return a.id.equals(old)?-1:1;
                return Double.compare(a.km,b.km);
            });
            boolean failed=false;
            for(int i=0;i<Math.min(MAX_CANDIDATES,stations.size());i++) {
                Station s=stations.get(i);
                try {
                    TreeMap<Long,StationData.Reading> data = load(s.id,now);
                    if(data.isEmpty() || now-data.lastKey()>3*DAY) continue;
                    JSONObject rows = s.id.equals(old)?observations(p):new JSONObject();
                    // Keep already archived measured records if the source has a temporary gap.
                    for(StationData.Reading r:data.values()) {
                        long hour=WeatherAccuracy.hour(r.time+HOUR/2);
                        if(hour>now) continue;
                        String key=Long.toString(hour);
                        JSONObject previous=rows.optJSONObject(key);
                        if(previous!=null && Math.abs(previous.optLong("time")-hour)<Math.abs(r.time-hour)) continue;
                        rows.put(key,new JSONObject().put("time",r.time).put("temperature",r.temp)
                            .put("source","Meteostat "+r.source).put("station",s.id));
                    }
                    Iterator<String> keys=rows.keys();
                    while(keys.hasNext()) {
                        try { if(Long.parseLong(keys.next())<now-WeatherAccuracy.WINDOW) keys.remove(); }
                        catch(Exception e) { keys.remove(); }
                    }
                    StationData.Reading latest=data.lastEntry().getValue();
                    if(s.id.equals(old)&&p.getLong("latest",0)>latest.time) {
                        p.edit().putString("rows",rows.toString()).putString("status","Метеостанция: сохранены прежние наблюдения").apply();
                    } else {
                        p.edit().putString("rows",rows.toString()).putString("id",s.id)
                            .putString("name",s.name).putFloat("distance",(float)s.km)
                            .putLong("latest",latest.time).putFloat("temperature",(float)latest.temp)
                            .putString("status","Метеостанция: получены наблюдения — "+rows.length()).apply();
                    }
                    return rows.length();
                } catch (Exception e) { failed=true; }
            }
            status(p,failed?"Метеостанция: архив временно недоступен или нет свежих наблюдений":
                "Метеостанция: ближайшие станции не дали свежих измерений");
        } catch (Exception e) {
            status(p,"Метеостанция: каталог временно недоступен");
        }
        return 0;
    }

    private static class Station {
        final String id,name; final double km;
        Station(String id,String name,double km){this.id=id;this.name=name;this.km=km;}
    }

    private static HttpURLConnection connect(String address) throws IOException {
        HttpURLConnection conn=(HttpURLConnection)new URL(address).openConnection();
        conn.setConnectTimeout(15000); conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent","UkraineWeather/1.4 (Android; Meteostat observations)");
        return conn;
    }

    private static File catalog(Context c,long now) throws Exception {
        File target=new File(c.getFilesDir(),"meteostat-stations.db");
        if(target.isFile()&& now-target.lastModified()<30*DAY) return target;
        SharedPreferences global=c.getSharedPreferences("meteostat_catalog",Context.MODE_PRIVATE);
        if(now-global.getLong("attempt",0)<6*HOUR) {
            if(target.isFile()) return target;
            throw new IOException("Catalog retry interval");
        }
        global.edit().putLong("attempt",now).apply();
        File tmp=new File(c.getFilesDir(),"meteostat-stations.tmp");
        HttpURLConnection conn=null;
        try {
            conn=connect(BASE+"stations.db");
            if(conn.getResponseCode()!=200) throw new IOException("Catalog HTTP");
            long length=conn.getContentLengthLong();
            if(length>CATALOG_MAX) throw new IOException("Catalog too large");
            long bytes=0;
            long start=System.currentTimeMillis();
            try(InputStream in=new BufferedInputStream(conn.getInputStream());OutputStream out=new FileOutputStream(tmp)) {
                byte[] buffer=new byte[32768]; int n;
                while((n=in.read(buffer))!=-1) {
                    bytes+=n;
                    if(bytes>CATALOG_MAX || System.currentTimeMillis()-start>90000) throw new IOException("Catalog limit");
                    out.write(buffer,0,n);
                }
            }
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(tmp.getPath(),null,SQLiteDatabase.OPEN_READONLY);
                Cursor cursor=db.rawQuery("SELECT 1 FROM stations LIMIT 1",null)) {
                if(!cursor.moveToFirst()) throw new IOException("Empty catalog");
            }
            // renameTo replaces the old file atomically on Android/Linux.
            if(!tmp.renameTo(target)) throw new IOException("Catalog rename failed");
            return target;
        } catch(Exception e) {
            if(target.isFile()) return target;
            throw e;
        } finally { if(conn!=null)conn.disconnect(); tmp.delete(); }
    }

    private static ArrayList<Station> nearby(Context c,double lat,double lon,long now) throws Exception {
        ArrayList<Station> result=new ArrayList<>();
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(catalog(c,now).getPath(),null,SQLiteDatabase.OPEN_READONLY);
            Cursor cursor=db.rawQuery("SELECT * FROM stations WHERE latitude BETWEEN ? AND ? AND longitude BETWEEN ? AND ?",
                new String[]{Double.toString(lat-0.6),Double.toString(lat+0.6),
                    Double.toString(lon-1.0),Double.toString(lon+1.0)})) {
            int id=cursor.getColumnIndex("id");
            if(id<0) id=cursor.getColumnIndex("station");
            if(id<0) id=cursor.getColumnIndex("station_id");
            int la=cursor.getColumnIndexOrThrow("latitude"),lo=cursor.getColumnIndexOrThrow("longitude");
            int name=cursor.getColumnIndex("name");
            if(id<0)throw new IOException("Station ID column missing");
            while(cursor.moveToNext()) {
                if(cursor.isNull(id)||cursor.isNull(la)||cursor.isNull(lo)) continue;
                String key=cursor.getString(id);
                if(!key.matches("[A-Za-z0-9_-]{1,16}")) continue;
                double km=StationData.distance(lat,lon,cursor.getDouble(la),cursor.getDouble(lo));
                if(!Double.isFinite(km)||km>MAX_KM) continue;
                String label=name<0||cursor.isNull(name)?"":cursor.getString(name);
                if(label.isEmpty()) label=stationName(db,key);
                result.add(new Station(key,label,km));
            }
        }
        result.sort(Comparator.comparingDouble(s->s.km));
        return result;
    }

    private static String stationName(SQLiteDatabase db, String id) {
        try(Cursor schema=db.rawQuery("PRAGMA table_info(names)",null)) {
            Set<String> columns=new HashSet<>();
            int ix=schema.getColumnIndexOrThrow("name");
            while(schema.moveToNext()) columns.add(schema.getString(ix));
            String station=columns.contains("station")?"station":columns.contains("station_id")?"station_id":columns.contains("id")?"id":null;
            String lang=columns.contains("language")?"language":columns.contains("lang")?"lang":null;
            if(station==null||!columns.contains("name")) return "";
            String sql="SELECT name FROM names WHERE "+station+"=?"
                +(lang==null?"":" ORDER BY CASE "+lang+" WHEN 'uk' THEN 0 WHEN 'en' THEN 1 ELSE 2 END")
                +" LIMIT 1";
            try(Cursor cur=db.rawQuery(sql,new String[]{id})) {
                return cur.moveToFirst()&&!cur.isNull(0)?cur.getString(0):"";
            }
        } catch(Exception ignored) { return ""; }
    }

    private static TreeMap<Long,StationData.Reading> load(String id,long now) throws Exception {
        TreeMap<Long,StationData.Reading> rows=new TreeMap<>();
        int end=Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).getYear();
        int start=Instant.ofEpochMilli(now-WeatherAccuracy.WINDOW).atZone(ZoneOffset.UTC).getYear();
        for(int year=start;year<=end;year++) {
            HttpURLConnection conn=connect(BASE+"hourly/"+year+"/"+id+".csv.gz");
            try {
                int code=conn.getResponseCode();
                if(code==404) continue;
                if(code!=200) throw new IOException("Archive HTTP "+code);
                try(BufferedReader reader=new BufferedReader(new InputStreamReader(
                        new GZIPInputStream(conn.getInputStream()),StandardCharsets.UTF_8))){
                    String header=reader.readLine();
                    if(header==null) continue;
                    StationData.Parser parser=new StationData.Parser(header);
                    String line; int lines=0;
                    while((line=reader.readLine())!=null) {
                        if(++lines>20000) throw new IOException("Archive too long");
                        StationData.Reading r=parser.parse(line,now,WeatherAccuracy.WINDOW);
                        if(r!=null) rows.put(r.time,r);
                    }
                }
            } finally { conn.disconnect(); }
        }
        return rows;
    }
}
