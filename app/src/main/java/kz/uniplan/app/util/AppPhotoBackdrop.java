package kz.uniplan.app.util;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import kz.uniplan.app.UniPlanApp;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.chat.ChatPhotos;

/** Local-only app wallpaper. Photo selection and reading never touch network or account sync. */
public final class AppPhotoBackdrop {
    public interface Callback { void finished(boolean success); }

    private static final int MAX_BYTES = 750 * 1024;
    private static final int MAX_EDGE = 1280;
    private final UniPlanApp app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "UniPlan-AppBackdrop");
        thread.setDaemon(true);
        return thread;
    });
    private WeakReference<Activity> host = new WeakReference<>(null);
    private AuthRepository.Session owner;
    private volatile long revision;
    private boolean queried;
    private Bitmap bitmap;

    public AppPhotoBackdrop(UniPlanApp app) {
        this.app = app;
        app.auth().session().observeForever(next -> {
            if (owner != next) {
                use(next);
                redraw();
            }
        });
    }

    /** Called only on the main thread when rendering signed-in content. */
    Bitmap current(Activity activity) {
        if (host.get() != activity) host = new WeakReference<>(activity);
        AuthRepository.Session session = app.auth().current();
        use(session);
        if (session == null) return null;
        if (!queried) load(session);
        return bitmap;
    }

    /** Null selection explicitly removes the current account's wallpaper. */
    public void change(AuthRepository.Session session, Uri selected, Callback callback) {
        if (session == null || session != app.auth().current()) { callback.finished(false); return; }
        use(session);
        queried = true;
        long ticket = ++revision;
        io.execute(() -> {
            Bitmap updated = null;
            boolean success = false;
            try {
                byte[] jpeg = selected == null ? null
                        : ChatPhotos.picked(app.getContentResolver(), selected, ChatPhotos.Kind.WALLPAPER);
                if (jpeg != null) {
                    updated = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
                    if (updated == null) throw new IOException("Could not decode selected wallpaper");
                }
                if (ticket != revision || app.auth().current() != session) return;
                write(fileFor(app,session.uid), jpeg);
                success = true;
            } catch (IOException | RuntimeException ignored) {
                // Keep the last saved photo if the replacement cannot be opened or written.
            }
            Bitmap result = updated;
            boolean saved = success;
            main.post(() -> {
                if (ticket == revision && app.auth().current() == session) {
                    if (saved) {
                        bitmap = result;
                        redraw();
                    } else {
                        load(session);
                    }
                    callback.finished(saved);
                } else {
                    callback.finished(false);
                }
            });
        });
    }

    private void use(AuthRepository.Session session) {
        if (owner == session) return;
        owner = session;
        revision++;
        bitmap = null;
        queried = false;
    }

    private void load(AuthRepository.Session session) {
        queried = true;
        long ticket = revision;
        io.execute(() -> {
            Bitmap photo = read(fileFor(app,session.uid));
            main.post(() -> {
                if (revision == ticket && app.auth().current() == session) {
                    bitmap = photo;
                    redraw();
                }
            });
        });
    }

    private void redraw() {
        Activity activity = host.get();
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            Appearance.applyActivity(activity);
        }
    }

    static File fileFor(Context context, String uid) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(uid.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        StringBuilder hash = new StringBuilder(64);
        for (byte b : digest) {
            hash.append(Character.forDigit((b >> 4) & 15, 16));
            hash.append(Character.forDigit(b & 15, 16));
        }
        return new File(new File(context.getNoBackupFilesDir(), "app-wallpapers"), hash + ".jpg");
    }

    static Bitmap read(File destination) {
        AtomicFile file = new AtomicFile(destination);
        if (destination.length() > MAX_BYTES) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream input = file.openRead()) { BitmapFactory.decodeStream(input, null, bounds); }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                    || bounds.outWidth > MAX_EDGE || bounds.outHeight > MAX_EDGE
                    || !"image/jpeg".equals(bounds.outMimeType)) return null;
            try (InputStream input = file.openRead()) { return BitmapFactory.decodeStream(input); }
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    static void write(File destination, byte[] jpeg) throws IOException {
        AtomicFile file = new AtomicFile(destination);
        if (jpeg == null) {
            file.delete();
            if (destination.exists()) throw new IOException("Could not remove wallpaper");
            return;
        }
        if (jpeg.length == 0 || jpeg.length > MAX_BYTES) throw new IOException("Invalid wallpaper data");
        File parent = destination.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new IOException("Could not open wallpaper directory");
        FileOutputStream out = file.startWrite();
        try {
            out.write(jpeg);
            file.finishWrite(out);
        } catch (IOException | RuntimeException error) {
            file.failWrite(out);
            throw error;
        }
    }
}
