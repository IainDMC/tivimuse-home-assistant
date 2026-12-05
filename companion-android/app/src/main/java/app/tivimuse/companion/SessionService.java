package app.tivimuse.companion;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.*;
import android.os.*;
import android.service.notification.NotificationListenerService;
import android.util.Base64;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

public final class SessionService extends NotificationListenerService {
    public static volatile boolean connected;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<MediaController, MediaController.Callback> callbacks = new HashMap<>();
    private final String boot = UUID.randomUUID().toString();
    private long sequence;
    private MediaSessionManager manager;
    private PushServer server;
    private MediaController current;
    private final Map<String, byte[]> artwork = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, String> artworkRevisions = new HashMap<>();
    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = this::bind;

    static synchronized String key(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences("pairing", MODE_PRIVATE);
        String key = prefs.getString("key", null);
        if (key == null) {
            byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
            key = Base64.encodeToString(bytes, Base64.NO_WRAP | Base64.URL_SAFE | Base64.NO_PADDING);
            prefs.edit().putString("key", key).apply();
        }
        return key;
    }
    @Override public void onListenerConnected() {
        if (server != null) shutdown();
        connected = true;
        manager = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
        server = new PushServer(key(this), this::command, artwork::get);
        server.start();
        try {
            android.content.ComponentName listener = new android.content.ComponentName(this, SessionService.class);
            manager.addOnActiveSessionsChangedListener(sessions, listener, handler);
            bind(manager.getActiveSessions(listener));
        } catch (SecurityException e) { shutdown(); }
    }
    private static boolean supported(String name) {
        // TiviMuse supplies richer programme-aware metadata through its own API.
        return !name.equals("app.tivimuse") && !name.equals("app.opentv.debug")
            && !name.equals("app.tivimuse.companion");
    }
    private void bind(List<MediaController> controllers) {
        unbind();
        if (controllers != null) for (MediaController controller : controllers) {
            if (callbacks.size() >= 32) break;
            if (!supported(controller.getPackageName())) continue;
            MediaController.Callback callback = new MediaController.Callback() {
                @Override public void onPlaybackStateChanged(PlaybackState state) { publish(); }
                @Override public void onMetadataChanged(MediaMetadata metadata) { updateArtwork(controller); publish(); }
                @Override public void onSessionDestroyed() {
                    handler.post(() -> { if (connected) bind(manager.getActiveSessions(
                        new android.content.ComponentName(SessionService.this, SessionService.class))); });
                }
            };
            callbacks.put(controller, callback); controller.registerCallback(callback, handler);
            updateArtwork(controller);
        }
        publish();
    }
    private void publish() {
        if (server == null) return;
        JSONObject result = new JSONObject();
        try {
            result.put("protocol", 1).put("boot_id", boot).put("sequence", ++sequence);
            result.put("state", "idle");
            JSONArray items = new JSONArray();
            for (MediaController active : callbacks.keySet()) {
                current = active;
                PlaybackState state = current.getPlaybackState();
                MediaMetadata metadata = current.getMetadata();
                if (state == null || metadata == null || !current.getPlaybackState().equals(state)) continue;
                if (state.getState() != PlaybackState.STATE_PLAYING && state.getState() != PlaybackState.STATE_PAUSED
                    && state.getState() != PlaybackState.STATE_BUFFERING) continue;
                JSONObject item = new JSONObject();
                item.put("protocol", 1);
                long position = Math.max(0, state.getPosition());
                long elapsed = Math.max(0, SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime());
                if (state.getState() == PlaybackState.STATE_PLAYING && state.getLastPositionUpdateTime() > 0)
                    position += (long) (elapsed * state.getPlaybackSpeed());
                item.put("package", current.getPackageName());
                String label = current.getPackageName();
                try { label = getPackageManager().getApplicationLabel(getPackageManager()
                    .getApplicationInfo(current.getPackageName(), 0)).toString(); }
                catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
                item.put("app_name", label);
                item.put("state", state.getState() == PlaybackState.STATE_PLAYING ? "playing" :
                    state.getState() == PlaybackState.STATE_PAUSED ? "paused" : "buffering");
                item.put("title", metadata.getDescription().getTitle() == null ? label : metadata.getDescription().getTitle());
                item.put("artist", metadata.getDescription().getSubtitle());
                item.put("media_id", metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID));
                item.put("art_uri", metadata.getDescription().getIconUri());
                item.put("art_revision", artworkRevisions.get(current.getPackageName()));
                item.put("duration_ms", Math.max(0, metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)));
                item.put("position_ms", position).put("updated_at_ms", System.currentTimeMillis());
                item.put("actions", state.getActions()).put("speed", state.getPlaybackSpeed());
                items.put(item);
            }
            result.put("sessions", items);
            server.publish(result.toString());
        } catch (JSONException ignored) { }
    }
    private boolean command(JSONObject body) {
        // Commands are serialized onto the same thread as media-session callbacks.
        java.util.concurrent.FutureTask<Boolean> task = new java.util.concurrent.FutureTask<>(() -> {
            MediaController controller = null;
            for (MediaController candidate : callbacks.keySet())
                if (candidate.getPackageName().equals(body.optString("package"))) controller = candidate;
            if (controller == null || !controller.getPackageName().equals(body.optString("package"))) return false;
            MediaMetadata metadata = controller.getMetadata();
            if (metadata == null || !Objects.equals(metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID), body.optString("media_id", null))) return false;
            MediaController.TransportControls controls = controller.getTransportControls();
            switch (body.optString("command")) {
                case "play": controls.play(); break;
                case "pause": controls.pause(); break;
                case "stop": controls.stop(); break;
                case "next": controls.skipToNext(); break;
                case "previous": controls.skipToPrevious(); break;
                case "seek":
                    long position = body.optLong("position_ms", -1);
                    long duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
                    if (position < 0 || duration <= 0 || position > duration) return false;
                    controls.seekTo(position); break;
                default: return false;
            }
            return true;
        });
        handler.post(task);
        try { return task.get(3, java.util.concurrent.TimeUnit.SECONDS); }
        catch (Exception ignored) { task.cancel(false); return false; }
    }
    private void updateArtwork(MediaController controller) {
        String name = controller.getPackageName();
        artwork.remove(name); artworkRevisions.remove(name);
        MediaMetadata metadata = controller.getMetadata();
        if (metadata == null) return;
        android.graphics.Bitmap bitmap = metadata.getDescription().getIconBitmap();
        if (bitmap == null) bitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (bitmap == null) bitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (bitmap == null) return;
        try {
            float scale = Math.min(1f, 512f / Math.max(bitmap.getWidth(), bitmap.getHeight()));
            android.graphics.Bitmap fitted = android.graphics.Bitmap.createScaledBitmap(bitmap,
                Math.max(1, (int)(bitmap.getWidth() * scale)), Math.max(1, (int)(bitmap.getHeight() * scale)), true);
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            fitted.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bytes);
            if (bytes.size() <= 2 * 1024 * 1024) {
                artwork.put(name, bytes.toByteArray()); artworkRevisions.put(name, UUID.randomUUID().toString());
            }
            if (fitted != bitmap) fitted.recycle();
        } catch (RuntimeException ignored) { }
    }
    private void unbind() {
        for (Map.Entry<MediaController, MediaController.Callback> entry : callbacks.entrySet())
            entry.getKey().unregisterCallback(entry.getValue());
        callbacks.clear(); current = null;
        artwork.clear(); artworkRevisions.clear();
    }
    private void shutdown() {
        connected = false;
        if (manager != null) manager.removeOnActiveSessionsChangedListener(sessions);
        unbind();
        if (server != null) { server.close(); server = null; }
    }
    @Override public void onListenerDisconnected() { shutdown(); }
    @Override public void onDestroy() { shutdown(); super.onDestroy(); }
}
