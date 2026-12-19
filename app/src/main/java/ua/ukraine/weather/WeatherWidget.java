
package ua.ukraine.weather;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.util.Locale;

public class WeatherWidget extends AppWidgetProvider {

    private static final String ACTION_REFRESH =
        "ua.ukraine.weather.WIDGET_REFRESH";

    private static final long STALE_TIME =
        6 * 3600000L;

    @Override
    public void onEnabled(Context context) {

        super.onEnabled(context);

        WeatherWorker.schedule(context);

        WeatherWorker.refreshNow(context);
    }

    @Override
    public void onUpdate(
        Context context,
        AppWidgetManager manager,
        int[] widgetIds) {

        WeatherWorker.schedule(context);

        for (int id : widgetIds) {

            updateWidget(context, manager, id);
        }

        SharedPreferences prefs =
            MainActivity.cache(context);

        if (System.currentTimeMillis()
            - prefs.getLong("updated", 0)
            >= MainActivity.INTERVAL) {

            WeatherWorker.refreshCurrent(context);
        }
    }

    @Override
    public void onReceive(
        Context context, Intent intent) {

        super.onReceive(context, intent);

        if (ACTION_REFRESH.equals(intent.getAction())) {

            AppWidgetManager manager =
                AppWidgetManager.getInstance(context);

            int[] ids = manager.getAppWidgetIds(
                new ComponentName(
                    context, WeatherWidget.class));

            for (int id : ids) {

                RemoteViews views = new RemoteViews(
                    context.getPackageName(),
                    R.layout.weather_widget);

                views.setTextViewText(
                    R.id.widget_updated,UiLanguage.tr(context, 
                    "Обновление..."));

                manager.partiallyUpdateAppWidget(
                    id, views);
            }

            WeatherWorker.refreshNow(context);
        }
    }

    public static void updateAll(Context context) {

        AppWidgetManager manager =
            AppWidgetManager.getInstance(context);

        ComponentName component =
            new ComponentName(
                context, WeatherWidget.class);

        int[] ids =
            manager.getAppWidgetIds(component);

        for (int id : ids) {

            updateWidget(context, manager, id);
        }
    }

