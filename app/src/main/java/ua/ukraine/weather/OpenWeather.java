
package ua.ukraine.weather;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;

import java.net.URL;
import java.net.URLEncoder;
import java.net.HttpURLConnection;

import java.text.SimpleDateFormat;

import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class OpenWeather {

    public static final String NAME = "OpenWeather";

    private static final String PREFS =
        "openweather_settings";

    private static final String BASE =
        "https://api.openweathermap.org/data/2.5/";

    private static final String LOCATION =
        "?lat=46.6354&lon=32.6169"
        + "&units=metric&lang=ru";

    private static SharedPreferences prefs(Context c) {

        return c.getSharedPreferences(
            PREFS, Context.MODE_PRIVATE);
    }

    public static void saveKey(
        Context c, String key) {

        prefs(c).edit()
            .putString("api_key",
                key == null ? "" : key.trim())
            .remove("status")
            .apply();
    }

    public static String getKey(Context c) {

        return prefs(c)
            .getString("api_key", "");
    }

    public static void clearKey(Context c) {

        prefs(c).edit()
            .remove("api_key")
            .remove("status")
            .putBoolean("enabled", false)
            .apply();
    }

    public static void setEnabled(
        Context c, boolean enabled) {

        prefs(c).edit()
            .putBoolean("enabled", enabled)
            .apply();
    }

    public static boolean isEnabled(Context c) {

        return prefs(c)
            .getBoolean("enabled", true)
            && !getKey(c).isEmpty();
    }

    public static String getStatus(Context c) {

        return prefs(c).getString(
            "status",
            "API-ключ не проверен");
    }

    private static void setStatus(
        Context c, String status) {

        prefs(c).edit()
            .putString("status", status)
            .apply();
    }

    private static JSONObject request(
        Context c, String endpoint)
        throws Exception {

        String key = getKey(c);

        if (key.isEmpty()) {

            throw new IOException(
                "API-ключ не указан");
        }

        String address = BASE
            + endpoint
            + Place.url(c, LOCATION)
            + "&appid="
            + URLEncoder.encode(key, "UTF-8");

        HttpURLConnection connection =
            (HttpURLConnection)
                new URL(address).openConnection();

        connection.setRequestMethod("GET");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);

        connection.setRequestProperty(
            "Accept", "application/json");

        try {

            int code =
                connection.getResponseCode();

            if (code == 401) {

                throw new IOException(
                    "Неверный или неактивный API-ключ");
            }

            if (code == 429) {

                throw new IOException(
                    "Превышен лимит запросов API");
            }

            if (code == 403) {

                throw new IOException(
                    "Доступ к API запрещён");
            }

            if (code != 200) {

                throw new IOException(
                    "Ошибка HTTP " + code);
            }

            StringBuilder result =
                new StringBuilder();

            try (BufferedReader reader =
                new BufferedReader(
                    new InputStreamReader(
                        connection.getInputStream(),
                        "UTF-8"))) {

                String line;

                while ((line =
                    reader.readLine()) != null) {

                    result.append(line);
                }
            }

            return new JSONObject(
                result.toString());

        } finally {

            connection.disconnect();
        }
    }

    public static boolean checkKey(Context c) {

        if (getKey(c).isEmpty()) {

            setStatus(c, "API-ключ не указан");

            return false;
        }

        try {

            JSONObject current =
                request(c, "weather");

            JSONObject forecast =
                request(c, "forecast");

            JSONObject main =
                current.getJSONObject("main");

            if (!Double.isFinite(
                main.optDouble("temp"))) {

                throw new IOException(
                    "Нет данных температуры");
            }

            JSONArray list =
                forecast.getJSONArray("list");

            if (list.length() == 0) {

                throw new IOException(
                    "Прогноз недоступен");
            }

            setStatus(c, "API работает");

            return true;

        } catch (Exception e) {

            setStatus(c, safeError(e));

            return false;
        }
    }

    public static JSONObject fetchCurrent(
        Context c) throws Exception {

        if (!isEnabled(c)) {

            throw new IOException(
                "OpenWeather отключён");
        }

        JSONObject result =
            request(c, "weather");

        result.getJSONObject("main");

        return result;
    }

    public static JSONObject fetchForecast(
        Context c) throws Exception {

        if (!isEnabled(c)) {

            throw new IOException(
                "OpenWeather отключён");
        }

        JSONObject result =
            request(c, "forecast");

        result.getJSONArray("list");

        return result;
    }

    private static String localTime(long seconds) {

        SimpleDateFormat format =
            new SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm",
                Locale.ROOT);

        format.setTimeZone(
            TimeZone.getTimeZone("Europe/Kyiv"));

        return format.format(
            new Date(seconds * 1000L));
    }

    private static double number(
        JSONObject object, String key) {

        if (object == null) {

            return Double.NaN;
        }

        return object.optDouble(
            key, Double.NaN);
    }

    private static void addNumber(
        JSONArray array, double value) {

        if (!Double.isFinite(value)) {

            array.put(JSONObject.NULL);

            return;
        }

        try {

            array.put(value);

        } catch (JSONException e) {

            array.put(JSONObject.NULL);
        }
    }

    private static int weatherCode(int id) {

        if (id >= 200 && id < 300)
            return 95;

        if (id >= 300 && id < 400)
            return 53;

        if (id == 511)
            return 66;

        if (id >= 500 && id < 600) {

            if (id == 500)
                return 61;

            if (id >= 502)
                return 65;

            return 63;
        }

        if (id >= 600 && id < 700) {

            if (id == 600)
                return 71;

            if (id == 602)
                return 75;

            return 73;
        }

        if (id >= 700 && id < 800)
            return 45;

        if (id == 800)
            return 0;

        if (id == 801)
            return 1;

        if (id == 802)
            return 2;

        if (id == 803 || id == 804)
            return 3;

        return -1;
    }

    private static String safeError(Exception e) {

        String message = e.getMessage();

        if (message != null) {

            if (message.startsWith("Ошибка HTTP")
                || message.startsWith("Неверный")
                || message.startsWith("Превышен")
                || message.startsWith("Доступ")
                || message.startsWith("API-ключ")
                || message.startsWith("Нет данных")
                || message.startsWith("Прогноз")
                || message.startsWith("OpenWeather")) {

                return message;
            }
        }

        if (e instanceof
            java.net.SocketTimeoutException) {

            return "Время ожидания API истекло";
        }

        if (e instanceof
            java.net.UnknownHostException) {

            return "Нет соединения с OpenWeather";
        }

        return "Ошибка получения данных OpenWeather";
    }

    public static JSONObject fetchModel(Context c) {

        JSONObject model = new JSONObject();

        try {

            model.put("name", NAME);

            if (!isEnabled(c)) {

                model.put("disabled", true);

                return model;
            }

            JSONObject raw = fetchForecast(c);

            JSONArray list =
                raw.getJSONArray("list");

            JSONArray times = new JSONArray();

            JSONArray temperatures =
                new JSONArray();

            JSONArray feels =
                new JSONArray();

            JSONArray humidity =
                new JSONArray();

            JSONArray pressure =
                new JSONArray();

            JSONArray surfacePressure =
                new JSONArray();

            JSONArray windSpeed =
                new JSONArray();

            JSONArray windDirection =
                new JSONArray();

            JSONArray windGusts =
                new JSONArray();

            JSONArray precipitation =
                new JSONArray();

            JSONArray weatherCodes =
                new JSONArray();

            JSONArray isDay =
                new JSONArray();

            int validCount = 0;

            for (int i = 0; i < list.length(); i++) {

                JSONObject item =
                    list.optJSONObject(i);

                if (item == null)
                    continue;

                long timestamp =
                    item.optLong("dt", 0);

                if (timestamp <= 0)
                    continue;

                JSONObject main =
                    item.optJSONObject("main");

                JSONObject wind =
                    item.optJSONObject("wind");

                JSONObject sys =
                    item.optJSONObject("sys");

                double temperature =
                    number(main, "temp");

                if (Double.isFinite(temperature)) {

                    validCount++;
                }

                times.put(localTime(timestamp));

                addNumber(
                    temperatures, temperature);

                addNumber(
                    feels,
                    number(main, "feels_like"));

                addNumber(
                    humidity,
                    number(main, "humidity"));

                addNumber(
                    pressure,
                    number(main, "sea_level"));

                addNumber(
                    surfacePressure,
                    number(main, "grnd_level"));

                addNumber(
                    windSpeed,
                    number(wind, "speed"));

                addNumber(
                    windDirection,
                    number(wind, "deg"));

                addNumber(
                    windGusts,
                    number(wind, "gust"));

                double pop =
                    item.optDouble(
                        "pop", Double.NaN);

                addNumber(
                    precipitation, pop * 100.0);

                int code = -1;

                JSONArray weather =
                    item.optJSONArray("weather");

                if (weather != null
                    && weather.length() > 0) {

                    JSONObject condition =
                        weather.optJSONObject(0);

                    if (condition != null) {

                        code = weatherCode(
                            condition.optInt(
                                "id", -1));
                    }
                }

                if (code >= 0) {

                    weatherCodes.put(code);

                } else {

                    weatherCodes.put(
                        JSONObject.NULL);
                }

                if (sys != null) {

                    String pod =
                        sys.optString("pod", "");

                    if ("d".equals(pod)) {

                        isDay.put(1);

                    } else if ("n".equals(pod)) {

                        isDay.put(0);

                    } else {

                        isDay.put(JSONObject.NULL);
                    }

                } else {

                    isDay.put(JSONObject.NULL);
                }
            }

            if (validCount == 0) {

                throw new IOException(
                    "Нет данных температуры");
            }

            JSONObject hourly =
                new JSONObject();

            hourly.put("time", times);

            hourly.put(
                "temperature_2m",
                temperatures);

            hourly.put(
                "apparent_temperature",
                feels);

            hourly.put(
                "relative_humidity_2m",
                humidity);

            hourly.put(
                "pressure_msl",
                pressure);

            hourly.put(
                "surface_pressure",
                surfacePressure);

            hourly.put(
                "wind_speed_10m",
                windSpeed);

            hourly.put(
                "wind_direction_10m",
                windDirection);

            hourly.put(
                "wind_gusts_10m",
                windGusts);

            hourly.put(
                "precipitation_probability",
                precipitation);

            hourly.put(
                "weather_code",
                weatherCodes);

            hourly.put(
                "is_day",
                isDay);

            JSONObject data =
                new JSONObject();

            data.put("hourly", hourly);

            data.put("interval_hours", 3);

            data.put("source", NAME);

            model.put("data", data);

            model.put(
                "updated",
                System.currentTimeMillis());

            setStatus(c, "API работает");

        } catch (Exception e) {

            try {

                model.put("name", NAME);

                model.put("error", true);

                model.put(
                    "message", safeError(e));

            } catch (JSONException ignored) {}

            setStatus(c, safeError(e));
        }

        return model;
    }
}
