
package ua.ukraine.weather;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.TimeZone;

public final class WeatherAccuracy {

    private static final String PREFS = "weather_accuracy";

    public static final long HOUR = 3600000L;
    public static final long DAY = 24 * HOUR;
    public static final long WINDOW = 10 * DAY;

    public static final String[] NAMES = {
            "ECMWF",
            "ICON",
            "GFS",
            "GEM",
            "UKMO",
            "OpenWeather"
    };

    private WeatherAccuracy() {
    }

    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(
                Place.scope(context, PREFS), Context.MODE_PRIVATE);
    }

    public static JSONObject read(Context context, String key) {
        try {
            return new JSONObject(
                    prefs(context).getString(key, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static long hour(long time) {
        return time / HOUR * HOUR;
    }

    public static long parseTime(String value) {
        try {
            SimpleDateFormat format = new SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm", Locale.US);

            format.setTimeZone(
                    TimeZone.getTimeZone("Europe/Kyiv"));

            format.setLenient(false);

            return format.parse(value).getTime();

        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean valid(double value) {
        return !Double.isNaN(value)
                && !Double.isInfinite(value)
                && value >= -70
                && value <= 65;
    }

    private static boolean known(String name) {
        for (String item : NAMES) {
            if (item.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static void prune(JSONObject object, long limit) {

        Iterator<String> iterator = object.keys();

        while (iterator.hasNext()) {
            String key = iterator.next();

            try {
                if (Long.parseLong(key) < limit) {
                    iterator.remove();
                }
            } catch (Exception e) {
                iterator.remove();
            }
        }
    }

    public static synchronized void saveForecasts(
            Context context, JSONArray models) {

        JSONObject forecasts = read(context, "forecasts");

        long now = System.currentTimeMillis();

        for (int m = 0; m < models.length(); m++) {

            try {
                JSONObject model = models.getJSONObject(m);

                if (model.optBoolean("error")
                        || model.optBoolean("disabled")) {
                    continue;
                }

                String name = model.optString("name");

                if (!known(name)) {
                    continue;
                }

                JSONObject data = model.getJSONObject("data");
                JSONObject hourly = data.getJSONObject("hourly");

                JSONArray times = hourly.getJSONArray("time");
                JSONArray temperatures =
                        hourly.getJSONArray("temperature_2m");

                long issued = model.optLong("updated", now);

                if (issued <= 0 || issued > now) {
                    continue;
                }

                int length = Math.min(
                        times.length(), temperatures.length());

                for (int i = 0; i < length; i++) {

                    long target = parseTime(times.optString(i));

                    if (target <= 0) {
                        continue;
                    }

                    target = hour(target);

                    long lead = target - issued;

                    if (lead < 24 * HOUR
                            || lead > 27 * HOUR) {
                        continue;
                    }

                    double temperature = temperatures.optDouble(
                            i, Double.NaN);

                    if (!valid(temperature)) {
                        continue;
                    }

                    String key = String.valueOf(target);

                    JSONObject row = forecasts.optJSONObject(key);

                    if (row == null) {
                        row = new JSONObject();
                    }

                    JSONObject old = row.optJSONObject(name);

                    if (old != null
                            && old.optLong("lead", Long.MAX_VALUE)
                            <= lead) {
                        continue;
                    }

                    JSONObject record = new JSONObject();

                    record.put("temperature", temperature);
                    record.put("issued", issued);
                    record.put("lead", lead);

                    row.put(name, record);
                    forecasts.put(key, row);
                }

            } catch (Exception ignored) {
            }
        }

        prune(forecasts, now - 11 * DAY);

        prefs(context).edit()
                .putString("forecasts", forecasts.toString())
                .apply();
    }

    public static synchronized void saveObservation(
            Context context,
            long time,
            double temperature,
            String source) {

        long now = System.currentTimeMillis();

        if (!valid(temperature)
                || time <= 0
                || time > now
                || time < now - WINDOW) {
            return;
        }

        JSONObject observations =
                read(context, "observations");

        long target = hour(time + HOUR / 2);

        String key = String.valueOf(target);

        JSONObject old = observations.optJSONObject(key);

        boolean manual = "manual".equals(source);

        if (old != null) {

            boolean oldManual =
                    "manual".equals(old.optString("source"));

            if (oldManual && !manual) {
                return;
            }

            if (oldManual == manual) {

                long oldDistance = Math.abs(
                        old.optLong("time") - target);

                long newDistance = Math.abs(time - target);

                if (oldDistance < newDistance) {
                    return;
                }
            }
        }

        try {
            JSONObject record = new JSONObject();

            record.put("temperature", temperature);
            record.put("time", time);
            record.put("source", source);

            observations.put(key, record);

            prune(observations, now - 11 * DAY);

            prefs(context).edit()
                    .putString(
                            "observations",
                            observations.toString())
                    .apply();

        } catch (Exception ignored) {
        }
    }

    public static class Score {

        public String name;

        public int count;
        public int days;

        public double mae;
        public double rmse;
        public double bias;

        public boolean reliable;

        public Score(String name) {
            this.name = name;
        }
    }

    private static ArrayList<String> activeModels(
            Context context) {

        ArrayList<String> result = new ArrayList<>();

        for (String name : NAMES) {

            if ("OpenWeather".equals(name)
                    && !OpenWeather.isEnabled(context)) {
                continue;
            }

            result.add(name);
        }

        return result;
    }

    private static ArrayList<Long> commonTimes(
            JSONObject forecasts,
            JSONObject observations,
            ArrayList<String> models) {

        ArrayList<Long> result = new ArrayList<>();

        long now = System.currentTimeMillis();
        long limit = now - WINDOW;

        Iterator<String> iterator = observations.keys();

        while (iterator.hasNext()) {

            String key = iterator.next();

            try {
                long time = Long.parseLong(key);

                if (time < limit || time > now) {
                    continue;
                }

                JSONObject actual =
                        observations.optJSONObject(key);

                JSONObject predicted =
                        forecasts.optJSONObject(key);

                if (actual == null || predicted == null) {
                    continue;
                }

                if (!valid(actual.optDouble(
                        "temperature", Double.NaN))) {
                    continue;
                }

                boolean complete = true;

                for (String name : models) {

                    JSONObject record =
                            predicted.optJSONObject(name);

                    if (record == null
                            || !valid(record.optDouble(
                            "temperature", Double.NaN))) {

                        complete = false;
                        break;
                    }
                }

                if (complete) {
                    result.add(time);
                }

            } catch (Exception ignored) {
            }
        }

        Collections.sort(result);

        return result;
    }

    private static Score calculate(
            String name,
            ArrayList<Long> times,
            JSONObject forecasts,
            JSONObject observations) {

        Score score = new Score(name);

        double absolute = 0;
        double squared = 0;
        double signed = 0;

        HashSet<String> days = new HashSet<>();

        SimpleDateFormat format =
                new SimpleDateFormat("yyyy-MM-dd", Locale.US);

        format.setTimeZone(
                TimeZone.getTimeZone("Europe/Kyiv"));

        for (long time : times) {

            String key = String.valueOf(time);

            try {
                double actual = observations
                        .getJSONObject(key)
                        .getDouble("temperature");

                double predicted = forecasts
                        .getJSONObject(key)
                        .getJSONObject(name)
                        .getDouble("temperature");

                if (!valid(actual) || !valid(predicted)) {
                    continue;
                }

                double error = predicted - actual;

                absolute += Math.abs(error);
                squared += error * error;
                signed += error;

                score.count++;

                days.add(format.format(new Date(time)));

            } catch (Exception ignored) {
            }
        }

        score.days = days.size();

        if (score.count > 0) {

            score.mae = absolute / score.count;

            score.rmse = Math.sqrt(
                    squared / score.count);

            score.bias = signed / score.count;

        } else {

            score.mae = Double.NaN;
            score.rmse = Double.NaN;
            score.bias = Double.NaN;
        }

        score.reliable =
                score.count >= 24 && score.days >= 3;

        return score;
    }

    private static JSONObject manualObservations(Context context) {
        JSONObject all = read(context, "observations");
        JSONObject result = new JSONObject();
        Iterator<String> keys = all.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            JSONObject row = all.optJSONObject(key);
            if (row != null && "manual".equals(row.optString("source"))) {
                try { result.put(key, row); } catch (Exception ignored) {}
            }
        }
        return result;
    }

    static String mode(Context context) {
        return prefs(context).getString("analysis_mode", "both");
    }

    static void setMode(Context context, String mode) {
        if (!"manual".equals(mode) && !"station".equals(mode)) mode = "both";
        prefs(context).edit().putString("analysis_mode", mode).apply();
    }

    static String modeLabel(Context context) {
        switch (mode(context)) {
            case "manual": return "Только термометры";
            case "station": return "Только метеостанция";
            default: return "Авто + термометры";
        }
    }

    // Combined mode uses separate rankings; reliable local measurements take priority.
    static boolean usesStation(Context context) {
        String mode = mode(context);
        if ("station".equals(mode)) return true;
        if ("manual".equals(mode)) return false;
        ArrayList<Score> manual = ranking(context, false);
        for (Score score : manual) if (score.reliable) return false;
        ArrayList<Score> station = ranking(context, true);
        for (Score score : station) if (score.reliable) return true;
        // Before a reliable ranking exists, show the source with more matched samples.
        int m = manual.isEmpty() ? 0 : manual.get(0).count;
        int a = station.isEmpty() ? 0 : station.get(0).count;
        return a > m;
    }

    static String sourceLabel(Context context) {
        return usesStation(context) ? "Метеостанция Meteostat" : "Домашние термометры";
    }

    public static ArrayList<Score> ranking(Context context) {
        return ranking(context, usesStation(context));
    }

    public static ArrayList<Score> ranking(Context context, boolean station) {

        JSONObject forecasts = read(context, "forecasts");

        JSONObject observations = station
                ? StationObservations.observations(context) : manualObservations(context);

        ArrayList<String> models = activeModels(context);

        ArrayList<Long> times = commonTimes(
                forecasts, observations, models);

        boolean openWeatherPending = false;

        if (models.contains("OpenWeather")) {

            Score trial = calculate(
                    "OpenWeather",
                    times,
                    forecasts,
                    observations);

            if (!trial.reliable) {

                models.remove("OpenWeather");

                openWeatherPending = true;

                times = commonTimes(
                        forecasts, observations, models);
            }
        }

        ArrayList<Score> result = new ArrayList<>();

        for (String name : models) {

            result.add(calculate(
                    name,
                    times,
                    forecasts,
                    observations));
        }

        Collections.sort(result, new Comparator<Score>() {

            @Override
            public int compare(Score a, Score b) {

                if (a.reliable != b.reliable) {
                    return a.reliable ? -1 : 1;
                }

                return Double.compare(a.mae, b.mae);
            }
        });

        if (openWeatherPending) {

            ArrayList<String> all = activeModels(context);

            ArrayList<Long> trialTimes = commonTimes(
                    forecasts, observations, all);

            Score pending = calculate(
                    "OpenWeather",
                    trialTimes,
                    forecasts,
                    observations);

            pending.reliable = false;

            result.add(pending);
        }

        return result;
    }

    public static String bestModel(Context context) {

        ArrayList<Score> scores = ranking(context);

        for (Score score : scores) {

            if (score.reliable
                    && !Double.isNaN(score.mae)) {
                return score.name;
            }
        }

        return "auto";
    }

    public static void setSelectedModel(
            Context context, String name) {

        if (!"auto".equals(name) && !known(name)) {
            name = "auto";
        }

        prefs(context).edit()
                .putString("selected_model", name)
                .apply();
    }

    public static String selectedModel(Context context) {

        String name = prefs(context).getString(
                "selected_model", "auto");

        if ("OpenWeather".equals(name)
                && !OpenWeather.isEnabled(context)) {
            return bestModel(context);
        }

        if ("auto".equals(name) || !known(name)) {
            return bestModel(context);
        }

        return name;
    }

    public static double correction(
            Context context, String name) {

        if (usesStation(context)) return 0;
        for (Score score : ranking(context, false)) {

            if (name.equals(score.name)
                    && score.reliable
                    && !Double.isNaN(score.bias)) {

                return Math.max(
                        -5.0,
                        Math.min(5.0, -score.bias));
            }
        }

        return 0;
    }

    public static double correctedTemperature(
            Context context,
            String name,
            double temperature) {

        if (!valid(temperature)) {
            return temperature;
        }

        return temperature + correction(context, name);
    }

    public static JSONArray chartData(Context context) {

        JSONObject forecasts = read(context, "forecasts");

        JSONObject observations = usesStation(context)
                ? StationObservations.observations(context) : manualObservations(context);

        JSONArray result = new JSONArray();

        ArrayList<Long> times = new ArrayList<>();

        long now = System.currentTimeMillis();

        Iterator<String> iterator = observations.keys();

        while (iterator.hasNext()) {

            try {
                long time = Long.parseLong(iterator.next());

                if (time >= now - WINDOW && time <= now) {
                    times.add(time);
                }

            } catch (Exception ignored) {
            }
        }

        Collections.sort(times);

        for (long time : times) {

            String key = String.valueOf(time);

            try {
                JSONObject actual =
                        observations.getJSONObject(key);

                JSONObject row = new JSONObject();

                row.put("time", time);

                double temperature = actual.optDouble(
                        "temperature", Double.NaN);

                if (!valid(temperature)) {
                    continue;
                }

                row.put("actual", temperature);

                JSONObject predicted =
                        forecasts.optJSONObject(key);

                if (predicted != null) {

                    for (String name : NAMES) {

                        JSONObject record =
                                predicted.optJSONObject(name);

                        if (record == null) {
                            continue;
                        }

                        double value = record.optDouble(
                                "temperature", Double.NaN);

                        if (valid(value)) {
                            row.put(name, value);
                        }
                    }
                }

                result.put(row);

            } catch (Exception ignored) {
            }
        }

        return result;
    }
}
