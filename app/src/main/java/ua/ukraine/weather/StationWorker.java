package ua.ukraine.weather;

import android.content.Context;
import androidx.work.*;

/** Observation collection is independent of the forecast refresh and never blocks city changes. */
public final class StationWorker extends Worker {
    public StationWorker(Context c, WorkerParameters p) { super(c,p); }

    @Override public Result doWork() {
        Context c=getApplicationContext();
        try {
            String scope=Place.scope(c,"station_observations");
            int count=StationObservations.fetch(c);
            synchronized (WeatherWorker.LOCK) {
                if(scope.equals(Place.scope(c,"station_observations"))) {
                    MainActivity.cache(c).edit().putLong("station_checked",System.currentTimeMillis()).apply();
                    if(count>0)WeatherWorker.refreshCurrent(c);
                }
            }
        } catch(Exception ignored) {}
        return Result.success();
    }

    static void enqueue(Context c) {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(StationWorker.class)
            .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build();
        WorkManager.getInstance(c).enqueueUniqueWork(
            "meteostat_"+Place.scope(c,"station_observations"),ExistingWorkPolicy.KEEP,request);
    }
}
