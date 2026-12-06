
package ua.ukraine.weather;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

public class WeatherWorker extends Worker {

    private static final String PERIODIC =
            "weather_periodic_v2";

    private static final String MANUAL =
            "weather_manual_v2";

    private static final long INTERVAL =
            3 * 3600000L;

    static final Object LOCK = new Object();

    public WeatherWorker(
            Context context,
            WorkerParameters params) {

        super(context, params);
    }

    @Override
    public Result doWork() {

        Context context = getApplicationContext();

        synchronized (LOCK) {

            SharedPreferences prefs =
                    MainActivity.cache(context);

            boolean manual = getInputData()
                    .getBoolean("manual", false);

            boolean forceCurrent = getInputData().getBoolean("force_current", false);
            boolean forecastError = false;

            long now = System.currentTimeMillis();

            long updated =
                    prefs.getLong("updated", 0);

            long modelsUpdated =
                    prefs.getLong("models_updated", 0);

            // Обновление погодных моделей.

            if (manual
                    || now - modelsUpdated >= INTERVAL) {

                try {

                    JSONArray previous = new JSONArray(
                            prefs.getString("models", "[]"));

                    MainActivity.fetchModels(context);

                    JSONArray received = new JSONArray(
                            prefs.getString("models", "[]"));

                    JSONArray models = new JSONArray();

                    JSONArray fresh = new JSONArray();

                    int successful = 0;

                    for (int i = 0;
                         i < received.length(); i++) {

                        JSONObject model =
                                received.optJSONObject(i);

                        if (model == null) {
                            continue;
                        }

                        String name =
                                model.optString("name");

                        if (OpenWeather.NAME.equals(name)) {
                            continue;
                        }

                        if (usable(model)) {

                            model.put(
                                    "updated",
                                    System.currentTimeMillis());

                            models.put(model);
                            fresh.put(model);

                            successful++;

                        } else {

                            JSONObject cached =
                                    findModel(previous, name);

                            if (usable(cached)) {

                                cached.put("stale", true);
                                models.put(cached);

                            } else {

                                models.put(model);
                            }
                        }
                    }

                    // Шестой источник — OpenWeather.

                    if (OpenWeather.isEnabled(context)) {

                        JSONObject openWeather =
                                OpenWeather.fetchModel(context);

                        if (usable(openWeather)) {

                            models.put(openWeather);
                            fresh.put(openWeather);

                        } else {

                            JSONObject cached = findModel(
                                    previous, OpenWeather.NAME);

                            if (usable(cached)) {

                                cached.put("stale", true);
                                models.put(cached);

                            } else {

                                models.put(openWeather);
                            }
                        }
                    }

                    // В рейтинг передаём только новые данные.

                    WeatherAccuracy.saveForecasts(
                            context, fresh);

                    SharedPreferences.Editor editor =
                            prefs.edit()
                                    .putString(
                                            "models",
                                            models.toString());

                    if (successful == 5) {

                        editor.putLong(
                                "models_updated",
                                System.currentTimeMillis());

                    } else {

                        editor.putLong(
                                "models_updated",
                                modelsUpdated);

                        forecastError = true;
                    }

                    editor.apply();

                } catch (Exception e) {

                    forecastError = true;
                }
            }

            if (isStopped()) {
                return Result.retry();
            }

            // Получение фактических наблюдений.

            try {

                if (Place.isKherson(context)) WeatherObservations.fetch(context);

            } catch (Exception ignored) {
            }

            if (isStopped()) {
                return Result.retry();
            }

            // Пересчёт рейтинга и выбор источника.

            try {

                String best =
                        WeatherAccuracy.bestModel(context);

                String selected =
                        WeatherAccuracy.selectedModel(context);

                double correction =
                        WeatherAccuracy.correction(
                                context, selected);

                prefs.edit()
                        .putString("best_model", best)
                        .putString("active_model", selected)
                        .putFloat(
                                "temperature_correction",
                                (float) correction)
                        .putLong(
                                "accuracy_updated",
                                System.currentTimeMillis())
                        .apply();

            } catch (Exception ignored) {
            }

            // Обновление основного прогноза.

            if (manual
                    || forceCurrent || now - updated >= MainActivity.INTERVAL) {

                try {

                    JSONObject data =
                            MainActivity.fetch(context);

                    MainActivity.save(context, data, manual);

                } catch (Exception e) {

                    forecastError = true;
                }
            }

            // Обновление виджета.

            try {

                WeatherWidget.updateAll(context);

            } catch (Exception ignored) {
            }

            // Повтор при сетевых ошибках.

            if (forecastError) {

                if (getRunAttemptCount() >= 5) {

                    return Result.failure();
                }

                return Result.retry();
            }

            return Result.success();
        }
    }

    private static boolean usable(JSONObject model) {

        if (model == null
                || model.optBoolean("error")
                || model.optBoolean("disabled")) {

            return false;
        }

        JSONObject data =
                model.optJSONObject("data");

        if (data == null) {
            return false;
        }

        JSONObject hourly =
                data.optJSONObject("hourly");

        if (hourly == null) {
            return false;
        }

        JSONArray temperatures =
                hourly.optJSONArray("temperature_2m");

        if (temperatures == null) {
            return false;
        }

        for (int i = 0;
             i < temperatures.length(); i++) {

            double value = temperatures.optDouble(
                    i, Double.NaN);

            if (WeatherObservations
                    .validTemperature(value)) {

                return true;
            }
        }

        return false;
    }

    private static JSONObject findModel(
            JSONArray models, String name) {

        for (int i = 0;
             i < models.length(); i++) {

            JSONObject model =
                    models.optJSONObject(i);

            if (model != null
                    && name.equals(
                            model.optString("name"))) {

                return model;
            }
        }

        return null;
    }

    private static Constraints constraints() {

        return new Constraints.Builder()

                .setRequiredNetworkType(
                        NetworkType.CONNECTED)

                .build();
    }

    public static void schedule(Context context) {

        PeriodicWorkRequest request =
                new PeriodicWorkRequest.Builder(
                        WeatherWorker.class,
                        30,
                        TimeUnit.MINUTES)

                        .setConstraints(constraints())

                        .setBackoffCriteria(
                                BackoffPolicy.EXPONENTIAL,
                                30,
                                TimeUnit.SECONDS)

                        .addTag("weather_auto")

                        .build();

        WorkManager.getInstance(context)

                .enqueueUniquePeriodicWork(
                        PERIODIC,
                        ExistingPeriodicWorkPolicy.UPDATE,
                        request);
    }

    public static void refreshNow(Context context) {
        enqueueRefresh(context, true);
    }

    public static void refreshCurrent(Context context) {
        enqueueRefresh(context, false);
    }

    private static void enqueueRefresh(Context context, boolean manual) {

        Data input = new Data.Builder()

                .putBoolean("manual", manual)
                .putBoolean("force_current", true)

                .build();

        OneTimeWorkRequest request =
                new OneTimeWorkRequest.Builder(
                        WeatherWorker.class)

                        .setInputData(input)

                        .setConstraints(constraints())

                        .setBackoffCriteria(
                                BackoffPolicy.EXPONENTIAL,
                                30,
                                TimeUnit.SECONDS)

                        .addTag("weather_manual")

                        .build();

        WorkManager.getInstance(context)

                .enqueueUniqueWork(
                        MANUAL,
                        ExistingWorkPolicy.REPLACE,
                        request);
    }
}
