
package ua.ukraine.weather;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class WeatherCharts extends View {

    private static final String[] KEYS = {
            "actual",
            "ECMWF",
            "ICON",
            "GFS",
            "GEM",
            "UKMO",
            "OpenWeather"
    };

    private static final String[] LABELS = {
            "Факт",
            "ECMWF",
            "ICON",
            "GFS",
            "GEM",
            "UKMO",
            "OpenWeather"
    };

    private static final int[] COLORS = {
            Color.WHITE,
            0xFF75E0A5,
            0xFF82CAFF,
            0xFFFF7777,
            0xFFFFB65C,
            0xFFBA9CFF,
            0xFFFFE066
    };

    private final Paint paint =
            new Paint(Paint.ANTI_ALIAS_FLAG);

    private final boolean[] visible = {
            true, true, true, true,
            true, true, true
    };

    private JSONArray data = new JSONArray();

    public WeatherCharts(Context context) {
        super(context);
        reload();
    }

    public void reload() {
        data = WeatherAccuracy.chartData(getContext());
        invalidate();
    }

    public void setSeriesVisible(int index, boolean enabled) {

        if (index >= 0 && index < visible.length) {
            visible[index] = enabled;
            invalidate();
        }
    }

    private float dp(float value) {
        return value * getResources()
                .getDisplayMetrics().density;
    }

    private static int dp(Context context, float value) {
        return Math.round(value * context.getResources()
                .getDisplayMetrics().density);
    }

    private static boolean valid(double value) {
        return !Double.isNaN(value)
                && !Double.isInfinite(value);
    }

    private static String number(double value) {

        if (!valid(value)) {
            return "—";
        }

        return String.format(Locale.US, "%.1f", value);
    }

    private static String signed(double value) {

        if (!valid(value)) {
            return "—";
        }

        return String.format(Locale.US, "%+.1f", value);
    }

    private String date(long time) {

        SimpleDateFormat format =
                new SimpleDateFormat("dd.MM HH:mm", Locale.US);

        format.setTimeZone(
                TimeZone.getTimeZone("Europe/Kyiv"));

        return format.format(new Date(time));
    }

    private void empty(Canvas canvas, String message) {

        paint.setColor(0xFFAABED0);
        paint.setTextSize(dp(13));
        paint.setTextAlign(Paint.Align.CENTER);

        canvas.drawText(
                message,
                getWidth() / 2f,
                getHeight() / 2f,
                paint);

        paint.setTextAlign(Paint.Align.LEFT);
    }

    @Override
    protected void onDraw(Canvas canvas) {

        super.onDraw(canvas);

        if (data.length() == 0) {
            empty(canvas, "Пока нет измерений");
            return;
        }

        float left = dp(43);
        float right = getWidth() - dp(14);
        float top = dp(18);
        float bottom = getHeight() - dp(42);

        if (right <= left || bottom <= top) {
            return;
        }

        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;

        long first = Long.MAX_VALUE;
        long last = Long.MIN_VALUE;

        for (int i = 0; i < data.length(); i++) {

            JSONObject row = data.optJSONObject(i);

            if (row == null) {
                continue;
            }

            long time = row.optLong("time", 0);

            if (time <= 0) {
                continue;
            }

            first = Math.min(first, time);
            last = Math.max(last, time);

            for (int s = 0; s < KEYS.length; s++) {

                if (!visible[s]) {
                    continue;
                }

                double value = row.optDouble(
                        KEYS[s], Double.NaN);

                if (!valid(value)) {
                    continue;
                }

                min = Math.min(min, value);
                max = Math.max(max, value);
            }
        }

        if (!valid(min) || !valid(max)
                || first == Long.MAX_VALUE) {

            empty(canvas, "Нет данных выбранных источников");
            return;
        }

        if (max - min < 2.0) {
            min -= 1.0;
            max += 1.0;
        }

        min = Math.floor(min - 0.5);
        max = Math.ceil(max + 0.5);

        long start = first;
        long end = last;

        if (end <= start) {
            start -= 1800000L;
            end += 1800000L;
        }

        float width = right - left;
        float height = bottom - top;

        paint.setStrokeWidth(dp(1));
        paint.setTextSize(dp(10));

        for (int i = 0; i <= 5; i++) {

            float y = top + height * i / 5f;

            double value =
                    max - (max - min) * i / 5.0;

            paint.setColor(0xFF344656);

            canvas.drawLine(left, y, right, y, paint);

            paint.setColor(0xFFAABED0);
            paint.setTextAlign(Paint.Align.RIGHT);

            canvas.drawText(
                    number(value) + "°",
                    left - dp(5),
                    y + dp(4),
                    paint);
        }

        paint.setTextAlign(Paint.Align.LEFT);

        if (min < 0 && max > 0) {

            float zero = bottom -
                    (float) ((0 - min) / (max - min)) * height;

            paint.setColor(0xFF61788B);
            paint.setStrokeWidth(dp(1.5f));

            canvas.drawLine(
                    left, zero, right, zero, paint);
        }

        for (int i = 0; i <= 2; i++) {

            long time = start +
                    (end - start) * i / 2;

            float x = left + width * i / 2f;

            paint.setColor(0xFFAABED0);
            paint.setTextSize(dp(9));

            if (i == 0) {
                paint.setTextAlign(Paint.Align.LEFT);
            } else if (i == 2) {
                paint.setTextAlign(Paint.Align.RIGHT);
            } else {
                paint.setTextAlign(Paint.Align.CENTER);
            }

            canvas.drawText(
                    date(time),
                    x,
                    bottom + dp(18),
                    paint);
        }

        paint.setTextAlign(Paint.Align.LEFT);

        // Прогнозы рисуются первыми.
        for (int s = 1; s < KEYS.length; s++) {

            if (visible[s]) {

                drawSeries(
                        canvas, s,
                        left, bottom, width, height,
                        start, end, min, max);
            }
        }

        // Фактические измерения поверх прогнозов.
        if (visible[0]) {

            drawSeries(
                    canvas, 0,
                    left, bottom, width, height,
                    start, end, min, max);
        }
    }

    private void drawSeries(
            Canvas canvas,
            int series,
            float left,
            float bottom,
            float width,
            float height,
            long first,
            long last,
            double min,
            double max) {

        paint.setColor(COLORS[series]);

        paint.setStrokeWidth(
                dp(series == 0 ? 2.8f : 1.8f));

        paint.setStrokeCap(Paint.Cap.ROUND);

        boolean previous = false;

        float previousX = 0;
        float previousY = 0;

        long previousTime = 0;

        for (int i = 0; i < data.length(); i++) {

            JSONObject row = data.optJSONObject(i);

            if (row == null) {
                continue;
            }

            double value = row.optDouble(
                    KEYS[series], Double.NaN);

            long time = row.optLong("time", 0);

            if (!valid(value) || time <= 0) {
                continue;
            }

            float x = left +
                    (float) ((double) (time - first)
                            / (last - first)) * width;

            float y = bottom -
                    (float) ((value - min)
                            / (max - min)) * height;

            if (previous
                    && time - previousTime
                    <= 6 * WeatherAccuracy.HOUR) {

                canvas.drawLine(
                        previousX, previousY,
                        x, y, paint);
            }

            canvas.drawCircle(
                    x, y,
                    dp(series == 0 ? 3.0f : 2.2f),
                    paint);

            previousX = x;
            previousY = y;
            previousTime = time;

            previous = true;
        }
    }

    private static TextView text(
            Context context,
            LinearLayout parent,
            String value,
            int size,
            int color,
            boolean bold) {

        TextView view = new TextView(context);

        view.setText(UiLanguage.tr(context,value));
        view.setTextSize(size);
        view.setTextColor(color);

        if (bold) {
            view.setTypeface(
                    null,
                    android.graphics.Typeface.BOLD);
        }

        view.setPadding(
                0, dp(context, 4),
                0, dp(context, 4));

        parent.addView(view);

        return view;
    }

    public static void addTo(
            Context context, LinearLayout parent) {

        text(
                context, parent,
                "Прогноз и фактическая температура",
                16, Color.WHITE, true);

        text(
                context, parent,
                "Последние 10 суток · прогноз за 24–27 часов",
                12, 0xFFAABED0, false);

        WeatherCharts chart = new WeatherCharts(context);

        parent.addView(
                chart,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(context, 270)));

        LinearLayout row = null;

        for (int i = 0; i < LABELS.length; i++) {

            if (i % 2 == 0) {

                row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);

                parent.addView(row);
            }

            final int index = i;

            CheckBox check = new CheckBox(context);

            check.setText(UiLanguage.tr(context,LABELS[i]));
            check.setTextSize(12);
            check.setTextColor(COLORS[i]);

            check.setButtonTintList(
                    android.content.res.ColorStateList.valueOf(
                            COLORS[i]));

            boolean available =
                    i != 6 || OpenWeather.isEnabled(context);

            check.setChecked(available);
            check.setEnabled(available);

            chart.setSeriesVisible(i, available);

            check.setOnCheckedChangeListener(
                    (button, checked) ->
                            chart.setSeriesVisible(index, checked));

            row.addView(
                    check,
                    new LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1));
        }

        text(
                context, parent,
                "Белая линия — измеренная температура. "
                        + "Цветные линии — сохранённые прогнозы.",
                12, 0xFFAABED0, false);
    }

    private static int modelColor(String name) {

        for (int i = 0; i < KEYS.length; i++) {

            if (KEYS[i].equals(name)) {
                return COLORS[i];
            }
        }

        return Color.WHITE;
    }

    public static void addRanking(
            Context context, LinearLayout parent) {

        ArrayList<WeatherAccuracy.Score> scores =
                WeatherAccuracy.ranking(context);

        String best = WeatherAccuracy.bestModel(context);

        text(
                context, parent,
                "Рейтинг точности за 10 суток",
                17, Color.WHITE, true);

        text(context, parent, "Источник измерений: " + WeatherAccuracy.sourceLabel(context),
                13, 0xFFAABED0, false);
        if (WeatherAccuracy.usesStation(context)) {
            text(context, parent, "Поправка температуры по удалённой станции не применяется.",
                    12, 0xFFAABED0, false);
        }

        if ("auto".equals(best)) {

            text(
                    context, parent,
                    "Накапливаем статистику",
                    14, 0xFFFFB65C, true);

        } else {

            text(
                    context, parent,
                    "Лучшая модель: " + best,
                    15, 0xFF75E0A5, true);
        }

        text(
                context, parent,
                "Чем меньше средняя ошибка, тем точнее прогноз.",
                12, 0xFFAABED0, false);

        double maxError = 1.0;

        for (WeatherAccuracy.Score score : scores) {

            if (valid(score.mae)) {
                maxError = Math.max(maxError, score.mae);
            }
        }

        int position = 0;

        for (WeatherAccuracy.Score score : scores) {

            LinearLayout item = new LinearLayout(context);

            item.setOrientation(LinearLayout.VERTICAL);

            item.setPadding(
                    dp(context, 12),
                    dp(context, 9),
                    dp(context, 12),
                    dp(context, 9));

            android.graphics.drawable.GradientDrawable background =
                    new android.graphics.drawable.GradientDrawable();

            background.setColor(0xFF1C2B3A);
            background.setCornerRadius(dp(context, 12));

            item.setBackground(background);

            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);

            params.bottomMargin = dp(context, 8);

            parent.addView(item, params);

            String prefix = "";

            if (score.reliable) {

                position++;

                if (position == 1) {
                    prefix = "🥇 ";
                } else if (position == 2) {
                    prefix = "🥈 ";
                } else if (position == 3) {
                    prefix = "🥉 ";
                } else {
                    prefix = position + ". ";
                }
            }

            text(
                    context, item,
                    prefix + score.name,
                    16, modelColor(score.name), true);

            if (score.count == 0) {

                text(
                        context, item,
                        "Ожидаем сопоставимые измерения",
                        12, 0xFFAABED0, false);

                continue;
            }

            text(
                    context, item,
                    "Средняя ошибка: "
                            + number(score.mae) + "°C",
                    15, Color.WHITE, true);

            LinearLayout bar = new LinearLayout(context);

            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setBackgroundColor(0xFF344656);

            item.addView(
                    bar,
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(context, 7)));

            float fraction = (float) Math.min(
                    1.0, score.mae / maxError);

            fraction = Math.max(0.015f, fraction);

            View fill = new View(context);

            fill.setBackgroundColor(modelColor(score.name));

            bar.addView(
                    fill,
                    new LinearLayout.LayoutParams(
                            0, dp(context, 7), fraction));

            if (fraction < 1f) {

                View rest = new View(context);

                bar.addView(
                        rest,
                        new LinearLayout.LayoutParams(
                                0,
                                dp(context, 7),
                                1f - fraction));
            }

            text(
                    context, item,
                    "RMSE: " + number(score.rmse) + "°C"
                            + "  |  Смещение: "
                            + signed(score.bias) + "°C",
                    12, 0xFFAABED0, false);

            text(
                    context, item,
                    "Измерений: " + score.count
                            + "  |  Дней: " + score.days,
                    12, 0xFFAABED0, false);

            if (score.reliable && !WeatherAccuracy.usesStation(context)) {

                double correction = Math.max(
                        -5.0,
                        Math.min(5.0, -score.bias));

                text(
                        context, item,
                        "Расчётная поправка: "
                                + signed(correction) + "°C",
                        13, 0xFF75E0A5, true);

            } else if (!score.reliable) {

                text(
                        context, item,
                        "Предварительная оценка",
                        12, 0xFFFFB65C, false);
            }
        }

        if (!OpenWeather.isEnabled(context)) {

            text(
                    context, parent,
                    "OpenWeather отключён или API-ключ не указан.",
                    12, 0xFFAABED0, false);
        }

        text(
                context, parent,
                "Для автоматического выбора необходимо "
                        + "не менее 24 сопоставимых измерений "
                        + "за три разных дня.",
                12, 0xFFAABED0, false);
    }
}
