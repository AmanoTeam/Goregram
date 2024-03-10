package org.telegram.messenger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;

import org.osmdroid.api.IGeoPoint;
import org.osmdroid.events.MapListener;
import org.osmdroid.events.ScrollEvent;
import org.osmdroid.events.ZoomEvent;
import org.osmdroid.tileprovider.tilesource.ITileSource;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.tileprovider.tilesource.XYTileSource;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.CopyrightOverlay;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polygon;
import org.osmdroid.views.overlay.TilesOverlay;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;

import java.util.ArrayList;
import java.util.List;

/**
 * [TF][MAPS] OpenStreetMap implementation of upstream's maps abstraction, so that the location
 * screens stay as upstream wrote them and only the backend differs.
 *
 * Map types: "normal" is OSM Mapnik, "satellite" is Wikimedia's OSM rendering and "hybrid" is
 * CARTO Dark (the location screens label them accordingly).
 */
public class OSMDroidMapsProvider implements IMapsProvider {

    private static final double MAX_ZOOM = 20.0;
    private static final double MIN_ZOOM = 2.0;

    private static ITileSource wikimediaSource;
    private static ITileSource cartoDarkSource;

    static ITileSource tileSourceFor(int mapType) {
        switch (mapType) {
            case MAP_TYPE_SATELLITE:
                if (wikimediaSource == null) {
                    wikimediaSource = new XYTileSource("Wikimedia", 0, 19, 256, ".png",
                            new String[]{"https://maps.wikimedia.org/osm-intl/"},
                            "© OpenStreetMap contributors");
                }
                return wikimediaSource;
            case MAP_TYPE_HYBRID:
                if (cartoDarkSource == null) {
                    cartoDarkSource = new XYTileSource("Carto Dark", 0, 20, 256, ".png",
                            new String[]{
                                    "https://cartodb-basemaps-a.global.ssl.fastly.net/dark_all/",
                                    "https://cartodb-basemaps-b.global.ssl.fastly.net/dark_all/",
                                    "https://cartodb-basemaps-c.global.ssl.fastly.net/dark_all/",
                                    "https://cartodb-basemaps-d.global.ssl.fastly.net/dark_all/"},
                            "© OpenStreetMap contributors, © CARTO");
                }
                return cartoDarkSource;
            case MAP_TYPE_NORMAL:
            default:
                return TileSourceFactory.MAPNIK;
        }
    }

    static GeoPoint toGeo(LatLng latLng) {
        return new GeoPoint(latLng.latitude, latLng.longitude);
    }

    static LatLng fromGeo(IGeoPoint p) {
        return new LatLng(p.getLatitude(), p.getLongitude());
    }

    @Override
    public void initializeMaps(Context context) {
        // configured once in ApplicationLoader (user agent, cache path)
    }

    @Override
    public IMapView onCreateMapView(Context context) {
        return new OSMMapView(context);
    }

    @Override
    public IMarkerOptions onCreateMarkerOptions() {
        return new OSMMarkerOptions();
    }

    @Override
    public ICircleOptions onCreateCircleOptions() {
        return new OSMCircleOptions();
    }

    @Override
    public ILatLngBoundsBuilder onCreateLatLngBoundsBuilder() {
        return new OSMLatLngBoundsBuilder();
    }

    @Override
    public ICameraUpdate newCameraUpdateLatLng(LatLng latLng) {
        return new OSMCameraUpdate(toGeo(latLng), null, null, 0);
    }

    @Override
    public ICameraUpdate newCameraUpdateLatLngZoom(LatLng latLng, float zoom) {
        return new OSMCameraUpdate(toGeo(latLng), (double) zoom, null, 0);
    }

    @Override
    public ICameraUpdate newCameraUpdateLatLngBounds(ILatLngBounds bounds, int padding) {
        return new OSMCameraUpdate(null, null, ((OSMLatLngBounds) bounds).box, padding);
    }

    @Override
    public IMapStyleOptions loadRawResourceStyle(Context context, int resId) {
        // upstream only loads its night style; OSM tiles get inverted instead
        return new OSMMapStyleOptions(true);
    }

    @Override
    public String getMapsAppPackageName() {
        return "";
    }

    @Override
    public int getInstallMapsString() {
        return R.string.InstallGoogleMaps;
    }

