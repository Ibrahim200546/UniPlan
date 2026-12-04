package kz.uniplan.app.push;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import kz.uniplan.app.BuildConfig;
import kz.uniplan.app.R;
import kz.uniplan.app.UniPlanApp;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.auth.SupabaseAuthRepository;
import kz.uniplan.app.data.auth.SupabaseHttp;
import kz.uniplan.app.data.chat.ChatApi;
import kz.uniplan.app.ui.auth.AuthActivity;
import org.json.JSONObject;

/** Binds FCM to one opted-in UniPlan account on this installation. No chat content leaves Supabase. */
public final class ChatPush {
    public static final String OPEN_ENDPOINT = "kz.uniplan.app.CHAT_PUSH_ENDPOINT";
    private static final String CHANNEL_ID = "uniplan_chat";
    private static final int NOTIFICATION_ID = 0x4350;
    private static final String OWNER = "owner", INSTALL = "installation", ENDPOINT = "endpoint", LAST_EVENT = "last_event";
    private static final long REFRESH_MS = 15 * 60 * 1000L;

    public enum State { OFF, PENDING, ACTIVE }

    private final UniPlanApp context;
    private final AuthRepository auth;
    private final ChatApi api;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService serial = Executors.newSingleThreadExecutor();
    private final MutableLiveData<State> state = new MutableLiveData<>(State.OFF);
    private final LinkedHashSet<String> receivedEvents = new LinkedHashSet<>();
    private final boolean configured;

    // Main thread only. SharedPreferences and the local identity lock also protect the receiver thread.
    private String lastInstall, lastLocale;
    private long lastSuccess = -REFRESH_MS, lastAttempt = -REFRESH_MS;
    private boolean tokenInFlight;

    public ChatPush(UniPlanApp app, AuthRepository auth) {
        context = app;
        this.auth = auth;
        api = new ChatApi(auth);
        prefs = app.getSharedPreferences("chat_push_private", Context.MODE_PRIVATE);
        configured = auth.supportsCloud() && !BuildConfig.FCM_APP_ID.isEmpty();
        if (!configured) return;
        // FCM can wake a fresh process before any activity resumes. Rehydrate only the SDK
        // for an existing opt-in. Its manifest auto-init remains off; no token is requested here.
        if (prefs.getString(OWNER, null) != null && PushEvent.uuid(prefs.getString(INSTALL, null))) {
            try { initializeFirebase(); } catch (RuntimeException unavailable) { /* Retry after foreground. */ }
        }
        if (auth instanceof SupabaseAuthRepository) {
            ((SupabaseAuthRepository) auth).setSignOutCleanup(this::localSignOut);
        }
        auth.session().observeForever(session -> {
            // The initial null is not a logout: an existing session may still be loading from storage.
            if (session == null) {
                cancelNotification();
            } else {
                synchronized (this) {
                    String owner = prefs.getString(OWNER, null);
                    if (owner != null && !PushEvent.sameAccount(owner, session.uid)) {
                        clear();
                    }
                }
            }
            publishState();
        });
    }

    public boolean available() { return configured && auth.current() != null; }
    public LiveData<State> state() { return state; }

    public void enable(AuthRepository.Session expected) {
        if (expected == null || auth.current() != expected || !configured || !notificationsAllowed()) return;
        synchronized (this) {
            if (!owns(expected)) {
                clear();
                prefs.edit().putString(OWNER, expected.uid).putString(INSTALL, UUID.randomUUID().toString()).apply();
            }
        }
        publishState();
        refresh(true);
    }

    public void disable() {
        AuthRepository.Session session = auth.current();
        String old;
        synchronized (this) {
            if (!owns(session)) return;
            old = prefs.getString(INSTALL, null);
            clear();
        }
        publishState();
        if (PushEvent.uuid(old)) serial.execute(() -> {
            try { api.call(session, "push_unregister", new JSONObject().put("installationId", old)); }
            catch (Exception ignored) { /* Local opt-out immediately rejects this endpoint. */ }
        });
    }

    private Runnable localSignOut(AuthRepository.Session previous, String accessToken) {
        String old;
        synchronized (this) {
            if (!owns(previous)) return null;
            old = prefs.getString(INSTALL, null);
            clear();
        }
        main.post(this::publishState);
        if (accessToken == null || !PushEvent.uuid(old)) return null;
        return () -> {
            try { unregister(old, accessToken); }
            catch (Exception ignored) { /* No private notification can outlive local sign-out. */ }
        };
    }

    private void unregister(String installation, String accessToken) throws Exception {
        new SupabaseHttp(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY).request(
                "POST", "/rest/v1/rpc/uniplan_chat", new JSONObject().put("op", "push_unregister")
                        .put("input", new JSONObject().put("installationId", installation)), accessToken);
    }

    private void clear() {
        prefs.edit().clear().apply();
        receivedEvents.clear();
        cancelNotification();
    }

    private boolean owns(AuthRepository.Session session) {
        return session != null && PushEvent.sameAccount(prefs.getString(OWNER, null), session.uid);
    }

    private boolean current(AuthRepository.Session session, String installation) {
        return configured && auth.current() == session && owns(session)
                && PushEvent.uuid(installation) && installation.equals(prefs.getString(INSTALL, null));
    }

    private void publishState() {
        boolean subscribed = configured && owns(auth.current());
        State value = !subscribed ? State.OFF
                : PushEvent.uuid(prefs.getString(ENDPOINT, null)) && notificationsAllowed() ? State.ACTIVE : State.PENDING;
        if (state.getValue() != value) state.setValue(value);
    }

    private Context localized() {
        Configuration options = new Configuration(context.getResources().getConfiguration());
        options.setLocale(Locale.forLanguageTag(locale()));
        return context.createConfigurationContext(options);
    }

