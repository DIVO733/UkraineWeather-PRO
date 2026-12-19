package ua.ukraine.weather;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Pure helpers for Meteostat CSV; only identifiable observation sources. */
final class StationData {
    private static final Set<String> MEASURED = new HashSet<>(Arrays.asList(
        "ghcnh", "isd_lite", "metar", "dwd_hourly", "dwd_poi",
        "gsa_hourly", "gsa_synop", "eccc_hourly", "synop"));

    static boolean isMeasured(String source) {
        if (source == null || source.trim().isEmpty()) return false;
        for (String token : source.trim().toLowerCase(Locale.ROOT).split("\\s+")) {
            if (!MEASURED.contains(token)) return false;
        }
        return true;
    }

    static double distance(double a, double b, double x, double y) {
        double dlat = Math.toRadians(x-a), dlon = Math.toRadians(y-b);
        double h = Math.pow(Math.sin(dlat/2),2)
            + Math.cos(Math.toRadians(a))*Math.cos(Math.toRadians(x))*Math.pow(Math.sin(dlon/2),2);
        return 6371.0*2*Math.asin(Math.sqrt(Math.max(0,Math.min(1,h))));
    }

    static long utcTime(String text) {
        if (text == null) return 0;
        String s = text.trim().replace(' ', 'T');
        try {
            if (s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}")) s += ":00";
            try { return Instant.parse(s).toEpochMilli(); } catch (Exception ignored) {}
            try { return OffsetDateTime.parse(s).toInstant().toEpochMilli(); } catch (Exception ignored) {}
            return LocalDateTime.parse(s, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                .toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (Exception e) { return 0; }
    }

    static List<String> csv(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i=0;i<line.length();i++) {
            char c=line.charAt(i);
            if (c=='"') {
                if (quoted && i+1<line.length() && line.charAt(i+1)=='"') { field.append('"'); i++; }
                else quoted=!quoted;
            } else if (c==',' && !quoted) { out.add(field.toString()); field.setLength(0); }
            else field.append(c);
        }
        out.add(field.toString());
        return out;
    }

    static String field(List<String> row, int index) {
        return index>=0 && index<row.size() ? row.get(index).trim() : "";
    }

    static final class Reading {
        final long time;
        final double temp;
        final String source;
        Reading(long time,double temp,String source) { this.time=time; this.temp=temp; this.source=source; }
    }

    static final class Parser {
        final int time, date, hour, temp, source;
        Parser(String header) {
            List<String> h = csv(header.replace("\uFEFF","").toLowerCase(Locale.ROOT));
            for (int i=0;i<h.size();i++) h.set(i,h.get(i).trim());
            time=h.indexOf("time"); date=h.indexOf("date"); hour=h.indexOf("hour");
            temp=h.indexOf("temp"); source=h.indexOf("temp_source");
            if (temp<0 || source<0 || (time<0 && (date<0 || hour<0))) {
                throw new IllegalArgumentException("Missing observed temperature columns");
            }
        }
        Reading parse(String line,long now,long window) {
            List<String> row=csv(line);
            String src=field(row,source);
            if (!isMeasured(src)) return null;
            String stamp=field(row,time);
            if (hour>=0 && stamp.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                String hh=field(row,hour);
                if(hh.matches("[0-9]{1,2}")) hh=String.format(Locale.ROOT,"%02d:00",Integer.parseInt(hh));
                stamp += "T"+hh;
            } else if (date>=0 && (time<0 || !stamp.contains("-"))) {
                String hh=hour>=0?field(row,hour):stamp;
                if (hh.matches("[0-9]{1,2}")) hh=String.format(Locale.ROOT,"%02d:00",Integer.parseInt(hh));
                stamp=field(row,date)+"T"+hh;
            }
            long t=utcTime(stamp);
            if(t<=0 || t>now || t<now-window) return null;
            try {
                double v=Double.parseDouble(field(row,temp));
                if (!Double.isFinite(v)||v< -70||v>65) return null;
                return new Reading(t,v,src);
            } catch(Exception e) { return null; }
        }
    }
}