    public static final class OSMCameraUpdate implements ICameraUpdate {
        final GeoPoint center;
        final Double zoom;
        final BoundingBox bounds;
        final int padding;

        OSMCameraUpdate(GeoPoint center, Double zoom, BoundingBox bounds, int padding) {
            this.center = center;
            this.zoom = zoom;
            this.bounds = bounds;
            this.padding = padding;
        }
    }

    public static final class OSMMapStyleOptions implements IMapStyleOptions {
        final boolean night;

        OSMMapStyleOptions(boolean night) {
            this.night = night;
        }
    }

    public static final class OSMLatLngBounds implements ILatLngBounds {
        final BoundingBox box;

        OSMLatLngBounds(BoundingBox box) {
            this.box = box;
        }

        @Override
        public LatLng getCenter() {
            return fromGeo(box.getCenterWithDateLine());
        }
    }

    public static final class OSMLatLngBoundsBuilder implements ILatLngBoundsBuilder {
        private final ArrayList<GeoPoint> points = new ArrayList<>();

        @Override
        public ILatLngBoundsBuilder include(LatLng latLng) {
            points.add(toGeo(latLng));
            return this;
        }

        @Override
        public ILatLngBounds build() {
            return new OSMLatLngBounds(BoundingBox.fromGeoPointsSafe(points));
        }
    }

    public static final class OSMMarkerOptions implements IMarkerOptions {
        GeoPoint position;
        Bitmap iconBitmap;
        int iconRes;
        float anchorU = 0.5f, anchorV = 1f;
        String title, snippet;
        boolean flat;

        @Override
        public IMarkerOptions position(LatLng latLng) {
            position = toGeo(latLng);
            return this;
        }

        @Override
        public IMarkerOptions icon(Bitmap bitmap) {
            iconBitmap = bitmap;
            iconRes = 0;
            return this;
        }

        @Override
        public IMarkerOptions icon(int resId) {
            iconRes = resId;
            iconBitmap = null;
            return this;
        }

        @Override
        public IMarkerOptions anchor(float u, float v) {
            anchorU = u;
            anchorV = v;
            return this;
        }

        @Override
        public IMarkerOptions title(String title) {
            this.title = title;
            return this;
        }

        @Override
        public IMarkerOptions snippet(String snippet) {
            this.snippet = snippet;
            return this;
        }

        @Override
        public IMarkerOptions flat(boolean flat) {
            this.flat = flat;
            return this;
        }
    }

    public static final class OSMCircleOptions implements ICircleOptions {
        GeoPoint center;
        double radius;
        int strokeColor, fillColor;
        int strokeWidth = 2;
        List<PatternItem> pattern;

        @Override
        public ICircleOptions center(LatLng latLng) {
            center = toGeo(latLng);
            return this;
        }

        @Override
        public ICircleOptions radius(double radius) {
            this.radius = radius;
            return this;
        }

        @Override
        public ICircleOptions strokeColor(int color) {
            strokeColor = color;
            return this;
        }

        @Override
        public ICircleOptions fillColor(int color) {
            fillColor = color;
            return this;
        }

        @Override
        public ICircleOptions strokePattern(List<PatternItem> patternItems) {
            pattern = patternItems;
            return this;
        }

        @Override
        public ICircleOptions strokeWidth(int width) {
            strokeWidth = width;
            return this;
        }
    }

    public static final class OSMMapView implements IMapView {
        private final MapView mapView;
        private final OSMMap map;
        private ITouchInterceptor dispatchInterceptor;
        private ITouchInterceptor interceptInterceptor;
        private Runnable onLayoutListener;

