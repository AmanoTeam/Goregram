package org.telegram.messenger;

import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.core.util.Consumer;

import java.util.HashMap;
import java.util.List;

/**
 * [TF][KILL] location through the platform's LocationManager instead of Google's fused provider.
 */
@SuppressLint("MissingPermission")
public class AndroidLocationProvider implements ILocationServiceProvider {

    private LocationManager locationManager;
    private final HashMap<ILocationListener, LocationListener> listeners = new HashMap<>();

    @Override
    public void init(Context context) {
        locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
    }

    @Override
    public ILocationRequest onCreateLocationRequest() {
        return new AndroidLocationRequest();
    }

    @Override
    public IMapApiClient onCreateLocationServicesAPI(Context context, IAPIConnectionCallbacks connectionCallbacks, IAPIOnConnectionFailedListener failedListener) {
        return new IMapApiClient() {
            @Override
            public void connect() {
                AndroidUtilities.runOnUIThread(() -> connectionCallbacks.onConnected(null));
            }

            @Override
            public void disconnect() {
            }
        };
    }

    @Override
    public boolean checkServices() {
        return locationManager != null;
    }

    @Override
    public void getLastLocation(Consumer<Location> callback) {
        Location best = null;
        if (locationManager != null) {
            try {
                List<String> providers = locationManager.getProviders(true);
                for (int i = providers.size() - 1; i >= 0; i--) {
                    Location l = locationManager.getLastKnownLocation(providers.get(i));
                    if (l != null && (best == null || l.getTime() > best.getTime())) {
                        best = l;
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        callback.accept(best);
    }

    @Override
    public synchronized void requestLocationUpdates(ILocationRequest request, ILocationListener locationListener) {
        if (locationManager == null) {
            return;
        }
        removeLocationUpdates(locationListener);
        final AndroidLocationRequest r = (AndroidLocationRequest) request;
        final LocationListener listener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                locationListener.onLocationChanged(location);
            }

            @Override
            public void onStatusChanged(String provider, int status, Bundle extras) {
            }

            @Override
            public void onProviderEnabled(@NonNull String provider) {
            }

            @Override
            public void onProviderDisabled(@NonNull String provider) {
            }
        };
        listeners.put(locationListener, listener);
        final long interval = Math.max(0, r.interval);
        try {
            if (r.priority == PRIORITY_HIGH_ACCURACY && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, interval, 0, listener, Looper.getMainLooper());
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        try {
            if (r.priority != PRIORITY_NO_POWER && locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, interval, 0, listener, Looper.getMainLooper());
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        try {
            locationManager.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, interval, 0, listener, Looper.getMainLooper());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    @Override
    public synchronized void removeLocationUpdates(ILocationListener locationListener) {
        final LocationListener listener = listeners.remove(locationListener);
        if (listener != null && locationManager != null) {
            try {
                locationManager.removeUpdates(listener);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    @Override
    public void checkLocationSettings(ILocationRequest request, Consumer<Integer> callback) {
        boolean enabled = false;
        if (locationManager != null) {
            try {
                enabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) || locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        callback.accept(enabled ? STATUS_SUCCESS : STATUS_SETTINGS_CHANGE_UNAVAILABLE);
    }

    public static final class AndroidLocationRequest implements ILocationRequest {
        int priority = PRIORITY_BALANCED_POWER_ACCURACY;
        long interval = 1000;
        long fastestInterval = 0;

        @Override
        public void setPriority(int priority) {
            this.priority = priority;
        }

        @Override
        public void setInterval(long interval) {
            this.interval = interval;
        }

        @Override
        public void setFastestInterval(long interval) {
            this.fastestInterval = interval;
        }
    }
}
