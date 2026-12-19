
package ua.ukraine.weather;

import android.app.*;
import android.app.job.JobScheduler;
import android.content.*;
import android.os.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import android.text.InputType;
import org.json.*;
import java.net.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity {

    static final int BG = 0xff101923;
    static final int PANEL = 0xff1c2b3a;
    static final int BLUE = 0xff82caff;
    static final int MUTED = 0xffaabed0;
    static final int WHITE = Color.WHITE;
    static final int GREEN = 0xff75e0a5;
    static final int ORANGE = 0xffffb454;

    static final long INTERVAL = 1800000L;

    static final String BASE =
        "https://api.open-meteo.com/v1/forecast"
        + "?latitude=46.6354&longitude=32.6169"
        + "&timezone=Europe%2FKyiv"
        + "&wind_speed_unit=ms";

    static final String API = BASE
        + "&current=temperature_2m,apparent_temperature,"
        + "relative_humidity_2m,weather_code,is_day,"
        + "wind_speed_10m,wind_direction_10m,"
        + "wind_gusts_10m,surface_pressure,dew_point_2m"
        + "&hourly=temperature_2m,apparent_temperature,"
        + "weather_code,is_day,precipitation_probability,"
        + "wind_speed_10m,wind_direction_10m,"
        + "wind_gusts_10m,surface_pressure"
        + "&daily=weather_code,temperature_2m_max,"
        + "temperature_2m_min,precipitation_probability_max,"
        + "wind_speed_10m_max,wind_gusts_10m_max,"
        + "wind_direction_10m_dominant,sunrise,sunset"
        + "&forecast_days=7";

    static final String[] MODELS = {
        "ecmwf_ifs025",
        "icon_global",
        "gfs_global",
        "gem_global",
        "ukmo_global_deterministic_10km"
    };

    static final String[] NAMES = {
        "ECMWF", "ICON", "GFS", "GEM",
        "UKMO", "OpenWeather"
    };

    LinearLayout root, content;
    TextView status;
    SharedPreferences prefs;

    boolean[] expanded = {
        false, false, false, false,
        false, true, false, false
    };

    Handler handler =
        new Handler(Looper.getMainLooper());

    Runnable timer = new Runnable() {
        public void run() {
            if (System.currentTimeMillis()
                - prefs.getLong("updated", 0)
                >= INTERVAL) {

                WeatherWorker.refreshCurrent(
                    MainActivity.this);
            }
            handler.postDelayed(this, 60000);
        }
    };

    Runnable repaint = () -> showCache();

    SharedPreferences.OnSharedPreferenceChangeListener
        listener = (p, key) -> {
            handler.removeCallbacks(repaint);
            handler.postDelayed(repaint, 300);
        };

    void languageDialog() {
        String[] codes={"uk","ru","en"};
        String[] names={"Українська","Русский","English"};
        int selected=java.util.Arrays.asList(codes).indexOf(UiLanguage.get(this));
        new AlertDialog.Builder(this).setTitle(UiLanguage.tr(MainActivity.this, "Язык интерфейса"))
            .setSingleChoiceItems(names,selected,(d,i)->{UiLanguage.set(this,codes[i]);d.dismiss();WeatherWidget.updateAll(this);recreate();})
            .show();
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);

        prefs = cache(this);

        JobScheduler old = (JobScheduler)
            getSystemService(JOB_SCHEDULER_SERVICE);

        if (old != null) old.cancel(120);

        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);

        root = new LinearLayout(this);
        root.setOrientation(1);
        root.setPadding(dp(14), dp(16), dp(14), dp(24));

        scroll.addView(root);
        setContentView(scroll);

        text(root, Place.name(this), 32, WHITE, true);
        button(root, "🔎 Поиск населённого пункта", () -> searchPlace());
        button(root, "📍 Моё местоположение", () -> gpsPlace());
        button(root, "★ Избранные города", () -> favorites());

        status = text(root,
            "Загрузка прогноза...",
            13, MUTED, false);

        button(root, "↻ Обновить прогноз", () -> {
            status.setText(UiLanguage.tr(MainActivity.this, "Обновление..."));
            WeatherWorker.refreshNow(this);
        });

        content = new LinearLayout(this);
        content.setOrientation(1);
        root.addView(content);

        WeatherWorker.schedule(this);
        showCache();
    }

    void choosePlace(String name, double lat, double lon) {
        status.setText(UiLanguage.tr(MainActivity.this, "Смена города..."));
        new Thread(() -> {
            synchronized (WeatherWorker.LOCK) { Place.save(this,name,lat,lon); }
            runOnUiThread(() -> { if (!isFinishing()) { WeatherWidget.updateAll(this); recreate(); WeatherWorker.refreshNow(this); } });
        }).start();
    }
    void changeStatisticsMode(boolean city) {
        if (city == Place.cityMode(this)) return;
        status.setText(UiLanguage.tr(MainActivity.this, "Смена режима статистики..."));
        new Thread(() -> {
            synchronized (WeatherWorker.LOCK) {
                observationPrefs(this).unregisterOnSharedPreferenceChangeListener(listener);
                Place.setCityMode(this, city);
            }
            runOnUiThread(() -> { if (!isFinishing()) { recreate(); WeatherWorker.refreshNow(this); } });
        }).start();
    }
    void searchPlace() {
        EditText input = new EditText(this); input.setSingleLine(true); input.setHint(UiLanguage.tr(MainActivity.this, "Київ, Херсон, село..."));
        new AlertDialog.Builder(this).setTitle(UiLanguage.tr(MainActivity.this, "Поиск по Украине")).setView(input)
            .setNegativeButton(UiLanguage.tr(MainActivity.this, "Отмена"),null).setPositiveButton(UiLanguage.tr(MainActivity.this, "Найти"),(d,w)-> {
                String q=input.getText().toString().trim(); if(q.length()<2)return;
                new Thread(() -> { try {
                    JSONArray results=request("https://geocoding-api.open-meteo.com/v1/search?count=50&language=uk&countryCode=UA&name="+URLEncoder.encode(q,"UTF-8")).optJSONArray("results");
                    ArrayList<JSONObject> rows=new ArrayList<>(); ArrayList<String> labels=new ArrayList<>();
                    if(results!=null) for(int i=0;i<results.length();i++){ JSONObject r=results.getJSONObject(i); if(!"UA".equals(r.optString("country_code")))continue; rows.add(r); labels.add(r.optString("name")+" · "+r.optString("admin1")); }
                    runOnUiThread(()->{ if(rows.isEmpty()){Toast.makeText(this,UiLanguage.tr(MainActivity.this, "Ничего не найдено"),Toast.LENGTH_LONG).show();return;} new AlertDialog.Builder(this).setTitle(UiLanguage.tr(MainActivity.this, "Выберите город")).setItems(labels.toArray(new String[0]),(a,b)->{JSONObject r=rows.get(b);choosePlace(labels.get(b),r.optDouble("latitude"),r.optDouble("longitude"));}).show(); });
                } catch(Exception e){runOnUiThread(()->Toast.makeText(this,UiLanguage.tr(MainActivity.this, "Ошибка поиска"),Toast.LENGTH_LONG).show());} }).start();
            }).show();
    }
    void favorites(){
        JSONArray arr=Place.favorites(this); String[] names=new String[arr.length()];
        for(int i=0;i<names.length;i++) names[i]=arr.optJSONObject(i).optString("name");
        new AlertDialog.Builder(this).setTitle(UiLanguage.tr(MainActivity.this, "Избранные / недавние города")).setItems(names,(d,i)->{JSONObject r=arr.optJSONObject(i);choosePlace(r.optString("name"),r.optDouble("lat"),r.optDouble("lon"));}).setNegativeButton(UiLanguage.tr(MainActivity.this, "Закрыть"),null).show();
    }
    void gpsPlace(){
        if(checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED && checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,android.Manifest.permission.ACCESS_COARSE_LOCATION},91);return;}
        android.location.LocationManager lm=(android.location.LocationManager)getSystemService(LOCATION_SERVICE);
        String provider=lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)&&checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED?android.location.LocationManager.GPS_PROVIDER:android.location.LocationManager.NETWORK_PROVIDER;
        try { final android.location.LocationListener[] ref=new android.location.LocationListener[1];
            ref[0]=new android.location.LocationListener(){public void onLocationChanged(android.location.Location l){lm.removeUpdates(this);ref[0]=null;new Thread(()->{try{java.util.List<android.location.Address> a=new android.location.Geocoder(MainActivity.this,new Locale("uk")).getFromLocation(l.getLatitude(),l.getLongitude(),1);if(a==null||a.isEmpty()||!"UA".equals(a.get(0).getCountryCode()))throw new Exception();android.location.Address x=a.get(0);String n=x.getLocality(); String region=x.getAdminArea(); String label=n==null?"GPS":(region==null?n:n+" · "+region);runOnUiThread(()->choosePlace(label,l.getLatitude(),l.getLongitude()));}catch(Exception e){runOnUiThread(()->Toast.makeText(MainActivity.this,UiLanguage.tr(MainActivity.this, "Не удалось определить населённый пункт Украины"),Toast.LENGTH_LONG).show());}}).start();} public void onProviderEnabled(String p){} public void onProviderDisabled(String p){} public void onStatusChanged(String p,int s,Bundle b){} };
            lm.requestSingleUpdate(provider,ref[0],getMainLooper()); handler.postDelayed(()->{if(ref[0]!=null){lm.removeUpdates(ref[0]);ref[0]=null;Toast.makeText(this,UiLanguage.tr(MainActivity.this, "GPS: нет координат"),Toast.LENGTH_LONG).show();}},30000);
        }catch(Exception e){Toast.makeText(this,UiLanguage.tr(MainActivity.this, "Включите геолокацию"),Toast.LENGTH_LONG).show();}
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==91 && (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED||checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED))gpsPlace();}

    @Override
    protected void onResume() {
        super.onResume();

        prefs.registerOnSharedPreferenceChangeListener(
            listener);

        observationPrefs(this)
            .registerOnSharedPreferenceChangeListener(
                listener);

        showCache();

        WeatherWorker.refreshCurrent(this);

        handler.removeCallbacks(timer);
        handler.postDelayed(timer, 60000);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(timer);
        handler.removeCallbacks(repaint);

        prefs.unregisterOnSharedPreferenceChangeListener(
            listener);

        observationPrefs(this)
            .unregisterOnSharedPreferenceChangeListener(
                listener);

        super.onPause();
    }

    static SharedPreferences cache(Context c) {
        return c.getSharedPreferences(
            Place.scope(c, "weather_cache"), Context.MODE_PRIVATE);
    }

    static SharedPreferences accuracyPrefs(Context c) {
        return c.getSharedPreferences(
            Place.scope(c, "weather_accuracy"), Context.MODE_PRIVATE);
    }

    static SharedPreferences observationPrefs(Context c) {
        return c.getSharedPreferences(
            Place.scope(c, "weather_observations"), Context.MODE_PRIVATE);
    }

    static JSONObject request(String url)
        throws Exception {

        HttpURLConnection conn =
            (HttpURLConnection)
                new URL(url).openConnection();

        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);

        try {
            int code = conn.getResponseCode();

            if (code != 200)
                throw new IOException("HTTP " + code);

            StringBuilder sb = new StringBuilder();

            try (BufferedReader reader =
                new BufferedReader(
                    new InputStreamReader(
                        conn.getInputStream(), "UTF-8"))) {

                String line;

                while ((line = reader.readLine()) != null)
                    sb.append(line);
            }

            return new JSONObject(sb.toString());

        } finally {
            conn.disconnect();
        }
    }

    static JSONObject fetch(Context context) throws Exception {

        JSONObject data = request(Place.url(context, API));

        data.getJSONObject("current");
        data.getJSONObject("hourly");
        data.getJSONObject("daily");

        return data;
    }

    static boolean valid(double value) {
        return Double.isFinite(value);
    }

    static void putNumber(
        JSONObject target, String key, double value)
        throws JSONException {

        if (valid(value))
            target.put(key, value);
    }

    static int openWeatherCode(int id) {

        if (id >= 200 && id < 300) return 95;
        if (id >= 300 && id < 400) return 53;

        if (id == 511) return 66;

        if (id >= 500 && id < 600) {
            if (id == 500) return 61;
            if (id >= 502) return 65;
            return 63;
        }

        if (id >= 600 && id < 700) {
            if (id == 600) return 71;
            if (id == 602) return 75;
            return 73;
        }

        if (id >= 700 && id < 800) return 45;

        if (id == 800) return 0;
        if (id == 801) return 1;
        if (id == 802) return 2;
        if (id == 803 || id == 804) return 3;

        return -1;
    }

    static JSONObject findModel(
        Context context, String name) {

        try {
            JSONArray models = new JSONArray(
                cache(context).getString("models", "[]"));

            for (int i = 0; i < models.length(); i++) {

                JSONObject model =
                    models.optJSONObject(i);

                if (model != null
                    && name.equals(model.optString("name"))) {

                    return model;
                }
            }
        } catch (Exception ignored) {}

        return null;
    }

    static boolean usableModel(JSONObject model) {

        if (model == null
            || model.optBoolean("error")
            || model.optBoolean("disabled")
            || model.optBoolean("stale")) {

            return false;
        }

        long time = model.optLong("updated", 0);

        if (time <= 0
            || System.currentTimeMillis() - time
                > 6 * 3600000L) {

            return false;
        }

        return model.optJSONObject("data") != null;
    }

    static JSONObject openWeatherCurrent(
        Context context) throws Exception {

        JSONObject raw =
            OpenWeather.fetchCurrent(context);

        JSONObject main = raw.getJSONObject("main");

        JSONObject wind = raw.optJSONObject("wind");

        JSONObject sys = raw.optJSONObject("sys");

        JSONObject current = new JSONObject();

        double temperature =
            main.getDouble("temp");

        if (!WeatherObservations.validTemperature(
            temperature)) {

            throw new IOException("Нет температуры");
        }

        current.put("temperature_2m", temperature);

        putNumber(current, "apparent_temperature",
            main.optDouble("feels_like"));

        putNumber(current, "relative_humidity_2m",
            main.optDouble("humidity"));

        putNumber(current, "surface_pressure",
            main.optDouble("grnd_level"));

        putNumber(current, "pressure_msl",
            main.optDouble("pressure"));

        if (wind != null) {

            putNumber(current, "wind_speed_10m",
                wind.optDouble("speed"));

            putNumber(current, "wind_direction_10m",
                wind.optDouble("deg"));

            putNumber(current, "wind_gusts_10m",
                wind.optDouble("gust"));
        }

        JSONArray descriptions =
            raw.optJSONArray("weather");

        if (descriptions != null
            && descriptions.length() > 0) {

            JSONObject first =
                descriptions.getJSONObject(0);

            current.put("weather_code",
                openWeatherCode(first.optInt("id", -1)));

            current.put("is_day",
                first.optString("icon").endsWith("n")
                    ? 0 : 1);

            current.put("description",
                first.optString("description", ""));
        }

        long time = raw.optLong("dt", 0) * 1000L;

        if (time > 0) {
            current.put("time",
                date(time, "yyyy-MM-dd'T'HH:mm"));
        }

        if (sys != null) {
            long sunrise =
                sys.optLong("sunrise", 0) * 1000L;

            long sunset =
                sys.optLong("sunset", 0) * 1000L;

            if (sunrise > 0)
                current.put("sunrise",
                    date(sunrise, "HH:mm"));

            if (sunset > 0)
                current.put("sunset",
                    date(sunset, "HH:mm"));
        }

        return current;
    }

    static void addCorrection(
        JSONObject data, double correction)
        throws JSONException {

        JSONObject current =
            data.optJSONObject("current");

        if (current != null) {

            double original =
                current.optDouble("temperature_2m");

            if (valid(original)) {

                current.put("raw_temperature", original);

                current.put("temperature_2m",
                    original + correction);
            }
        }

        adjustArray(data.optJSONObject("hourly"),
            "temperature_2m", correction);

        adjustArray(data.optJSONObject("daily"),
            "temperature_2m_min", correction);

        adjustArray(data.optJSONObject("daily"),
            "temperature_2m_max", correction);

        data.put("applied_correction", correction);
    }

    static void adjustArray(
        JSONObject object,
        String key,
        double correction) throws JSONException {

        if (object == null) return;

        JSONArray values = object.optJSONArray(key);

        if (values == null) return;

        for (int i = 0; i < values.length(); i++) {

            double value = values.optDouble(i);

            if (valid(value))
                values.put(i, value + correction);
        }
    }

    static synchronized void save(
        Context context, JSONObject data, boolean manual) {

        SharedPreferences p = cache(context);

        long now = System.currentTimeMillis();

        String selected =
            WeatherAccuracy.selectedModel(context);

        String source = "Open-Meteo Auto";

        try {

            JSONObject base =
                new JSONObject(data.toString());

            data = base;

            for (int i = 0; i < MODELS.length; i++) {

                if (!NAMES[i].equals(selected))
                    continue;

                try {

                    JSONObject chosen = request(
                        Place.url(context, API) + "&models=" + MODELS[i]);

                    JSONObject current =
                        chosen.getJSONObject("current");

                    chosen.getJSONObject("hourly");
                    chosen.getJSONObject("daily");

                    if (!valid(current.optDouble(
                        "temperature_2m"))) {

                        throw new IOException(
                            "Нет температуры");
                    }

                    data = chosen;
                    source = NAMES[i];

                } catch (Exception ignored) {}

                break;
            }

            if ("OpenWeather".equals(selected)
                && OpenWeather.isEnabled(context)) {

                try {

                    JSONObject model = findModel(
                        context, "OpenWeather");

                    if (!usableModel(model))
                        throw new IOException(
                            "Нет свежего прогноза");

                    JSONObject current =
                        openWeatherCurrent(context);

                    JSONObject ow =
                        model.getJSONObject("data");

                    JSONObject hourly =
                        ow.getJSONObject("hourly");

                    JSONObject combined =
                        new JSONObject(base.toString());

                    combined.put("current", current);

                    combined.put("hourly",
                        new JSONObject(hourly.toString()));

                    combined.put("interval_hours", 3);

                    combined.put("daily_source",
                        "Open-Meteo Auto");

                    data = combined;

                    source = "OpenWeather";

                } catch (Exception ignored) {}
            }

            double correction = 0;

            if (p.getBoolean(
                "correction_enabled", true)
                && !"Open-Meteo Auto".equals(source)) {

                correction = WeatherAccuracy.correction(
                    context, source);
            }

            if (!valid(correction)) correction = 0;

            correction = Math.max(
                -5.0, Math.min(5.0, correction));

            if ("OpenWeather".equals(source)) {

                JSONObject savedDaily =
                    data.getJSONObject("daily");

                data.remove("daily");

                addCorrection(data, correction);

                data.put("daily", savedDaily);

            } else {

                addCorrection(data, correction);
            }

            long hourlyUpdated = p.getLong("hourly_updated", 0);
            long dailyUpdated = p.getLong("daily_updated", 0);
            boolean sameSource = source.equals(p.getString("display_source", ""))
                && Math.abs(correction - p.getFloat("applied_correction", 0)) < 0.0001;
            JSONObject previous = new JSONObject(p.getString("data", "{}"));
            if (!manual && sameSource && now - hourlyUpdated < 3600000L
                    && previous.optJSONObject("hourly") != null) {
                data.put("hourly", previous.getJSONObject("hourly"));
            } else { hourlyUpdated = now; }
            if (!manual && sameSource && now - dailyUpdated < 10800000L
                    && previous.optJSONObject("daily") != null) {
                data.put("daily", previous.getJSONObject("daily"));
            } else { dailyUpdated = now; }
            saveHistory(context, data, source, now);

            p.edit()
                .putString("data", data.toString())
                .putString("display_source", source)
                .putFloat("applied_correction",
                    (float) correction)
                .putLong("hourly_updated", hourlyUpdated)
                .putLong("daily_updated", dailyUpdated)
                .putLong("updated", now)
                .apply();

            WeatherWidget.updateAll(context);

        } catch (Exception ignored) {}
    }

    static void saveHistory(
        Context context,
        JSONObject data,
        String source,
        long now) {

        SharedPreferences p = cache(context);

        try {

            JSONArray history = new JSONArray(
                p.getString("history", "[]"));

            JSONObject current =
                data.getJSONObject("current");

            double temperature =
                current.optDouble("temperature_2m");

            long last = history.length() == 0 ? 0 :
                history.getJSONObject(
                    history.length() - 1)
                    .optLong("time");

            if (valid(temperature)
                && now - last >= 1800000L) {

                JSONObject item = new JSONObject();

                item.put("time", now);
                item.put("temperature", temperature);
                item.put("source", source);

                putNumber(item, "raw_temperature",
                    current.optDouble("raw_temperature",
                        temperature));

                putNumber(item, "pressure",
                    current.optDouble("surface_pressure"));

                putNumber(item, "wind",
                    current.optDouble("wind_speed_10m"));

                history.put(item);
            }

            JSONArray clean = new JSONArray();

            for (int i = 0; i < history.length(); i++) {

                JSONObject item =
                    history.getJSONObject(i);

                if (now - item.optLong("time")
                    <= 30L * 86400000L) {

                    clean.put(item);
                }
            }

            p.edit()
                .putString("history", clean.toString())
                .apply();

        } catch (Exception ignored) {}
    }

    static void fetchModels(Context context) {

        SharedPreferences p = cache(context);

        JSONArray models = new JSONArray();

        for (int i = 0; i < MODELS.length; i++) {

            JSONObject item = new JSONObject();

            try {

                item.put("name", NAMES[i]);

                String url = Place.url(context, BASE)
                    + "&hourly=temperature_2m,"
                    + "wind_speed_10m,surface_pressure"
                    + "&daily=temperature_2m_max,"
                    + "temperature_2m_min"
                    + "&forecast_days=3"
                    + "&models=" + MODELS[i];

                JSONObject result = request(url);

                result.getJSONObject("hourly");
                result.getJSONObject("daily");

                item.put("data", result);

                item.put("updated",
                    System.currentTimeMillis());

            } catch (Exception e) {

                try {

                    item.put("name", NAMES[i]);
                    item.put("error", true);

                } catch (Exception ignored) {}
            }

            models.put(item);
        }

        p.edit()
            .putString("models", models.toString())
            .apply();
    }

    static String date(long time, String pattern) {

        SimpleDateFormat f = new SimpleDateFormat(
            pattern, new Locale("ru"));

        f.setTimeZone(
            TimeZone.getTimeZone("Europe/Kyiv"));

        return f.format(new Date(time));
    }

    static String temp(double n) {
        return valid(n)
            ? String.format(Locale.ROOT, "%+.0f°", n)
            : "—";
    }

    static String precise(double n) {
        return valid(n)
            ? String.format(Locale.ROOT, "%+.1f°C", n)
            : "—";
    }

    static String num(double n) {
        return valid(n)
            ? String.format(Locale.ROOT, "%.1f", n)
            : "—";
    }

    static String integer(double n) {
        return valid(n)
            ? String.valueOf(Math.round(n)) : "—";
    }

    static String dir(double n) {

        if (!valid(n)) return "—";

        String[] dirs = {
            "С", "СВ", "В", "ЮВ",
            "Ю", "ЮЗ", "З", "СЗ"
        };

        int i = (int) Math.round(n / 45.0);

        return dirs[(i % 8 + 8) % 8];
    }

    static String icon(int c, boolean day) {

        if (c < 0) return "—";

        if (c == 0) return day ? "☀️" : "🌙";

        if (c == 1 || c == 2)
            return day ? "🌤️" : "☁️";

        if (c == 3) return "☁️";

        if (c == 45 || c == 48) return "🌫️";

        if (c >= 95) return "⛈️";

        if ((c >= 71 && c <= 77)
            || c == 85 || c == 86) return "❄️";

        if (c >= 51) return "🌧️";

        return "—";
    }

    static String weather(int c) {

        switch (c) {

            case 0: return "Ясно";
            case 1: return "Малооблачно";
            case 2: return "Переменная облачность";
            case 3: return "Пасмурно";

            case 45:
            case 48: return "Туман";

            case 51:
            case 53:
            case 55: return "Морось";

            case 56:
            case 57: return "Ледяная морось";

            case 61:
            case 63:
            case 65: return "Дождь";

            case 66:
            case 67: return "Ледяной дождь";

            case 71:
            case 73:
            case 75:
            case 77: return "Снег";

            case 80:
            case 81:
            case 82: return "Ливень";

            case 85:
            case 86: return "Снегопад";

            case 95:
            case 96:
            case 99: return "Гроза";

            default: return "Нет данных";
        }
    }

    static double val(
        JSONObject o, String key, int i) {

        if (o == null) return Double.NaN;

        JSONArray a = o.optJSONArray(key);

        return a == null
            ? Double.NaN : a.optDouble(i);
    }

    static int code(JSONObject o, int i) {

        double value = val(o, "weather_code", i);

        return valid(value) ? (int) value : -1;
    }

    static String timeOnly(String s) {

        return s.length() >= 16
            ? s.substring(11, 16) : "—";
    }

    int dp(int n) {

        return Math.round(n *
            getResources()
                .getDisplayMetrics().density);
    }

    GradientDrawable shape(int color, int radius) {

        GradientDrawable d = new GradientDrawable();

        d.setColor(color);
        d.setCornerRadius(dp(radius));

        return d;
    }

    TextView text(
        LinearLayout parent, String value,
        int size, int color, boolean bold) {

        TextView t = new TextView(this);

        t.setText(UiLanguage.tr(MainActivity.this, value));
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(3), 0, dp(3));

        if (bold)
            t.setTypeface(null, Typeface.BOLD);

        parent.addView(t);

        return t;
    }

    void button(
        LinearLayout parent,
        String title,
        Runnable action) {

        Button b = new Button(this);

        b.setText(UiLanguage.tr(MainActivity.this, title));
        b.setAllCaps(false);
        b.setTextColor(WHITE);
        b.setBackground(shape(0xff30485e, 10));

        LinearLayout.LayoutParams lp =
            new LinearLayout.LayoutParams(-1, -2);

        lp.setMargins(0, dp(6), 0, dp(6));

        parent.addView(b, lp);

        b.setOnClickListener(v -> action.run());
    }

    LinearLayout card(LinearLayout parent) {

        LinearLayout box = new LinearLayout(this);

        box.setOrientation(1);
        box.setBackground(shape(PANEL, 14));
        box.setPadding(dp(12), dp(10), dp(12), dp(10));

        LinearLayout.LayoutParams p =
            new LinearLayout.LayoutParams(-1, -2);

        p.setMargins(0, dp(10), 0, 0);

        parent.addView(box, p);

        return box;
    }

    void divider(LinearLayout parent) {

        View v = new View(this);

        v.setBackgroundColor(0xff344658);

        LinearLayout.LayoutParams p =
            new LinearLayout.LayoutParams(-1, dp(1));

        p.setMargins(0, dp(5), 0, dp(5));

        parent.addView(v, p);
    }

    LinearLayout section(String title, int i) {

        LinearLayout box = card(content);

        TextView head = text(box,
            (expanded[i] ? "▼ " : "▶ ") + title,
            18, BLUE, true);

        LinearLayout body = new LinearLayout(this);

        body.setOrientation(1);

        body.setVisibility(expanded[i]
            ? View.VISIBLE : View.GONE);

        box.addView(body);

        head.setOnClickListener(v -> {

            expanded[i] = !expanded[i];

            body.setVisibility(expanded[i]
                ? View.VISIBLE : View.GONE);

            head.setText(UiLanguage.tr(MainActivity.this, 
                (expanded[i] ? "▼ " : "▶ ") + title));
        });

        return body;
    }

    void showCache() {

        if (content == null) return;

        String raw = prefs.getString("data", "");

        if (raw.isEmpty()) {

            content.removeAllViews();

            text(content,
                "Ожидание данных погоды",
                16, MUTED, false);

            renderAccuracy(
                section("Точность прогнозов", 5));

            renderSettings(
                section("⚙ Настройки", 7));

            return;
        }

        try {

            render(new JSONObject(raw));

            long updated = prefs.getLong("updated", 0);

            boolean stale =
                System.currentTimeMillis() - updated
                    > 6 * 3600000L;

            status.setText(UiLanguage.tr(MainActivity.this, 
                (stale ? "Устаревшие данные: "
                    : "Обновлено: ")
                + date(updated, "dd.MM.yyyy HH:mm")));

            status.setTextColor(
                stale ? ORANGE : MUTED);

        } catch (Exception e) {

            status.setText(UiLanguage.tr(MainActivity.this, 
                "Ошибка обработки прогноза"));
        }
    }

    void render(JSONObject data) throws Exception {

        JSONObject c = data.getJSONObject("current");
        JSONObject h = data.getJSONObject("hourly");
        JSONObject d = data.getJSONObject("daily");

        String source = prefs.getString(
            "display_source", "Open-Meteo Auto");

        boolean ow = "OpenWeather".equals(source);

        double correction =
            data.optDouble("applied_correction", 0);

        content.removeAllViews();

        LinearLayout box = card(content);

        int wc = c.optInt("weather_code", -1);

        text(box, "Источник: " + source,
            14, GREEN, true);

        text(box,

            icon(wc, c.optInt("is_day", 1) == 1)

            + " " + temp(
                c.optDouble("temperature_2m")),

            52, WHITE, true);

        if (Math.abs(correction) > 0.001) {

            text(box,

                "Исходная: " +
                precise(c.optDouble("raw_temperature"))

                + " · Поправка: " + precise(correction),

                13, GREEN, false);
        }

        text(box,
            c.optString("description", weather(wc)),
            20, WHITE, false);

        text(box, "Ощущается: " +
            temp(c.optDouble("apparent_temperature")),
            17, MUTED, false);

        if (WeatherObservations.isFresh(this)) {

            text(box, "Фактически: " +
                precise(WeatherObservations
                    .latestTemperature(this)),
                19, GREEN, true);

            text(box,
                WeatherObservations.latestSource(this)
                + " · " +
                date(WeatherObservations
                    .latestTime(this), "HH:mm"),
                12, MUTED, false);
        }

        SmartPro.renderCurrent(this, box, c, h);

        divider(box);

        text(box, "Ветер: " +
            dir(c.optDouble("wind_direction_10m"))
            + " " + num(c.optDouble("wind_speed_10m"))
            + " м/с", 17, WHITE, false);

        text(box, "Порывы: " +
            num(c.optDouble("wind_gusts_10m"))
            + " м/с", 16, WHITE, false);

        text(box, "Давление: " +
            integer(c.optDouble("surface_pressure"))
            + " гПа", 16, WHITE, false);

        if (ow && valid(c.optDouble("pressure_msl"))) {

            text(box, "На уровне моря: " +
                integer(c.optDouble("pressure_msl"))
                + " гПа", 13, MUTED, false);
        }

        text(box, "Влажность: " +
            integer(c.optDouble("relative_humidity_2m"))
            + "%", 16, WHITE, false);

        divider(box);

        JSONArray rise = d.optJSONArray("sunrise");
        JSONArray set = d.optJSONArray("sunset");

        if (rise != null && set != null) {

            text(box,
                "🌅 Восход: " +
                c.optString("sunrise",
                    timeOnly(rise.optString(0)))

                + "    🌇 Закат: " +
                c.optString("sunset",
                    timeOnly(set.optString(0))),

                15, WHITE, false);
        }

        JSONArray times = h.getJSONArray("time");

        String now = date(
            System.currentTimeMillis(),
            "yyyy-MM-dd'T'HH':00'");

        int start = 0;

        while (start < times.length()
            && times.optString(start).compareTo(now) < 0) {

            start++;
        }

        int interval = ow ? 3 : 1;

        int count = 24 / interval;

        renderSmart(h, start, count, now);

        LinearLayout first = section(
            ow ? "Ближайшие 24 часа · шаг 3 ч"
                : "Ближайшие 24 часа", 0);

        for (int i = start;
            i < Math.min(start + count, times.length());
            i++) {

            hour(first, h, i);
        }

        LinearLayout week =
            section("Прогноз на 7 дней", 2);

        if (ow) {

            text(week,
                "Источник недельного прогноза: "
                + "Open-Meteo Auto. Без поправки.",

                13, ORANGE, false);
        }

        JSONArray dates = d.getJSONArray("time");

        for (int i = 0;
            i < Math.min(7, dates.length()); i++) {

            int wcDay = code(d, i);

            text(week,
                dates.optString(i)
                + "  " + icon(wcDay, true)
                + "  " +
                temp(val(d, "temperature_2m_min", i))
                + " / " +
                temp(val(d, "temperature_2m_max", i)),

                18, BLUE, true);

            text(week, weather(wcDay)
                + " · Осадки " +
                integer(val(d,
                    "precipitation_probability_max", i))
                + "%",

                13, MUTED, false);

            text(week, "Ветер " +
                dir(val(d,
                    "wind_direction_10m_dominant", i))
                + " до " +
                num(val(d, "wind_speed_10m_max", i))
                + " м/с · Порывы " +
                num(val(d, "wind_gusts_10m_max", i))
                + " м/с",

                13, MUTED, false);

            divider(week);
        }

        LinearLayout graphs =
            section("📈 Графики на 24 часа", 3);

        addGraph(graphs, h, start, count,
            "Температура, °C",
            "temperature_2m", ORANGE);

        addGraph(graphs, h, start, count,
            "Давление, гПа",
            "surface_pressure", BLUE);

        addGraph(graphs, h, start, count,
            "Ветер, м/с",
            "wind_speed_10m", GREEN);

        text(graphs, "Направление ветра",
            15, WHITE, true);

        for (int i = start;
            i < Math.min(start + count, times.length());
            i += ow ? 1 : 3) {

            text(graphs,
                timeOnly(times.optString(i))
                + "  " +
                dir(val(h, "wind_direction_10m", i))
                + "  " +
                num(val(h, "wind_speed_10m", i))
                + " м/с",

                13, MUTED, false);
        }


        renderModels(
            section("🌍 Сравнение моделей", 4));

        renderAccuracy(
            section("🏆 Точность прогнозов", 5));

        renderHistory(
            section("📊 История погоды", 6));

        renderSettings(
            section("⚙ Настройки", 7));

        text(content,
            "UkraineWeather · Версия 1.4.1 SMART PRO",
            12, MUTED, false);
    }

    void hour(
        LinearLayout box, JSONObject h, int i)
        throws Exception {

        String t = h.getJSONArray("time").getString(i);

        int wc = code(h, i);

        String day = t.length() >= 10
            ? t.substring(8, 10) + "."
                + t.substring(5, 7) : "—";

        text(box,

            day + "  " + timeOnly(t)
            + "   " +
            icon(wc, val(h, "is_day", i) == 1)
            + "   " +
            temp(val(h, "temperature_2m", i)),

            17, WHITE, true);

        text(box, "Ветер " +
            dir(val(h, "wind_direction_10m", i))
            + " " + num(val(h, "wind_speed_10m", i))
            + " · Порывы " +
            num(val(h, "wind_gusts_10m", i))
            + " м/с",

            13, MUTED, false);

        text(box, "Давл. " +
            integer(val(h, "surface_pressure", i))
            + " гПа · Осадки " +
            integer(val(h,
                "precipitation_probability", i))
            + "%",

            13, MUTED, false);

        divider(box);
    }

    void renderSmart(JSONObject h, int start, int count, String now) {
        LinearLayout box = card(content);
        text(box, "SMART PRO · Анализ прогноза", 19, BLUE, true);
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        double gust = Double.NaN, rain = Double.NaN;
        double first = Double.NaN, last = Double.NaN;
        int n = 0;
        JSONArray times = h.optJSONArray("time");
        if (times != null) for (int i = start; i < Math.min(start + count, times.length()); i++) {
            double t = val(h, "temperature_2m", i);
            if (valid(t)) {
                if (n == 0) first = t;
                last = t; n++; low = Math.min(low, t); high = Math.max(high, t);
            }
            double g = val(h, "wind_gusts_10m", i);
            double r = val(h, "precipitation_probability", i);
            if (valid(g)) gust = valid(gust) ? Math.max(gust, g) : g;
            if (valid(r)) rain = valid(rain) ? Math.max(rain, r) : r;
        }
        if (n > 0) text(box, "Ближайшие 24 ч: " + precise(low) + " … " + precise(high), 16, WHITE, true);
        if (n > 1 && Math.abs(last-first) >= 5) text(box, last < first ? "⚠ Ожидается похолодание" : "⚠ Ожидается потепление", 15, ORANGE, true);
        if (valid(gust)) text(box, "Макс. порывы: " + num(gust) + " м/с", 14, gust >= 15 ? ORANGE : WHITE, false);
        SmartPro.renderAdaptive(this, box, h, start, 24 / count);
        divider(box);
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        int available = 0;
        for (int m = 0; m < MODELS.length; m++) {
            JSONObject model = findModel(this, NAMES[m]);
            if (!usableModel(model) || model.optBoolean("stale")) continue;
            long updated = model.optLong("updated", 0);
            if (updated <= 0 || System.currentTimeMillis() - updated > 6 * 3600000L) continue;
            JSONObject data = model.optJSONObject("data");
            JSONObject hourly = data.optJSONObject("hourly");
            if (hourly == null) continue;
            JSONArray mt = hourly.optJSONArray("time");
            if (mt == null) continue;
            for (int i = 0; i < mt.length(); i++) {
                if (!now.equals(mt.optString(i))) continue;
                double t = val(hourly, "temperature_2m", i);
                if (valid(t)) { min = Math.min(min,t); max = Math.max(max,t); available++; }
                break;
            }
        }
        if (available >= 3) {
            double spread = max-min;
            String agreement = spread <= 2 ? "Высокая" : spread <= 4 ? "Средняя" : "Низкая";
            text(box, "Согласованность температуры: " + agreement, 15, spread <= 2 ? GREEN : ORANGE, true);
            text(box, "Разброс: " + num(spread) + " °C · моделей: " + available + "/5", 13, MUTED, false);
        } else text(box, "Недостаточно свежих моделей: " + available + "/5", 14, MUTED, false);
        String best = WeatherAccuracy.bestModel(this);
        text(box, "Лидер по наблюдениям: " + ("auto".equals(best) ? "пока недостаточно данных" : best), 14, GREEN, false);
        text(box, "Согласованность не гарантирует точность. Анализ по кешированным прогнозам.", 12, MUTED, false);
    }

    void renderModels(LinearLayout box) {

        String now = date(
            System.currentTimeMillis(),
            "yyyy-MM-dd'T'HH':00'");

        String today = date(
            System.currentTimeMillis(), "yyyy-MM-dd");

        for (String name : NAMES) {

            if ("OpenWeather".equals(name)
                && !OpenWeather.isEnabled(this)) {

                text(box, name, 18, BLUE, true);

                text(box, "Отключён",
                    13, MUTED, false);

                divider(box);

                continue;
            }

            text(box, name, 18, BLUE, true);

            try {

                JSONObject item = findModel(this, name);

                if (item == null
                    || item.optBoolean("error")) {

                    text(box, "Источник недоступен",
                        13, ORANGE, false);

                    divider(box);
                    continue;
                }

                long updated = item.optLong("updated", 0);

                if (item.optBoolean("stale")
                    || (updated > 0
                        && System.currentTimeMillis()
                        - updated > 6 * 3600000L)) {

                    text(box, "Устаревшие данные",
                        13, ORANGE, true);
                }

                JSONObject data =
                    item.getJSONObject("data");

                JSONObject hourly =
                    data.getJSONObject("hourly");

                JSONArray times =
                    hourly.getJSONArray("time");

                JSONObject daily =
                    data.optJSONObject("daily");

                for (int j = 0; j < times.length(); j++) {

                    String time = times.optString(j);

                    if (time.compareTo(now) >= 0) {

                        text(box,

                            "На " + timeOnly(time) + ": " +
                            precise(val(hourly,
                                "temperature_2m", j)),

                            21, WHITE, true);

                        text(box, "Ветер: " +
                            num(val(hourly,
                                "wind_speed_10m", j))
                            + " м/с",

                            14, MUTED, false);

                        break;
                    }
                }

                if (daily != null) {

                    text(box, "Сегодня: " +
                        temp(val(daily,
                            "temperature_2m_min", 0))
                        + " / " +
                        temp(val(daily,
                            "temperature_2m_max", 0)),

                        15, WHITE, false);

                    text(box, "Завтра: " +
                        temp(val(daily,
                            "temperature_2m_min", 1))
                        + " / " +
                        temp(val(daily,
                            "temperature_2m_max", 1)),

                        15, WHITE, false);

                } else {

                    text(box,
                        "Прогноз на 5 суток · шаг 3 часа",
                        13, MUTED, false);

                    double min = Double.POSITIVE_INFINITY;
                    double max = Double.NEGATIVE_INFINITY;

                    for (int j = 0; j < times.length(); j++) {

                        if (!times.optString(j)
                            .startsWith(today)) continue;

                        double value = val(hourly,
                            "temperature_2m", j);

                        if (!valid(value)) continue;

                        min = Math.min(min, value);
                        max = Math.max(max, value);
                    }

                    text(box,
                        "Остаток дня: "
                        + temp(min) + " / " + temp(max),

                        15, WHITE, false);
                }

                if (updated > 0) {

                    text(box,
                        "Обновлено: " +
                        date(updated, "dd.MM HH:mm"),

                        12, MUTED, false);
                }

            } catch (Exception e) {

                text(box, "Нет данных",
                    13, MUTED, false);
            }

            divider(box);
        }
    }

    void renderAccuracy(LinearLayout box) {

        text(box, "Фактические наблюдения",
            19, BLUE, true);

        text(box, StationObservations.status(this),
            13, MUTED, false);

        text(box, StationObservations.label(this), 14, BLUE, true);
        if (StationObservations.latestTime(this) > 0) {
            text(box, precise(StationObservations.latestTemperature(this))
                + " · " + date(StationObservations.latestTime(this), "dd.MM HH:mm"),
                17, WHITE, false);
            if(System.currentTimeMillis()-StationObservations.latestTime(this)>24*3600000L)
                text(box, "Наблюдения станции старше суток", 12, ORANGE, false);
        }
        text(box, "Измерения станции могут отличаться от температуры в вашем городе.",
            12, MUTED, false);
        text(box, "Данные: Meteostat и его поставщики, CC BY 4.0 · https://meteostat.net/docs/license",
            11, MUTED, false);

        text(box, "Режим анализа: " + WeatherAccuracy.modeLabel(this), 15, GREEN, true);
        button(box, "Источник фактических данных", () -> observationModeDialog());
        text(box, "Автоматический сбор работает в фоне. В совмещённом режиме приоритет у надёжных ручных измерений.",
            12, MUTED, false);

        double actual =
            WeatherObservations.latestTemperature(this);

        if (valid(actual)) {

            text(box, precise(actual),
                32, GREEN, true);

            text(box,
                WeatherObservations.latestSource(this)
                + " · " +
                date(WeatherObservations.latestTime(this),
                    "dd.MM HH:mm"),

                13, MUTED, false);

            if (!WeatherObservations.isFresh(this)) {

                text(box, "Измерение устарело",
                    13, ORANGE, false);
            }
        }

        if (WeatherObservations.sensorCount(this) > 0) {

            divider(box);

            text(box, "Последний ручной ввод",
                15, BLUE, true);

            text(box,
                WeatherObservations.manualSummary(this),
                14, WHITE, false);

            text(box,
                date(WeatherObservations.manualTime(this),
                    "dd.MM.yyyy HH:mm"),

                12, MUTED, false);

            if (WeatherObservations.sensorWarning(this)) {

                text(box,
                    "⚠ Разница термометров больше 2°C",
                    13, ORANGE, true);
            }
        }

        button(box,
            "＋ Внести фактическую температуру",
            () -> manualDialog());

        divider(box);

        text(box, "Отдельная статистика", 17, BLUE, true);
        renderObservationScores(box, false);
        renderObservationScores(box, true);
        divider(box);
        WeatherCharts.addRanking(this, box);

        divider(box);

        WeatherCharts.addTo(this, box);

        divider(box);

        String selected =
            WeatherAccuracy.selectedModel(this);

        text(box, "Выбранный источник: " +
            ("auto".equals(selected)
                ? "Open-Meteo Auto" : selected),

            16, GREEN, true);

        button(box,
            "Выбрать источник прогноза",
            () -> modelDialog());

        text(box,
            "Рейтинг: последние 10 суток. "
            + "Сравниваются прогнозы "
            + "на 24–27 часов вперёд.",

            13, MUTED, false);
    }

    void renderObservationScores(LinearLayout box, boolean station) {
        text(box, station ? "Метеостанция Meteostat" : "Домашние термометры", 15, WHITE, true);
        for (WeatherAccuracy.Score score : WeatherAccuracy.ranking(this, station)) {
            String value = valid(score.mae) ? num(score.mae) + " °C · " + score.count
                + " / " + score.days + " дн." : "Ожидаем сопоставимые измерения";
            text(box, score.name + " · " + value, 13, score.reliable ? GREEN : MUTED, false);
        }
        text(box, "Средняя ошибка · число измерений / дни", 11, MUTED, false);
    }

    void observationModeDialog() {
        String[] modes = {"both","manual","station"};
        String[] labels = {"Авто + термометры","Только термометры","Только метеостанция"};
        int checked = Math.max(0, java.util.Arrays.asList(modes).indexOf(WeatherAccuracy.mode(this)));
        new AlertDialog.Builder(this)
            .setTitle(UiLanguage.tr(this, "Источник фактических данных"))
            .setSingleChoiceItems(UiLanguage.array(this, labels), checked, (dialog, which) -> {
                WeatherAccuracy.setMode(this, modes[which]);
                dialog.dismiss();
                showCache();
                WeatherWorker.refreshCurrent(this);
            })
            .setNegativeButton(UiLanguage.tr(this, "Отмена"),null).show();
    }

    void manualDialog() {

        LinearLayout layout = new LinearLayout(this);

        layout.setOrientation(1);

        layout.setPadding(
            dp(20), dp(8), dp(20), dp(8));

        int type = InputType.TYPE_CLASS_NUMBER
            | InputType.TYPE_NUMBER_FLAG_DECIMAL
            | InputType.TYPE_NUMBER_FLAG_SIGNED;

        EditText first = new EditText(this);
        first.setSingleLine(true);
        first.setHint(UiLanguage.tr(MainActivity.this, "Термометр №1, °C"));
        first.setInputType(type);

        layout.addView(first);

        EditText second = new EditText(this);
        second.setSingleLine(true);
        second.setHint(UiLanguage.tr(MainActivity.this, "Термометр №2 (необязательно)"));
        second.setInputType(type);

        layout.addView(second);

        TextView preview = new TextView(this);

        preview.setTextSize(16);

        preview.setPadding(
            0, dp(12), 0, dp(8));

        layout.addView(preview);

        android.text.TextWatcher watcher =
            new android.text.TextWatcher() {

                public void beforeTextChanged(
                    CharSequence s, int start,
                    int count, int after) {}

                public void onTextChanged(
                    CharSequence s, int start,
                    int before, int count) {

                    try {

                        double a = parse(first);

                        String z = second.getText()
                            .toString().trim();

                        if (!WeatherObservations
                            .validTemperature(a)) {

                            throw new Exception();
                        }

                        if (z.isEmpty()) {

                            preview.setText(UiLanguage.tr(MainActivity.this, 
                                "Температура: " + precise(a)));

                            preview.setTextColor(
                                0xff16834a);

                        } else {

                            double b = parse(second);

                            if (!WeatherObservations
                                .validTemperature(b)) {

                                throw new Exception();
                            }

                            boolean warning =
                                WeatherObservations
                                    .hasSensorWarning(a, b);

                            preview.setText(UiLanguage.tr(MainActivity.this, 

                                "Среднее: " +
                                precise((a + b) / 2)

                                + "\nРазница: " +
                                num(Math.abs(a - b)) + "°C"

                                + (warning
                                    ? "\nПроверьте термометры"
                                    : "")));

                            preview.setTextColor(
                                warning
                                    ? 0xffcc7800
                                    : 0xff16834a);
                        }

                    } catch (Exception e) {

                        preview.setText(UiLanguage.tr(MainActivity.this, 
                            "Введите температуру"));
                    }
                }

                public void afterTextChanged(
                    android.text.Editable e) {}
            };

        first.addTextChangedListener(watcher);
        second.addTextChangedListener(watcher);

        AlertDialog dialog =
            new AlertDialog.Builder(this)
                .setTitle(UiLanguage.tr(MainActivity.this, "Фактическая температура"))
                .setView(layout)
                .setNegativeButton(UiLanguage.tr(MainActivity.this, "Отмена"), null)
                .setPositiveButton(UiLanguage.tr(MainActivity.this, "Сохранить"), null)
                .create();

        dialog.setOnShowListener(v -> {

            dialog.getButton(
                AlertDialog.BUTTON_POSITIVE)

                .setOnClickListener(b -> {

                    try {

                        double t1 = parse(first);

                        if (!WeatherObservations
                            .validTemperature(t1)) {

                            throw new Exception();
                        }

                        String z = second.getText()
                            .toString().trim();

                        if (z.isEmpty()) {

                            WeatherObservations.addManual(
                                this, t1);

                            dialog.dismiss();

                            measurementSaved();

                            return;
                        }

                        double t2 = parse(second);

                        if (!WeatherObservations
                            .validTemperature(t2)) {

                            throw new Exception();
                        }

                        Runnable save = () -> {

                            WeatherObservations.addTwoSensors(
                                this, t1, t2);

                            dialog.dismiss();

                            measurementSaved();
                        };

                        if (WeatherObservations
                            .hasSensorWarning(t1, t2)) {

                            new AlertDialog.Builder(this)

                                .setTitle(UiLanguage.tr(MainActivity.this, 
                                    "Проверьте термометры"))

                                .setMessage(UiLanguage.tr(MainActivity.this, 
                                    "Разница: " +
                                    num(Math.abs(t1 - t2))
                                    + "°C.\n"
                                    + "Сохранить среднее значение?"))

                                .setNegativeButton(UiLanguage.tr(MainActivity.this, 
                                    "Отмена"), null)

                                .setPositiveButton(UiLanguage.tr(MainActivity.this, 
                                    "Сохранить"),
                                    (d, w) -> save.run())

                                .show();

                        } else {

                            save.run();
                        }

                    } catch (Exception e) {

                        Toast.makeText(this,UiLanguage.tr(MainActivity.this, 
                            "Проверьте температуру"),
                            Toast.LENGTH_SHORT).show();
                    }
                });
        });

        dialog.show();
    }

    double parse(EditText field) {

        return Double.parseDouble(
            field.getText().toString()
                .trim().replace(",", "."));
    }

    void measurementSaved() {

        showCache();

        WeatherWidget.updateAll(this);

        WeatherWorker.refreshNow(this);

        Toast.makeText(this,UiLanguage.tr(MainActivity.this, 
            "Измерение сохранено"),
            Toast.LENGTH_SHORT).show();
    }

    void modelDialog() {

        ArrayList<String> labels = new ArrayList<>();

        ArrayList<String> values = new ArrayList<>();

        labels.add("Автоматически — лучшая модель");
        values.add("auto");

        String[] names = {
            "ECMWF — Европа",
            "ICON — Германия",
            "GFS — США",
            "GEM — Канада",
            "UKMO — Великобритания",
            "OpenWeather"
        };

        for (int i = 0; i < NAMES.length; i++) {

            if (i == 5
                && !OpenWeather.isEnabled(this)) {

                continue;
            }

            labels.add(names[i]);
            values.add(NAMES[i]);
        }

        String current =
            accuracyPrefs(this).getString(
                "selected_model", "auto");

        int checked = Math.max(
            0, values.indexOf(current));

        new AlertDialog.Builder(this)

            .setTitle(UiLanguage.tr(MainActivity.this, "Источник прогноза"))

            .setSingleChoiceItems(
                UiLanguage.array(MainActivity.this,labels.toArray(new String[0])),
                checked, (dialog, which) -> {

                    WeatherAccuracy.setSelectedModel(
                        this, values.get(which));

                    dialog.dismiss();

                    showCache();

                    status.setText(UiLanguage.tr(MainActivity.this, 
                        "Загрузка выбранного источника..."));

                    WeatherWorker.refreshNow(this);
                })

            .setNegativeButton(UiLanguage.tr(MainActivity.this, "Отмена"), null)

            .show();
    }

    void openWeatherDialog() {

        LinearLayout layout = new LinearLayout(this);

        layout.setOrientation(1);

        layout.setPadding(
            dp(20), dp(10), dp(20), dp(10));

        CheckBox enabled = new CheckBox(this);

        enabled.setText(UiLanguage.tr(MainActivity.this, "Использовать OpenWeather"));

        enabled.setChecked(
            OpenWeather.isEnabled(this));

        layout.addView(enabled);

        EditText key = new EditText(this);

        key.setSingleLine(true);
        key.setHint("API-ключ OpenWeather");

        key.setInputType(
            InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        key.setText(OpenWeather.getKey(this));

        layout.addView(key);

        TextView result = new TextView(this);

        result.setText(UiLanguage.tr(MainActivity.this, OpenWeather.getStatus(this)));

        result.setPadding(
            0, dp(8), 0, dp(8));

        layout.addView(result);

        Button check = new Button(this);

        check.setText(UiLanguage.tr(MainActivity.this, "Проверить API"));
        check.setAllCaps(false);

        layout.addView(check);

        AlertDialog dialog =
            new AlertDialog.Builder(this)

                .setTitle("OpenWeather API")

                .setView(layout)

                .setNegativeButton(UiLanguage.tr(MainActivity.this, "Отмена"), null)

                .setNeutralButton(UiLanguage.tr(MainActivity.this, 
                    "Удалить ключ"), (d, w) -> {

                        OpenWeather.clearKey(this);

                        WeatherWorker.refreshNow(this);

                        showCache();
                    })

                .setPositiveButton(UiLanguage.tr(MainActivity.this, 
                    "Сохранить"), (d, w) -> {

                        String old =
                            OpenWeather.getKey(this);

                        String value =
                            key.getText().toString().trim();

                        if (!value.equals(old)) {

                            OpenWeather.saveKey(this, value);
                        }

                        OpenWeather.setEnabled(this,
                            enabled.isChecked()
                            && !value.isEmpty());

                        WeatherWorker.refreshNow(this);

                        showCache();
                    })

                .create();

        check.setOnClickListener(v -> {

            String value =
                key.getText().toString().trim();

            if (value.isEmpty()) {

                result.setText(UiLanguage.tr(MainActivity.this, "Введите API-ключ"));
                return;
            }

            result.setText(UiLanguage.tr(MainActivity.this, "Проверка..."));

            check.setEnabled(false);
            key.setEnabled(false);
            enabled.setEnabled(false);

            String oldKey = OpenWeather.getKey(this);

            boolean oldEnabled =
                OpenWeather.isEnabled(this);

            OpenWeather.saveKey(this, value);
            OpenWeather.setEnabled(this, true);

            new Thread(() -> {

                String message;

                try {

                    OpenWeather.checkKey(this);

                    message =
                        OpenWeather.getStatus(this);

                } catch (Exception e) {

                    message = "Ошибка проверки API";
                }

                if (!oldKey.equals(value)) {

                    OpenWeather.saveKey(this, oldKey);
                }

                OpenWeather.setEnabled(
                    this, oldEnabled);

                String finalMessage = message;

                runOnUiThread(() -> {

                    if (isFinishing() || isDestroyed())
                        return;

                    result.setText(UiLanguage.tr(MainActivity.this, finalMessage));

                    check.setEnabled(true);
                    key.setEnabled(true);
                    enabled.setEnabled(true);

                    if (dialog.isShowing()) {

                        dialog.getButton(
                            AlertDialog.BUTTON_POSITIVE)
                            .setEnabled(true);

                        dialog.getButton(
                            AlertDialog.BUTTON_NEUTRAL)
                            .setEnabled(true);
                    }

                    dialog.setCancelable(true);
                });

            }).start();

            dialog.getButton(
                AlertDialog.BUTTON_POSITIVE)
                .setEnabled(false);

            dialog.getButton(
                AlertDialog.BUTTON_NEUTRAL)
                .setEnabled(false);

            dialog.setCancelable(false);
        });

        dialog.show();
    }

    void renderHistory(LinearLayout box) {

        try {

            JSONArray history = new JSONArray(
                prefs.getString("history", "[]"));

            text(box, "Расчётная погода · 30 дней",
                16, BLUE, true);

            text(box,
                "Записей: " + history.length(),
                14, MUTED, false);

            int start = Math.max(
                0, history.length() - 48);

            String[] keys = {
                "temperature", "pressure", "wind"
            };

            String[] titles = {
                "Температура, °C",
                "Давление, гПа",
                "Ветер, м/с"
            };

            int[] colors = {ORANGE, BLUE, GREEN};

            for (int s = 0; s < keys.length; s++) {

                double[] values =
                    new double[history.length() - start];

                String[] labels =
                    new String[values.length];

                for (int i = start;
                    i < history.length(); i++) {

                    JSONObject item =
                        history.getJSONObject(i);

                    values[i - start] =
                        item.optDouble(keys[s]);

                    labels[i - start] =
                        date(item.optLong("time"),
                            "dd.MM HH:mm");
                }

                if (values.length > 1) {

                    text(box, titles[s],
                        15, WHITE, true);

                    box.addView(
                        new Graph(values, labels, colors[s]),
                        new LinearLayout.LayoutParams(
                            -1, dp(190)));
                }
            }

            for (int i = history.length() - 1;
                i >= Math.max(0, history.length() - 10);
                i--) {

                JSONObject item =
                    history.getJSONObject(i);

                text(box,

                    date(item.optLong("time"),
                        "dd.MM HH:mm")

                    + "  " +
                    precise(item.optDouble("temperature"))

                    + "  " +
                    integer(item.optDouble("pressure"))

                    + " гПа",

                    13, WHITE, false);

                text(box,
                    item.optString("source", ""),
                    11, MUTED, false);
            }

            divider(box);

            text(box, "Фактические измерения",
                17, BLUE, true);

            JSONArray observations =
                WeatherAccuracy.chartData(this);

            for (int i = observations.length() - 1;
                i >= Math.max(
                    0, observations.length() - 15);
                i--) {

                JSONObject item =
                    observations.getJSONObject(i);

                text(box,
                    date(item.optLong("time"),
                        "dd.MM HH:mm")

                    + "  " +
                    precise(item.optDouble("actual")),

                    14, GREEN, false);
            }

            if (observations.length() == 0) {

                text(box, "Измерений пока нет",
                    14, MUTED, false);
            }

        } catch (Exception ignored) {}
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 1301 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            SmartPro.writeCsv(this, data.getData());
        }
    }

    void renderSettings(LinearLayout box) {

        button(box, "🌐 Язык интерфейса", () -> languageDialog());
        divider(box);
        SmartPro.renderSettings(this, box);

        text(box, "Город: " + Place.name(this),
            17, BLUE, true);

        text(box, "Прогноз по выбранным координатам; режим статистики настраивается отдельно.",
            13, MUTED, false);

        button(box,
            "Источник прогноза",
            () -> modelDialog());
        button(box, "Источник фактических данных", () -> observationModeDialog());

        divider(box);

        text(box, "OpenWeather API",
            19, BLUE, true);

        text(box,

            OpenWeather.isEnabled(this)
                ? "Включён"
                : "Отключён",

            14, OpenWeather.isEnabled(this)
                ? GREEN : MUTED, true);

        text(box, OpenWeather.getStatus(this),
            13, MUTED, false);

        button(box,
            "Настроить API-ключ",
            () -> openWeatherDialog());

        divider(box);

        CheckBox correction = new CheckBox(this);

        correction.setText(UiLanguage.tr(MainActivity.this, 
            "Автоматическая поправка температуры"));

        correction.setTextColor(WHITE);

        correction.setChecked(
            prefs.getBoolean("correction_enabled", true));

        box.addView(correction);

        text(box,
            "Поправка рассчитывается по фактическим "
            + "измерениям после накопления статистики.",

            13, MUTED, false);

        correction.setOnCheckedChangeListener(
            (b, checked) -> {

                prefs.edit()
                    .putBoolean("correction_enabled",
                        checked)
                    .apply();

                WeatherWorker.refreshNow(this);
            });

        divider(box);

        int opacity = prefs.getInt(
            "widget_opacity", 90);

        TextView label = text(box,

            "Непрозрачность виджета: "
            + opacity + "%",

            16, WHITE, false);

        SeekBar seek = new SeekBar(this);

        seek.setMax(100);
        seek.setProgress(opacity);

        box.addView(seek);

        seek.setOnSeekBarChangeListener(
            new SeekBar.OnSeekBarChangeListener() {

                public void onProgressChanged(
                    SeekBar s, int value, boolean user) {

                    label.setText(UiLanguage.tr(MainActivity.this, 
                        "Непрозрачность виджета: "
                        + value + "%"));
                }

                public void onStartTrackingTouch(
                    SeekBar s) {}

                public void onStopTrackingTouch(
                    SeekBar s) {

                    prefs.edit()
                        .putInt("widget_opacity",
                            s.getProgress())
                        .apply();

                    WeatherWidget.updateAll(
                        MainActivity.this);
                }
            });

        text(box,
            "Фоновое обновление каждые 3 часа",
            14, MUTED, false);

        button(box,
            "Настройки батареи приложения", () -> {

                Intent intent = new Intent(
                    android.provider.Settings
                        .ACTION_APPLICATION_DETAILS_SETTINGS);

                intent.setData(android.net.Uri.parse(
                    "package:" + getPackageName()));

                startActivity(intent);
            });
    }

    void addGraph(
        LinearLayout box,
        JSONObject h,
        int start,
        int limit,
        String title,
        String key,
        int color) {

        JSONArray times = h.optJSONArray("time");

        if (times == null) return;

        int count = Math.min(
            limit, times.length() - start);

        if (count < 2) return;

        double[] values = new double[count];

        String[] labels = new String[count];

        for (int i = 0; i < count; i++) {

            values[i] = val(h, key, start + i);

            labels[i] = timeOnly(
                times.optString(start + i));
        }

        text(box, title, 16, WHITE, true);

        box.addView(
            new Graph(values, labels, color),

            new LinearLayout.LayoutParams(
                -1, dp(190)));
    }

    class Graph extends View {

        final double[] values;

        final String[] labels;

        final int color;

        final Paint p =
            new Paint(Paint.ANTI_ALIAS_FLAG);

        Graph(double[] v, String[] l, int c) {

            super(MainActivity.this);

            values = v;
            labels = l;
            color = c;
        }

        @Override
        protected void onDraw(Canvas canvas) {

            super.onDraw(canvas);

            if (values.length < 2) return;

            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;

            for (double v : values) {

                if (!valid(v)) continue;

                min = Math.min(min, v);
                max = Math.max(max, v);
            }

            if (!valid(min)) {

                p.setColor(MUTED);
                p.setTextSize(dp(14));

                canvas.drawText(
                    "Нет данных",
                    dp(12), dp(35), p);

                return;
            }

            if (max == min) {
                max += 1;
                min -= 1;
            }

            float left = dp(45);
            float right = getWidth() - dp(12);
            float top = dp(15);
            float bottom = getHeight() - dp(30);

            if (right <= left || bottom <= top)
                return;

            p.setTextSize(dp(10));
            p.setStrokeWidth(dp(1));

            for (int i = 0; i <= 4; i++) {

                float y = top +
                    (bottom - top) * i / 4f;

                double value =
                    max - (max - min) * i / 4.0;

                p.setColor(0xff344658);

                canvas.drawLine(
                    left, y, right, y, p);

                p.setColor(MUTED);

                canvas.drawText(
                    num(value),
                    0, y + dp(3), p);
            }

            p.setColor(color);
            p.setStrokeWidth(dp(2));

            for (int i = 0; i < values.length; i++) {

                if (!valid(values[i])) continue;

                float x2 = left +
                    (right - left) * i
                    / (values.length - 1);

                float y2 = bottom -
                    (float)((values[i] - min)
                        / (max - min))
                    * (bottom - top);

                canvas.drawCircle(x2, y2, dp(2), p);

                if (i == 0
                    || !valid(values[i - 1])) continue;

                float x1 = left +
                    (right - left) * (i - 1)
                    / (values.length - 1);

                float y1 = bottom -
                    (float)((values[i - 1] - min)
                        / (max - min))
                    * (bottom - top);

                canvas.drawLine(
                    x1, y1, x2, y2, p);
            }

            p.setColor(MUTED);

            for (int i = 0; i < 4; i++) {

                int index =
                    i * (values.length - 1) / 3;

                float x = left +
                    (right - left) * index
                    / (values.length - 1);

                String label = labels[index];

                if (label.length() > 5) {

                    label = label.substring(
                        label.length() - 5);
                }

                float w = p.measureText(label);

                x = Math.max(0,
                    Math.min(x - w / 2,
                        getWidth() - w));

                canvas.drawText(
                    label, x,
                    bottom + dp(18), p);
            }
        }
    }
}