        OSMMapView(Context context) {
            mapView = new MapView(context) {
                @Override
                public boolean dispatchTouchEvent(MotionEvent ev) {
                    map.onTouch(ev);
                    if (dispatchInterceptor != null) {
                        return dispatchInterceptor.onInterceptTouchEvent(ev, super::dispatchTouchEvent);
                    }
                    return super.dispatchTouchEvent(ev);
                }

                @Override
                public boolean onInterceptTouchEvent(MotionEvent ev) {
                    if (interceptInterceptor != null) {
                        return interceptInterceptor.onInterceptTouchEvent(ev, super::onInterceptTouchEvent);
                    }
                    return super.onInterceptTouchEvent(ev);
                }

                @Override
                protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                    super.onLayout(changed, left, top, right, bottom);
                    if (onLayoutListener != null) {
                        onLayoutListener.run();
                    }
                }
            };
            mapView.setTileSource(TileSourceFactory.MAPNIK);
            mapView.setMultiTouchControls(true);
            mapView.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
            mapView.setTilesScaledToDpi(true);
            mapView.setMaxZoomLevel(MAX_ZOOM);
            mapView.setMinZoomLevel(MIN_ZOOM);
            mapView.setVerticalMapRepetitionEnabled(false);
            mapView.getController().setZoom(MIN_ZOOM + 4);
            CopyrightOverlay copyright = new CopyrightOverlay(context);
            copyright.setAlignBottom(true);
            copyright.setAlignRight(false);
            mapView.getOverlays().add(copyright);
            map = new OSMMap(mapView);
        }

        @Override
        public View getView() {
            return mapView;
        }

        @Override
        public void getMapAsync(Consumer<IMap> callback) {
            AndroidUtilities.runOnUIThread(() -> callback.accept(map));
        }

        @Override
        public void onResume() {
            mapView.onResume();
            map.onResume();
        }

        @Override
        public void onPause() {
            mapView.onPause();
            map.onPause();
        }

        @Override
        public void onCreate(Bundle savedInstance) {
        }

        @Override
        public void onDestroy() {
            map.onPause();
            mapView.onDetach();
        }

        @Override
        public void onLowMemory() {
        }

        @Override
        public void setOnDispatchTouchEventInterceptor(ITouchInterceptor touchInterceptor) {
            dispatchInterceptor = touchInterceptor;
        }

        @Override
        public void setOnInterceptTouchEventInterceptor(ITouchInterceptor touchInterceptor) {
            interceptInterceptor = touchInterceptor;
        }