    private static void updateWidget(
        Context context,
        AppWidgetManager manager,
        int widgetId) {

        SharedPreferences prefs =
            MainActivity.cache(context);

        RemoteViews views = new RemoteViews(
            context.getPackageName(),
            R.layout.weather_widget);

        views.setTextViewText(R.id.widget_city, Place.name(context).split(" · ", 2)[0]);

        int opacity = prefs.getInt(
            "widget_opacity", 90);

        opacity = Math.max(
            0, Math.min(100, opacity));

        int alpha = Math.round(
            opacity * 255f / 100f);

        int background = Color.argb(
            alpha, 16, 25, 35);

        views.setInt(
            R.id.widget_root,
            "setBackgroundColor",
            background);

        Intent open = new Intent(
            context, MainActivity.class);

        open.setFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK
            | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        PendingIntent openPending =
            PendingIntent.getActivity(
                context,
                widgetId,
                open,
                PendingIntent.FLAG_UPDATE_CURRENT
                | PendingIntent.FLAG_IMMUTABLE);

        views.setOnClickPendingIntent(
            R.id.widget_root, openPending);

        Intent refresh = new Intent(
            context, WeatherWidget.class);

        refresh.setAction(ACTION_REFRESH);

        PendingIntent refreshPending =
            PendingIntent.getBroadcast(
                context,
                widgetId,
                refresh,
                PendingIntent.FLAG_UPDATE_CURRENT
                | PendingIntent.FLAG_IMMUTABLE);

        views.setOnClickPendingIntent(
            R.id.widget_refresh, refreshPending);

        String raw =
            prefs.getString("data", "");

        if (raw.isEmpty()) {

            views.setTextViewText(
                R.id.widget_temp,UiLanguage.tr(context,  "—°"));

            views.setTextViewText(
                R.id.widget_feels,UiLanguage.tr(context, 
                "Ожидание прогноза"));

            views.setTextViewText(
                R.id.widget_wind,UiLanguage.tr(context,  "Ветер —"));

            views.setViewVisibility(R.id.widget_pressure, prefs.getBoolean("widget_show_pressure", true) ? android.view.View.VISIBLE : android.view.View.GONE);
            views.setTextViewText(
                R.id.widget_pressure,UiLanguage.tr(context,  "Давление —"));

            views.setTextViewText(
                R.id.widget_updated,UiLanguage.tr(context, 
                "Нажмите ↻"));

            manager.updateAppWidget(
                widgetId, views);

            return;
        }

        try {

            JSONObject data =
                new JSONObject(raw);

            JSONObject current =
                data.getJSONObject("current");

            String source = prefs.getString(
                "display_source",
                "Open-Meteo Auto");

            double temperature =
                current.optDouble(
                    "temperature_2m");

            double feels =
                current.optDouble(
                    "apparent_temperature");

            double wind =
                current.optDouble(
                    "wind_speed_10m");

            double direction =
                current.optDouble(
                    "wind_direction_10m");

            double pressure =
                current.optDouble(
                    "surface_pressure");

            double correction =
                data.optDouble(
                    "applied_correction", 0);

            int code =
                current.optInt(
                    "weather_code", -1);

            boolean day =
                current.optInt("is_day", 1) == 1;

            String weatherIcon =
                MainActivity.icon(code, day);

            views.setTextViewText(
                R.id.widget_temp,UiLanguage.tr(context, 

                weatherIcon + " "
                + MainActivity.temp(temperature)));

            views.setTextColor(
                R.id.widget_temp,
                Color.WHITE);

            if (prefs.getBoolean("widget_show_fact", true) && WeatherObservations.isFresh(context)) {

                double actual =
                    WeatherObservations
                        .latestTemperature(context);

                views.setTextViewText(
                    R.id.widget_feels,UiLanguage.tr(context, 

                    "Факт: "
                    + MainActivity.precise(actual)));

                views.setTextColor(
                    R.id.widget_feels,
                    0xff75e0a5);

            } else {

                views.setTextViewText(
                    R.id.widget_feels,UiLanguage.tr(context, 

                    "Ощущается: "
                    + MainActivity.temp(feels)));

                views.setTextColor(
                    R.id.widget_feels,
                    0xffaabed0);
            }

            views.setTextViewText(
                R.id.widget_wind,UiLanguage.tr(context, 

                "Ветер: "
                + MainActivity.dir(direction)
                + " "
                + MainActivity.num(wind)
                + " м/с"));

            String pressureText;

            if (Double.isFinite(pressure)) {

                pressureText =
                    "Давление: "
                    + MainActivity.integer(pressure)
                    + " гПа";

            } else {

                double seaPressure =
                    current.optDouble("pressure_msl");

                if (Double.isFinite(seaPressure)) {

                    pressureText =
                        "Ур. моря: "
                        + MainActivity.integer(
                            seaPressure)
                        + " гПа";

                } else {

                    pressureText = "Давление: —";
                }
            }

            views.setViewVisibility(R.id.widget_pressure, prefs.getBoolean("widget_show_pressure", true) ? android.view.View.VISIBLE : android.view.View.GONE);
            views.setTextViewText(
                R.id.widget_pressure,UiLanguage.tr(context, 
                pressureText));

            long updated =
                prefs.getLong("updated", 0);

            boolean stale =
                updated <= 0
                || System.currentTimeMillis()
                    - updated > STALE_TIME;

            String correctionText = "";

            if (Double.isFinite(correction)
                && Math.abs(correction) > 0.001) {

                correctionText = String.format(
                    Locale.ROOT,
                    " (%+.1f°)",
                    correction);
            }

            String updateText =
                source + correctionText;

            if (updated > 0) {

                updateText +=
                    " · "
                    + MainActivity.date(
                        updated, "HH:mm");
            }

            if (stale) {

                updateText = "⚠ " + updateText;
            }

            views.setTextViewText(
                R.id.widget_updated,UiLanguage.tr(context, 
                updateText));

            views.setTextColor(
                R.id.widget_updated,

                stale
                    ? 0xffffb454
                    : 0xffaabed0);

        } catch (Exception e) {

            views.setTextViewText(
                R.id.widget_temp,UiLanguage.tr(context,  "—°"));

            views.setTextViewText(
                R.id.widget_feels,UiLanguage.tr(context, 
                "Нет данных"));

            views.setTextViewText(
                R.id.widget_wind,UiLanguage.tr(context,  "Ветер —"));

            views.setViewVisibility(R.id.widget_pressure, prefs.getBoolean("widget_show_pressure", true) ? android.view.View.VISIBLE : android.view.View.GONE);
            views.setTextViewText(
                R.id.widget_pressure,UiLanguage.tr(context,  "Давление —"));

            views.setTextViewText(
                R.id.widget_updated,UiLanguage.tr(context, 
                "Ошибка обновления"));
        }

        manager.updateAppWidget(
            widgetId, views);
    }
}
