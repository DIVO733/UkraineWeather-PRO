package ua.ukraine.weather;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.text.*;
import java.util.*;

/** Additive UI features: does not replace the existing model, observations or widget pipeline. */
final class SmartPro {
    private SmartPro() {}
    static double at(JSONObject j, String k, int i) {
        JSONArray a = j.optJSONArray(k);
        return a == null || i < 0 || i >= a.length() ? Double.NaN : a.optDouble(i, Double.NaN);
    }
    static String n(double d) {return Double.isFinite(d) ? String.format(Locale.getDefault(), "%.1f", d) : "—";}
    static void renderCurrent(MainActivity a, LinearLayout box, JSONObject c, JSONObject h) {
        double feels = c.optDouble("apparent_temperature", Double.NaN);
        a.text(box, "🌡 Ощущается: " + n(feels) + " °C", 16, MainActivity.WHITE, false);
        JSONArray times = h.optJSONArray("time");
        int idx = 0;
        String now = a.date(System.currentTimeMillis(), "yyyy-MM-dd'T'HH':00'");
        if (times != null) while (idx + 1 < times.length() && times.optString(idx).compareTo(now) < 0) idx++;
        double p0 = c.optDouble("surface_pressure", Double.NaN);
        double p3 = at(h, "surface_pressure", idx + 3);
        double delta = p3 - p0;
        String trend = !Double.isFinite(delta) ? "нет данных" :
                (delta > 1 ? "↗ растёт" : delta < -1 ? "↘ падает" : "→ стабильно") + " (" + n(delta) + " гПа / 3 ч)";
        a.text(box, "📊 Давление: " + trend, 15, MainActivity.BLUE, false);
        double t = c.optDouble("temperature_2m", Double.NaN);
        double prob = at(h, "precipitation_probability", idx);
        int code = c.optInt("weather_code", -1);
        String risk = "низкий";
        if (Double.isFinite(t) && t <= 1.5 && t >= -12 &&
                ((Double.isFinite(prob) && prob >= 40) || code == 51 || code == 53 || code == 55 || code == 56 || code == 57 || code == 61 || code == 63 || code == 66 || code == 67 || code == 71 || code == 73 || code == 75 || code == 80 || code == 81 || code == 82)) risk = "повышенный";
        else if (Double.isFinite(t) && t <= 2 && (Double.isFinite(prob) && prob >= 20)) risk = "умеренный";
        a.text(box, "🧊 Риск гололёда: " + risk, 16, "повышенный".equals(risk) ? MainActivity.ORANGE : MainActivity.MUTED, false);
        a.text(box, "Оценка по температуре и осадкам; не подтверждение состояния дороги.", 12, MainActivity.MUTED, false);
    }
    static String type(int c) {
        if (c == 56 || c == 57 || c == 66 || c == 67) return "ледяные осадки";
        if ((c >= 71 && c <= 77) || c == 85 || c == 86) return "снег";
        if ((c >= 51 && c <= 55) || (c >= 61 && c <= 65) || (c >= 80 && c <= 82)) return "дождь / морось";
        if (c >= 95 && c <= 99) return "гроза";
        return "тип не определён";
    }
    static void renderAdaptive(MainActivity a, LinearLayout box, JSONObject h, int start, int interval) {
        JSONArray times = h.optJSONArray("time");
        int end = times == null ? start : Math.min(times.length(), start + 24 / interval);
        double[] max = {Double.NaN, Double.NaN, Double.NaN};
        int[] hours = {3, 6, 24};
        int first = -1, ice = -1;
        boolean known = false;
        for (int i = start; i < end; i++) {
            double prob = at(h,"precipitation_probability",i);
            double t = at(h,"temperature_2m",i);
            int code = (int)at(h,"weather_code",i);
            for (int k=0;k<hours.length;k++) if ((i-start)*interval < hours[k] && Double.isFinite(prob))
                max[k] = Double.isFinite(max[k]) ? Math.max(max[k],prob) : prob;
            boolean wet = !type(code).equals("тип не определён");
            if (first < 0 && (wet || (Double.isFinite(prob) && prob >= 50))) first = i;
            if (Double.isFinite(t) && (Double.isFinite(prob) || code > 0)) known = true;
            if (ice < 0 && ((code == 56 || code == 57 || code == 66 || code == 67) ||
                    (Double.isFinite(t) && t <= 1.5 && (wet || (Double.isFinite(prob) && prob >= 40))))) ice = i;
        }
        for (int k=0;k<hours.length;k++) a.text(box,"Макс. вероятность осадков за " + hours[k] + " ч: " +
                (Double.isFinite(max[k]) ? Math.round(max[k])+"%" : "нет данных"),14,
                Double.isFinite(max[k]) && max[k]>=70 ? MainActivity.ORANGE : MainActivity.WHITE,false);
        if (first >= 0) a.text(box,"Возможное начало осадков: " + times.optString(first).replace('T',' ') + " · " + type((int)at(h,"weather_code",first)),15,MainActivity.BLUE,true);
        else a.text(box,"Начало осадков: " + (Double.isFinite(max[2]) ? "не выявлено" : "нет данных"),14,MainActivity.MUTED,false);
        if (ice >= 0) a.text(box,"⚠ Возможен гололёд с " + times.optString(ice).replace('T',' '),16,MainActivity.ORANGE,true);
        else a.text(box,"Риск гололёда: " + (known ? "по прогнозу осадков не выявлен" : "недостаточно данных"),14,MainActivity.MUTED,false);
        a.text(box,"Оценка по температуре воздуха и осадкам, не состоянию дороги. Проценты — максимум по отдельным срокам, не суммарная вероятность.",12,MainActivity.MUTED,false);
        a.button(box,"🌧 Радар осадков (RainViewer)", () -> {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.rainviewer.com/map.html"));
            try {a.startActivity(i);} catch(Exception e){Toast.makeText(a,UiLanguage.tr(a, "Не удалось открыть карту"),Toast.LENGTH_SHORT).show();}
        });
    }
    static void renderSettings(MainActivity a, LinearLayout box) {
        a.text(box,"SMART PRO",19,MainActivity.BLUE,true);
        a.text(box,"Прив’язка статистики та навчання",16,MainActivity.WHITE,true);
        RadioGroup modes = new RadioGroup(a);
        modes.setOrientation(RadioGroup.VERTICAL);
        RadioButton point = new RadioButton(a);
        point.setId(android.view.View.generateViewId());
        point.setText(UiLanguage.tr(a, "Точні координати (~8–11 м)"));
        point.setTextColor(MainActivity.WHITE);
        modes.addView(point);
        RadioButton city = new RadioButton(a);
        city.setId(android.view.View.generateViewId());
        city.setText(UiLanguage.tr(a, "Населений пункт"));
        city.setTextColor(MainActivity.WHITE);
        modes.addView(city);
        modes.check(Place.cityMode(a) ? city.getId() : point.getId());
        box.addView(modes);
        a.text(box,"Режими мають окремі рейтинги та поправки. Попередні дані не видаляються. Прогноз залишається за вибраними координатами.",13,MainActivity.MUTED,false);
        if (Place.cityMode(a) && Place.cityKey(a)==null)
            a.text(box,"Місто або область не визначені: тимчасово використано точні координати. Виберіть населений пункт через пошук.",13,MainActivity.ORANGE,false);
        modes.setOnCheckedChangeListener((group,id)->a.changeStatisticsMode(id==city.getId()));
        a.divider(box);
        a.button(box,"📤 Экспорт истории в CSV", () -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("text/csv");
            i.putExtra(Intent.EXTRA_TITLE,"UkraineWeather-history.csv");
            a.startActivityForResult(i,1301);
        });
        a.text(box,"Настройки виджета",16,MainActivity.WHITE,true);
        CheckBox showFact = new CheckBox(a);
        showFact.setText(UiLanguage.tr(a, "Показывать фактическую температуру в виджете"));
        showFact.setTextColor(MainActivity.WHITE);
        showFact.setChecked(a.prefs.getBoolean("widget_show_fact",true));
        box.addView(showFact);
        showFact.setOnCheckedChangeListener((b,v)->{a.prefs.edit().putBoolean("widget_show_fact",v).apply();WeatherWidget.updateAll(a);});
        CheckBox showPressure = new CheckBox(a);
        showPressure.setText(UiLanguage.tr(a, "Показывать давление в виджете"));
        showPressure.setTextColor(MainActivity.WHITE);
        showPressure.setChecked(a.prefs.getBoolean("widget_show_pressure",true));
        box.addView(showPressure);
        showPressure.setOnCheckedChangeListener((b,v)->{a.prefs.edit().putBoolean("widget_show_pressure",v).apply();WeatherWidget.updateAll(a);});
        a.text(box,"Коррекция температуры обучается по сохранённым наблюдениям в разделе точности; ручная калибровка остаётся доступна.",13,MainActivity.MUTED,false);
        a.divider(box);
    }
    static void writeCsv(MainActivity a, Uri uri) {
        try (OutputStream out = a.getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IOException("Нет доступа к файлу");
            StringBuilder csv = new StringBuilder("time,temperature_c,pressure_hpa,wind_ms,source\n");
            JSONObject data = new JSONObject(a.prefs.getString("data","{}"));
            JSONArray history = new JSONArray(a.prefs.getString("history","[]"));
            for(int i=0;i<history.length();i++) {
                JSONObject r = history.optJSONObject(i);
                if(r == null) continue;
                csv.append(r.optString("time",r.optString("timestamp", ""))).append(',')
                    .append(r.optString("temperature", "")).append(',')
                    .append(r.optString("pressure", "")).append(',')
                    .append(r.optString("wind", "")).append(',')
                    .append('"').append(r.optString("source", "").replace("\"","\"\"")).append('"').append('\n');
            }
            if(history.length()==0 && data.optJSONObject("current")!=null) {
                JSONObject c=data.getJSONObject("current");
                csv.append(System.currentTimeMillis()).append(',').append(c.optString("temperature_2m", ""))
                    .append(',').append(c.optString("surface_pressure", ""))
                    .append(',').append(c.optString("wind_speed_10m", ""))
                    .append(',').append(a.prefs.getString("display_source", "")).append('\n');
            }
            out.write(csv.toString().getBytes("UTF-8"));
            Toast.makeText(a,UiLanguage.tr(a, "CSV сохранён"),Toast.LENGTH_LONG).show();
        } catch(Exception e) {Toast.makeText(a,UiLanguage.tr(a, "Ошибка экспорта: " + e.getMessage()),Toast.LENGTH_LONG).show();}
    }
}