        @Override
        public void setOnLayoutListener(Runnable callback) {
            onLayoutListener = callback;
        }
    }

    public static final class OSMMap implements IMap {
        private static final long IDLE_DELAY = 200;
        private static final long DEFAULT_ANIMATION = 300;

        private final MapView mapView;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private int mapType = MAP_TYPE_NORMAL;
        private boolean night;

        private Runnable cameraIdleListener;
        private Runnable cameraMoveListener;
        private OnCameraMoveStartedListener cameraMoveStartedListener;
        private OnMarkerClickListener markerClickListener;
        private Consumer<Location> myLocationListener;
        private MyLocationNewOverlay myLocationOverlay;

        private boolean touching;
        private boolean moving;
        private int pendingMoveReason = OnCameraMoveStartedListener.REASON_GESTURE;
        private ICancelableCallback pendingAnimationCallback;

        private final Runnable idleRunnable = () -> {
            if (touching) {
                return;
            }
            moving = false;
            pendingMoveReason = OnCameraMoveStartedListener.REASON_GESTURE;
            ICancelableCallback cb = pendingAnimationCallback;
            pendingAnimationCallback = null;
            if (cb != null) {
                cb.onFinish();
            }
            if (cameraIdleListener != null) {
                cameraIdleListener.run();
            }
        };

        OSMMap(MapView mapView) {
            this.mapView = mapView;
            mapView.addMapListener(new MapListener() {
                @Override
                public boolean onScroll(ScrollEvent event) {
                    onCameraChanged();
                    return false;
                }

                @Override
                public boolean onZoom(ZoomEvent event) {
                    onCameraChanged();
                    return false;
                }
            });
        }

        private void onCameraChanged() {
            if (!moving) {
                moving = true;
                if (cameraMoveStartedListener != null) {
                    cameraMoveStartedListener.onCameraMoveStarted(touching ? OnCameraMoveStartedListener.REASON_GESTURE : pendingMoveReason);
                }
            }
            if (cameraMoveListener != null) {
                cameraMoveListener.run();
            }
            handler.removeCallbacks(idleRunnable);
            handler.postDelayed(idleRunnable, IDLE_DELAY);
        }

        void onTouch(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                touching = true;
                if (pendingAnimationCallback != null) {
                    ICancelableCallback cb = pendingAnimationCallback;
                    pendingAnimationCallback = null;
                    cb.onCancel();
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                touching = false;
                if (moving) {
                    handler.removeCallbacks(idleRunnable);
                    handler.postDelayed(idleRunnable, IDLE_DELAY);
                }
            }
        }

        void onResume() {
            if (myLocationOverlay != null) {
                myLocationOverlay.enableMyLocation();
            }
        }

        void onPause() {
            if (myLocationOverlay != null) {
                myLocationOverlay.disableMyLocation();
            }
            handler.removeCallbacks(idleRunnable);
        }

        private void applyTiles() {
            mapView.setTileSource(tileSourceFor(mapType));
            boolean invert = night && mapType != MAP_TYPE_HYBRID;
            mapView.getOverlayManager().getTilesOverlay().setColorFilter(invert ? TilesOverlay.INVERT_COLORS : null);
        }

        @Override
        public void setMapType(int mapType) {
            this.mapType = mapType;
            applyTiles();
        }

        @Override
        public void setMapStyle(IMapStyleOptions style) {
            night = style instanceof OSMMapStyleOptions && ((OSMMapStyleOptions) style).night;
            applyTiles();
        }

        private void runCamera(ICameraUpdate update, boolean animated, long duration, ICancelableCallback callback) {
            OSMCameraUpdate u = (OSMCameraUpdate) update;
            pendingMoveReason = OnCameraMoveStartedListener.REASON_DEVELOPER_ANIMATION;
            if (u.bounds != null) {
                zoomToBoundsSafe(u.bounds, animated, u.padding, callback);
                return;
            }
            if (animated) {
                if (pendingAnimationCallback != null && pendingAnimationCallback != callback) {
                    ICancelableCallback cb = pendingAnimationCallback;
                    pendingAnimationCallback = null;
                    cb.onCancel();
                }
                pendingAnimationCallback = callback;
                mapView.getController().animateTo(u.center, u.zoom, duration);
                // the camera may already be there, and no scroll event will come
                handler.removeCallbacks(idleRunnable);
                handler.postDelayed(idleRunnable, duration + IDLE_DELAY);
            } else {
                if (u.zoom != null) {
                    mapView.getController().setZoom(u.zoom);
                }
                if (u.center != null) {
                    mapView.getController().setCenter(u.center);
                }
                if (callback != null) {
                    callback.onFinish();
                }
            }
        }

        // osmdroid's zoomToBoundingBox() spins forever on a map without a size yet, or with a
        // border larger than the map; wait for the layout and clamp the border.
        private void zoomToBoundsSafe(BoundingBox bounds, boolean animated, int border, ICancelableCallback callback) {
            final int w = mapView.getWidth();
            final int h = mapView.getHeight();
            if (!mapView.isLayoutOccurred() || w <= 0 || h <= 0) {
                mapView.addOnFirstLayoutListener((v, left, top, right, bottom) -> zoomToBoundsSafe(bounds, animated, border, callback));
                return;
            }
            int clamped = Math.max(0, Math.min(border, (Math.min(w, h) - 1) / 2));
            try {
                if (bounds.getLatitudeSpan() < 1e-7 && bounds.getLongitudeSpanWithDateLine() < 1e-7) {
                    mapView.getController().setCenter(bounds.getCenterWithDateLine());
                } else {
                    mapView.zoomToBoundingBox(bounds, animated, clamped);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            if (callback != null) {
                callback.onFinish();
            }
        }

        @Override
        public void animateCamera(ICameraUpdate update) {
            runCamera(update, true, DEFAULT_ANIMATION, null);
        }

        @Override
        public void animateCamera(ICameraUpdate update, ICancelableCallback callback) {
            runCamera(update, true, DEFAULT_ANIMATION, callback);
        }

        @Override
        public void animateCamera(ICameraUpdate update, int duration, ICancelableCallback callback) {
            runCamera(update, true, duration, callback);
        }

        @Override
        public void moveCamera(ICameraUpdate update) {
            runCamera(update, false, 0, null);
        }

        @Override
        public float getMaxZoomLevel() {
            return (float) mapView.getMaxZoomLevel();
        }

        @Override
        public float getMinZoomLevel() {
            return (float) mapView.getMinZoomLevel();
        }

        @Override
        public void setMyLocationEnabled(boolean enabled) {
            if (enabled) {
                if (myLocationOverlay == null) {
                    GpsMyLocationProvider provider = new GpsMyLocationProvider(mapView.getContext());
                    provider.setLocationUpdateMinDistance(10);
                    provider.setLocationUpdateMinTime(5000);
                    provider.addLocationSource(LocationManager.NETWORK_PROVIDER);
                    myLocationOverlay = new MyLocationNewOverlay(provider, mapView) {
                        @Override
                        public void onLocationChanged(Location location, org.osmdroid.views.overlay.mylocation.IMyLocationProvider source) {
                            super.onLocationChanged(location, source);
                            if (location != null && myLocationListener != null) {
                                AndroidUtilities.runOnUIThread(() -> {
                                    if (myLocationListener != null) {
                                        myLocationListener.accept(location);
                                    }
                                });
                            }
                        }
                    };
                    myLocationOverlay.setDrawAccuracyEnabled(true);
                    mapView.getOverlays().add(myLocationOverlay);
                }
                try {
                    myLocationOverlay.enableMyLocation();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            } else if (myLocationOverlay != null) {
                myLocationOverlay.disableMyLocation();
                mapView.getOverlays().remove(myLocationOverlay);
                myLocationOverlay = null;
            }
            mapView.invalidate();
        }

        @Override
        public IUISettings getUiSettings() {
            return new IUISettings() {
                @Override
                public void setZoomControlsEnabled(boolean enabled) {
                    mapView.getZoomController().setVisibility(enabled ? CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT : CustomZoomButtonsController.Visibility.NEVER);
                }

                @Override
                public void setMyLocationButtonEnabled(boolean enabled) {
                }

                @Override
                public void setCompassEnabled(boolean enabled) {
                }
            };
        }

        @Override
        public void setOnCameraIdleListener(Runnable callback) {
            cameraIdleListener = callback;
        }

        @Override
        public void setOnCameraMoveStartedListener(OnCameraMoveStartedListener listener) {
            cameraMoveStartedListener = listener;
        }

        @Override
        public void setOnCameraMoveListener(Runnable callback) {
            cameraMoveListener = callback;
        }

        @Override
        public CameraPosition getCameraPosition() {
            return new CameraPosition(fromGeo(mapView.getMapCenter()), (float) mapView.getZoomLevelDouble());
        }

        @Override
        public void setOnMapLoadedCallback(Runnable callback) {
            if (callback == null) {
                return;
            }
            if (mapView.isLayoutOccurred()) {
                AndroidUtilities.runOnUIThread(callback);
            } else {
                mapView.addOnFirstLayoutListener((v, left, top, right, bottom) -> callback.run());
            }
        }

        @Override
        public IProjection getProjection() {
            return latLng -> mapView.getProjection().toPixels(toGeo(latLng), new Point());
        }

        @Override
        public void setPadding(int left, int top, int right, int bottom) {
            // Google Maps shifts the visible center by half the padding difference
            mapView.setMapCenterOffset((left - right) / 2, (top - bottom) / 2);
        }

        @Override
        public IMarker addMarker(IMarkerOptions markerOptions) {
            OSMMarkerOptions o = (OSMMarkerOptions) markerOptions;
            Marker marker = new Marker(mapView);
            marker.setInfoWindow((org.osmdroid.views.overlay.infowindow.MarkerInfoWindow) null);
            if (o.position != null) {
                marker.setPosition(o.position);
            }
            marker.setAnchor(o.anchorU, o.anchorV);
            marker.setFlat(o.flat);
            marker.setTitle(o.title);
            marker.setSnippet(o.snippet);
            OSMMarker abs = new OSMMarker(marker);
            if (o.iconBitmap != null) {
                abs.setIcon(o.iconBitmap);
            } else if (o.iconRes != 0) {
                abs.setIcon(o.iconRes);
            }
            marker.setOnMarkerClickListener((m, mv) -> markerClickListener != null && markerClickListener.onClick(abs));
            // keep markers under the my-location dot and the attribution
            List<org.osmdroid.views.overlay.Overlay> overlays = mapView.getOverlays();
            int index = myLocationOverlay != null ? overlays.indexOf(myLocationOverlay) : -1;
            if (index >= 0) {
                overlays.add(index, marker);
            } else {
                overlays.add(marker);
            }
            mapView.invalidate();
            return abs;
        }

        @Override
        public ICircle addCircle(ICircleOptions circleOptions) {
            OSMCircleOptions o = (OSMCircleOptions) circleOptions;
            Polygon polygon = new Polygon(mapView);
            polygon.setInfoWindow(null);
            polygon.setOnClickListener((p, mv, pos) -> false);
            OSMCircle abs = new OSMCircle(polygon, o.center, o.radius);
            Paint fill = polygon.getFillPaint();
            fill.setColor(o.fillColor);
            Paint stroke = polygon.getOutlinePaint();
            stroke.setColor(o.strokeColor);
            stroke.setStrokeWidth(o.strokeWidth);
            if (o.pattern != null && !o.pattern.isEmpty()) {
                float[] intervals = new float[o.pattern.size() + (o.pattern.size() % 2)];
                for (int i = 0; i < o.pattern.size(); i++) {
                    PatternItem item = o.pattern.get(i);
                    if (item instanceof PatternItem.Dash) {
                        intervals[i] = ((PatternItem.Dash) item).length;
                    } else if (item instanceof PatternItem.Gap) {
                        intervals[i] = ((PatternItem.Gap) item).length;
                    }
                }
                if (intervals.length > o.pattern.size()) {
                    intervals[intervals.length - 1] = intervals[intervals.length - 2];
                }
                stroke.setPathEffect(new DashPathEffect(intervals, 0));
            }
            mapView.getOverlays().add(0, polygon);
            mapView.invalidate();
            return abs;
        }

        @Override
        public void setOnMyLocationChangeListener(Consumer<Location> callback) {
            myLocationListener = callback;
        }

        @Override
        public void setOnMarkerClickListener(OnMarkerClickListener listener) {
            markerClickListener = listener;
        }

        public final class OSMMarker implements IMarker {
            private final Marker marker;
            private Object tag;

            OSMMarker(Marker marker) {
                this.marker = marker;
            }

            @Override
            public Object getTag() {
                return tag;
            }

            @Override
            public void setTag(Object tag) {
                this.tag = tag;
            }

            @Override
            public LatLng getPosition() {
                return fromGeo(marker.getPosition());
            }

            @Override
            public void setPosition(LatLng latLng) {
                marker.setPosition(toGeo(latLng));
                mapView.invalidate();
            }

            @Override
            public void setRotation(float rotation) {
                // Google rotates clockwise, osmdroid counter-clockwise
                marker.setRotation(-rotation);
                mapView.invalidate();
            }

            @Override
            public void setIcon(Bitmap bitmap) {
                marker.setIcon(new BitmapDrawable(mapView.getResources(), bitmap));
                mapView.invalidate();
            }

            @Override
            public void setIcon(int resId) {
                Drawable drawable = ContextCompat.getDrawable(mapView.getContext(), resId);
                if (drawable != null) {
                    marker.setIcon(drawable);
                }
                mapView.invalidate();
            }

            @Override
            public void remove() {
                marker.remove(mapView);
                mapView.invalidate();
            }
        }

        public final class OSMCircle implements ICircle {
            private final Polygon polygon;
            private GeoPoint center;
            private double radius;

            OSMCircle(Polygon polygon, GeoPoint center, double radius) {
                this.polygon = polygon;
                this.center = center;
                this.radius = radius;
                update();
            }

            private void update() {
                if (center != null) {
                    polygon.setPoints(Polygon.pointsAsCircle(center, Math.max(radius, 0.1)));
                }
                mapView.invalidate();
            }

            @Override
            public void setStrokeColor(int color) {
                polygon.getOutlinePaint().setColor(color);
                mapView.invalidate();
            }

            @Override
            public void setFillColor(int color) {
                polygon.getFillPaint().setColor(color);
                mapView.invalidate();
            }

            @Override
            public void setRadius(double radius) {
                this.radius = radius;
                update();
            }

            @Override
            public double getRadius() {
                return radius;
            }

            @Override
            public void setCenter(LatLng latLng) {
                center = toGeo(latLng);
                update();
            }

            @Override
            public void remove() {
                mapView.getOverlays().remove(polygon);
                mapView.invalidate();
            }
        }
    }
}