    private String locale() { return "ru".equals(context.prefs().language()) ? "ru" : "kk"; }

    private boolean notificationsAllowed() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            NotificationChannel channel = manager == null ? null : manager.getNotificationChannel(CHANNEL_ID);
            if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        }
        return true;
    }

    public boolean notificationSettingsBlocked() {
        return (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) && !notificationsAllowed();
    }

    public void foreground() {
        if (!configured) return;
        publishState();
        refresh(false);
    }

    private void initializeFirebase() {
        try {
            FirebaseApp.getInstance();
        } catch (IllegalStateException notInitialized) {
            FirebaseOptions options = new FirebaseOptions.Builder().setApplicationId(BuildConfig.FCM_APP_ID)
                    .setApiKey(BuildConfig.FCM_API_KEY).setGcmSenderId(BuildConfig.FCM_SENDER_ID)
                    .setProjectId(BuildConfig.FCM_PROJECT_ID).build();
            FirebaseApp.initializeApp(context, options);
        }
    }

    private void refresh(boolean explicit) {
        AuthRepository.Session session = auth.current();
        String install = prefs.getString(INSTALL, null), language = locale();
        if (tokenInFlight || !current(session, install) || !notificationsAllowed()) return;
        long now = SystemClock.elapsedRealtime();
        if (!explicit && install.equals(lastInstall) && language.equals(lastLocale) && now - lastSuccess < REFRESH_MS) return;
        if (!explicit && now - lastAttempt < 45_000L) return;
        lastAttempt = now;
        try {
            tokenInFlight = true;
            initializeFirebase();
            FirebaseMessaging.getInstance().getToken().addOnCompleteListener(result -> {
                tokenInFlight = false;
                if (current(session, install) && result.isSuccessful()) register(session, install, result.getResult(), language);
            });
        } catch (RuntimeException unavailable) {
            tokenInFlight = false;
        }
    }

    void tokenChanged(String token) {
        main.post(() -> {
            AuthRepository.Session session = auth.current();
            String install = prefs.getString(INSTALL, null);
            // getToken may report this same token via onNewToken as well; its result owns that attempt.
            if (!tokenInFlight && current(session, install) && notificationsAllowed()) register(session, install, token, locale());
        });
    }

    private void register(AuthRepository.Session session, String install, String fcmToken, String language) {
        if (fcmToken == null || fcmToken.trim().isEmpty() || fcmToken.length() > 4096) return;
        serial.execute(() -> {
            if (!current(session, install)) return;
            String access = null;
            try {
                // Capture only in memory to unwind a register that finishes after opt-out or logout.
                access = auth.accessToken();
                if (!current(session, install)) return;
                JSONObject result = api.call(session, "push_register", new JSONObject().put("token", fcmToken)
                        .put("installationId", install).put("locale", language));
                String endpoint = result.optString("endpointId");
                if (!PushEvent.uuid(endpoint)) return;
                synchronized (this) {
                    if (current(session, install)) {
                        if (!endpoint.equals(prefs.getString(ENDPOINT, null))) {
                            receivedEvents.clear();
                            prefs.edit().putString(ENDPOINT, endpoint).remove(LAST_EVENT).apply();
                        }
                        main.post(() -> {
                            lastInstall = install;
                            lastLocale = language;
                            lastSuccess = SystemClock.elapsedRealtime();
                            publishState();
                        });
                        return;
                    }
                }
                unregister(install, access);
            } catch (Exception ignored) {
                if (access != null && !current(session, install)) {
                    try { unregister(install, access); } catch (Exception offline) { /* The local key is already gone. */ }
                }
            }
        });
    }

    public boolean canOpen(String candidate) {
        return available() && owns(auth.current()) && PushEvent.uuid(candidate)
                && candidate.equals(prefs.getString(ENDPOINT, null));
    }

    void receive(Map<String, String> payload) {
        PushEvent event = PushEvent.read(payload);
        if (!configured || event == null || !event.endpointId.equals(prefs.getString(ENDPOINT, null))) return;
        // A background process may be freshly created. Wait briefly for persisted identity, never bypass it.
        for (int i = 0; i < 15 && auth.current() == null; i++) SystemClock.sleep(100);
        synchronized (this) {
            if (!canOpen(event.endpointId) || !notificationsAllowed() || receivedEvents.contains(event.eventId)
                    || event.eventId.equals(prefs.getString(LAST_EVENT, null))) return;
            receivedEvents.add(event.eventId);
            if (receivedEvents.size() > 32) receivedEvents.remove(receivedEvents.iterator().next());
            prefs.edit().putString(LAST_EVENT, event.eventId).apply();
            showNotification(event.endpointId);
        }
    }

    @SuppressLint("MissingPermission") // receive() checks permission, and dispatch handles concurrent revocation.
    private void showNotification(String endpoint) {
        Context ui = localized();
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    ui.getString(R.string.chat_push_channel), NotificationManager.IMPORTANCE_DEFAULT);
            channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
            manager.createNotificationChannel(channel);
        }
        Intent target = new Intent(context, AuthActivity.class).putExtra(OPEN_ENDPOINT, endpoint)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent open = PendingIntent.getActivity(context, NOTIFICATION_ID, target,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_chat_lobby)
                .setContentTitle(ui.getString(R.string.app_name))
                .setContentText(ui.getString(R.string.chat_push_received))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setContentIntent(open).setAutoCancel(true).build();
        try { manager.notify(NOTIFICATION_ID, notification); }
        catch (SecurityException deniedDuringDispatch) { /* Permission was revoked while dispatching. */ }
    }

    private void cancelNotification() {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(NOTIFICATION_ID);
    }
}
