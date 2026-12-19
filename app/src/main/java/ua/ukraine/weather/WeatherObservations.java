
package ua.ukraine.weather;

import android.content.Context;
import android.content.SharedPreferences;


import java.util.Locale;

public final class WeatherObservations {

    private static final String PREFS =
            "weather_observations";

    public static final double SENSOR_WARNING = 2.0;

    private static final long FRESH_TIME =
            2 * 3600000L;

    private WeatherObservations() {
    }

    private static SharedPreferences prefs(Context context) {

        return context.getSharedPreferences(
                Place.scope(context, PREFS), Context.MODE_PRIVATE);
    }

    public static boolean validTemperature(double value) {

        return !Double.isNaN(value)
                && !Double.isInfinite(value)
                && value >= -70
                && value <= 65;
    }

    public static double sensorDifference(
            double first, double second) {

        return Math.abs(first - second);
    }

    public static boolean hasSensorWarning(
            double first, double second) {

        return validTemperature(first)
                && validTemperature(second)
                && sensorDifference(first, second)
                > SENSOR_WARNING;
    }

    public static double averageTemperature(
            double first, double second) {

        if (!validTemperature(first)
                || !validTemperature(second)) {

            return Double.NaN;
        }

        return (first + second) / 2.0;
    }

    private static void setStatus(
            Context context, String status) {

        prefs(context).edit()
                .putString("status", status)
                .apply();
    }

    public static String status(Context context) {

        return prefs(context).getString(
                "status",
                "Ожидаем фактические измерения");
    }

    private static synchronized void saveLatest(
            Context context,
            long time,
            double temperature,
            String source) {

        if (!validTemperature(temperature)) {
            return;
        }

        SharedPreferences preferences = prefs(context);

        long previousTime = latestTime(context);

        if (time < previousTime) {
            if(!preferences.contains("manual_latest_time")) {
                preferences.edit().putLong("manual_latest_time",previousTime)
                    .putFloat("manual_latest_temperature",(float)latestTemperature(context))
                    .putString("manual_latest_source",latestSource(context)).apply();
            }
            return;
        }

        preferences.edit()
                .putLong("manual_latest_time", time)
                .putFloat(
                        "manual_latest_temperature",
                        (float) temperature)
                .putString("manual_latest_source", source)
                .apply();
    }

    // Existing installs can contain Kherson METAR in the legacy latest fields.
    // Migrate only legacy readings that explicitly came from the user's thermometers.
    private static boolean legacyLatestIsManual(SharedPreferences p) {
        String source=p.getString("latest_source","");
        return "Домашний термометр".equals(source)||"Среднее двух термометров".equals(source);
    }

    private static boolean useLegacyLatest(SharedPreferences p) {
        return legacyLatestIsManual(p) && p.getLong("latest_time",0)>=p.getLong("manual_time",0);
    }

    public static double latestTemperature(Context context) {
        SharedPreferences p=prefs(context);
        if(p.contains("manual_latest_time")) return p.getFloat("manual_latest_temperature", Float.NaN);
        return p.getFloat(useLegacyLatest(p)?"latest_temperature":"manual_temperature", Float.NaN);
    }

    public static long latestTime(Context context) {
        SharedPreferences p=prefs(context);
        if(p.contains("manual_latest_time")) return p.getLong("manual_latest_time",0);
        return p.getLong(useLegacyLatest(p)?"latest_time":"manual_time",0);
    }

    public static String latestSource(Context context) {
        SharedPreferences p=prefs(context);
        if(p.contains("manual_latest_time")) return p.getString("manual_latest_source","Нет данных");
        if(useLegacyLatest(p)) return p.getString("latest_source","Нет данных");
        return sensorCount(context) == 2 ? "Среднее двух термометров" :
                (sensorCount(context) == 1 ? "Домашний термометр" : "Нет данных");
    }

    public static boolean isFresh(Context context) {

        long time = latestTime(context);

        long age = System.currentTimeMillis() - time;

        return time > 0
                && age >= 0
                && age <= FRESH_TIME
                && validTemperature(
                        latestTemperature(context));
    }

    public static synchronized void addManual(
            Context context, double temperature) {

        addManual(
                context,
                System.currentTimeMillis(),
                temperature);
    }

    public static synchronized void addManual(
            Context context,
            long time,
            double temperature) {

        long now = System.currentTimeMillis();

        if (!validTemperature(temperature)
                || time <= 0
                || time > now
                || time < now - WeatherAccuracy.WINDOW) {

            return;
        }

        WeatherAccuracy.saveObservation(
                context,
                time,
                temperature,
                "manual");

        saveLatest(
                context,
                time,
                temperature,
                "Домашний термометр");

        prefs(context).edit()
                .putFloat(
                        "sensor_1",
                        (float) temperature)
                .remove("sensor_2")
                .putInt("sensor_count", 1)
                .putLong("manual_time", time)
                .putFloat(
                        "manual_temperature",
                        (float) temperature)
                .putBoolean("sensor_warning", false)
                .apply();
    }

    public static synchronized void addTwoSensors(
            Context context,
            double first,
            double second) {

        addTwoSensors(
                context,
                System.currentTimeMillis(),
                first,
                second);
    }

    public static synchronized void addTwoSensors(
            Context context,
            long time,
            double first,
            double second) {

        long now = System.currentTimeMillis();

        double average =
                averageTemperature(first, second);

        if (!validTemperature(average)
                || time <= 0
                || time > now
                || time < now - WeatherAccuracy.WINDOW) {

            return;
        }

        boolean warning =
                hasSensorWarning(first, second);

        WeatherAccuracy.saveObservation(
                context,
                time,
                average,
                "manual");

        saveLatest(
                context,
                time,
                average,
                "Среднее двух термометров");

        prefs(context).edit()
                .putFloat("sensor_1", (float) first)
                .putFloat("sensor_2", (float) second)
                .putInt("sensor_count", 2)
                .putLong("manual_time", time)
                .putFloat(
                        "manual_temperature",
                        (float) average)
                .putBoolean("sensor_warning", warning)
                .apply();
    }

    public static int sensorCount(Context context) {

        return prefs(context).getInt(
                "sensor_count", 0);
    }

    public static double firstSensor(Context context) {

        return prefs(context).getFloat(
                "sensor_1", Float.NaN);
    }

    public static double secondSensor(Context context) {

        return prefs(context).getFloat(
                "sensor_2", Float.NaN);
    }

    public static double manualTemperature(
            Context context) {

        return prefs(context).getFloat(
                "manual_temperature", Float.NaN);
    }

    public static long manualTime(Context context) {

        return prefs(context).getLong(
                "manual_time", 0);
    }

    public static boolean sensorWarning(
            Context context) {

        return prefs(context).getBoolean(
                "sensor_warning", false);
    }

    public static String manualSummary(Context context) {

        int count = sensorCount(context);

        if (count == 0) {
            return "Ручные измерения отсутствуют";
        }

        if (count == 1) {

            return String.format(
                    Locale.US,
                    "Термометр №1: %+.1f°C",
                    firstSensor(context));
        }

        return String.format(
                Locale.US,
                "Термометр №1: %+.1f°C\n"
                        + "Термометр №2: %+.1f°C\n"
                        + "Среднее: %+.1f°C\n"
                        + "Разница: %.1f°C",
                firstSensor(context),
                secondSensor(context),
                manualTemperature(context),
                sensorDifference(
                        firstSensor(context),
                        secondSensor(context)));
    }

    public static int fetch(Context context) {
        return StationObservations.fetch(context);
    }
}
