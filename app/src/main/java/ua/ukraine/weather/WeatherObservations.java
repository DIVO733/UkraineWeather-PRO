
package ua.ukraine.weather;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

public final class WeatherObservations {

    private static final String PREFS =
            "weather_observations";

    private static final String METAR_URL =
            "https://aviationweather.gov/api/data/metar"
            + "?ids=UKOH&format=json&hours=24";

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

        long previousTime =
                preferences.getLong("latest_time", 0);

        if (time < previousTime) {
            return;
        }

        preferences.edit()
                .putLong("latest_time", time)
                .putFloat(
                        "latest_temperature",
                        (float) temperature)
                .putString("latest_source", source)
                .apply();
    }

    public static double latestTemperature(
            Context context) {

        return prefs(context).getFloat(
                "latest_temperature", Float.NaN);
    }

    public static long latestTime(Context context) {

        return prefs(context).getLong(
                "latest_time", 0);
    }

    public static String latestSource(Context context) {

        return prefs(context).getString(
                "latest_source", "Нет данных");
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

        HttpURLConnection connection = null;

        try {

            connection = (HttpURLConnection)
                    new URL(METAR_URL).openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);

            connection.setRequestProperty(
                    "Accept", "application/json");

            int code = connection.getResponseCode();

            if (code == 204) {

                setStatus(
                        context,
                        "Метеостанция UKOH: нет наблюдений");

                return 0;
            }

            if (code != 200) {

                setStatus(
                        context,
                        "Метеостанция UKOH: HTTP " + code);

                return 0;
            }

            StringBuilder response =
                    new StringBuilder();

            try (BufferedReader reader =
                         new BufferedReader(
                                 new InputStreamReader(
                                         connection.getInputStream(),
                                         "UTF-8"))) {

                String line;

                while ((line = reader.readLine()) != null) {

                    response.append(line);
                }
            }

            if (response.length() == 0) {

                setStatus(
                        context,
                        "Метеостанция UKOH: нет данных");

                return 0;
            }

            JSONArray records =
                    new JSONArray(response.toString());

            int count = 0;

            long now = System.currentTimeMillis();

            for (int i = 0; i < records.length(); i++) {

                JSONObject record =
                        records.optJSONObject(i);

                if (record == null) {
                    continue;
                }

                String station =
                        record.optString("icaoId", "");

                if (!"UKOH".equalsIgnoreCase(station)) {
                    continue;
                }

                double temperature =
                        record.optDouble(
                                "temp", Double.NaN);

                long time =
                        record.optLong("obsTime", 0);

                if (time > 0
                        && time < 100000000000L) {

                    time *= 1000L;
                }

                if (!validTemperature(temperature)
                        || time <= 0
                        || time > now
                        || time < now - 24 * 3600000L) {

                    continue;
                }

                WeatherAccuracy.saveObservation(
                        context,
                        time,
                        temperature,
                        "METAR UKOH");

                saveLatest(
                        context,
                        time,
                        temperature,
                        "Метеостанция UKOH");

                count++;
            }

            if (count > 0) {

                setStatus(
                        context,
                        "UKOH: получено наблюдений — "
                                + count);

            } else {

                setStatus(
                        context,
                        "UKOH: актуальные наблюдения отсутствуют");
            }

            return count;

        } catch (Exception e) {

            setStatus(
                    context,
                    "Метеостанция UKOH недоступна");

            return 0;

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
