package kz.uniplan.app.update;

import android.app.Activity;
import androidx.appcompat.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.Formatter;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;
import kz.uniplan.app.BuildConfig;
import kz.uniplan.app.R;

/** Published APKs only. Android always asks before installation. */
public final class AppUpdates {
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    // UI/session state is changed only on the main thread. The worker never holds an Activity.
    private static int startedActivities;
    private static boolean checkedOnEntry, checking, manualCheck;
    private static WeakReference<Activity> foreground = new WeakReference<>(null);
    private static AlertDialog dialog;
    private static ProgressBar progressBar;
    private static TextView percentLabel, speedLabel, etaLabel;
    private static ReleaseInfo offer;
    private static Transfer transfer;
    private static final Runnable RESET_ENTRY = () -> {
        if (startedActivities == 0) checkedOnEntry = false;
    };

    private static final class Transfer {
        final ReleaseInfo info;
        final AtomicBoolean cancelled = new AtomicBoolean();
        DownloadProgress progress;
        Transfer(ReleaseInfo info) {
            this.info = info;
            progress = DownloadProgress.from(0, info.size, 0);
        }
    }

    private AppUpdates() {}
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("app_updates",Context.MODE_PRIVATE); }
    private static File apk(Context c) { return new File(new File(c.getFilesDir(),"updates"),"UniPlan.apk"); }
    private static boolean alive(Activity a) { return a != null && !a.isFinishing() && !a.isDestroyed(); }
    private static boolean production(Context c) { return "kz.uniplan.app".equals(c.getPackageName()); }

    public static void started() {
        startedActivities++;
        MAIN.removeCallbacks(RESET_ENTRY);
    }

    public static void stopped() {
        if (startedActivities > 0 && --startedActivities == 0) MAIN.postDelayed(RESET_ENTRY, 650);
    }

    public static void paused(Activity activity) {
        if (foreground.get() != activity) return;
        foreground.clear();
        dismissDialog();
    }

    public static void resume(Activity activity, boolean signedIn) {
        if (!production(activity)) return;
        if (!signedIn) {
            checkedOnEntry = false;
            return;
        }
        foreground = new WeakReference<>(activity);
        if (transfer != null) {
            if (!transfer.cancelled.get()) showProgress(activity);
            return;
        }
        if (prefs(activity).getBoolean("awaitingPermission",false)) {
            prefs(activity).edit().putBoolean("awaitingPermission",false).apply();
            if (Build.VERSION.SDK_INT < 26 || activity.getPackageManager().canRequestPackageInstalls()) install(activity);
            else prefs(activity).edit().putLong("readyVersion",0).apply();
            return;
        }
        if (prefs(activity).getLong("readyVersion",0) > BuildConfig.VERSION_CODE && apk(activity).isFile()) {
            install(activity);
            return;
        }
        if (offer != null) showOffer(activity);
        else if (!checkedOnEntry) check(activity,false);
    }

    public static void check(Activity activity, boolean manual) {
        if (!production(activity) || transfer != null) return;
        if (manual) {
            foreground = new WeakReference<>(activity);
            notice(activity,R.string.update_checking);
        }
        manualCheck |= manual;
        if (checking) return;
        checkedOnEntry = true;
        checking = true;
        WORKER.execute(() -> {
            ReleaseInfo update = null;
            try {
                ReleaseInfo assets = ReleaseInfo.parse(json("https://api.github.com/repos/Ibrahim200546/UniPlan/releases/latest"));
                update = assets.withManifest(json(assets.manifestUrl));
            } catch (Exception ignored) { /* The automatic check must not interrupt entry offline. */ }
            ReleaseInfo result = update;
            MAIN.post(() -> finishCheck(result));
        });
    }

    private static void finishCheck(ReleaseInfo result) {
        checking = false;
        boolean manual = manualCheck;
        manualCheck = false;
        Activity activity = foreground.get();
        if (result != null && result.versionCode > BuildConfig.VERSION_CODE) {
            offer = result;
            if (alive(activity)) showOffer(activity);
        } else if (manual && alive(activity)) {
            notice(activity, result == null ? R.string.update_failed : R.string.update_current);
        }
    }

    private static void showOffer(Activity activity) {
        if (dialog != null || offer == null) return;
        ReleaseInfo update = offer;
        dialog = new MaterialAlertDialogBuilder(activity).setTitle(R.string.update_available)
                .setMessage(activity.getString(R.string.update_offer,update.version))
                .setNegativeButton(R.string.cancel, (d,w) -> {
                    offer = null; dismissDialog();
                }).setPositiveButton(R.string.update_download, (d,w) -> {
                    offer = null; dismissDialog(); download(activity,update);
                }).setOnCancelListener(d -> {
                    offer = null; dismissDialog();
                }).show();
    }

    private static void dismissDialog() {
        AlertDialog current = dialog;
        dialog = null;
        progressBar = null;
        percentLabel = null;
        speedLabel = null;
        etaLabel = null;
        if (current != null) current.dismiss();
    }

    private static void showProgress(Activity activity) {
        if (dialog != null || transfer == null) return;
        Transfer running = transfer;
        View content = activity.getLayoutInflater().inflate(R.layout.dialog_update_download, null);
        progressBar = content.findViewById(R.id.update_progress);
        percentLabel = content.findViewById(R.id.update_percent);
        speedLabel = content.findViewById(R.id.update_speed);
        etaLabel = content.findViewById(R.id.update_eta);
        dialog = new MaterialAlertDialogBuilder(activity).setTitle(R.string.update_downloading)
                .setView(content).setCancelable(false)
                .setNegativeButton(R.string.cancel, (d,w) -> {
                    running.cancelled.set(true);
                    dismissDialog();
                }).show();
        renderProgress(activity, running.progress);
    }

    private static void renderProgress(Activity activity, DownloadProgress progress) {
        if (progressBar == null) return;
        progressBar.setProgress(progress.percent);
        percentLabel.setText(activity.getString(R.string.update_percent,progress.percent));
        speedLabel.setText(activity.getString(R.string.update_speed,
                Formatter.formatShortFileSize(activity,progress.bytesPerSecond)));
        long seconds = progress.secondsRemaining;
        String eta;
        if (progress.percent == 100) {
            etaLabel.setText(R.string.update_verifying);
            return;
        }
        if (seconds < 0) eta = activity.getString(R.string.update_estimating);
        else if (seconds >= 3600) eta = activity.getString(R.string.update_eta_hours,seconds / 3600,seconds / 60 % 60);
        else if (seconds >= 60) eta = activity.getString(R.string.update_eta_minutes,seconds / 60,seconds % 60);
        else eta = activity.getString(R.string.update_eta_seconds,seconds);
        if (seconds < 0) {
            etaLabel.setText(activity.getString(R.string.update_eta,eta));
        } else {
            Date end = new Date(System.currentTimeMillis() + seconds * 1000);
            String finish = android.text.format.DateFormat.getTimeFormat(activity).format(end);
            etaLabel.setText(activity.getString(R.string.update_eta_at,eta,finish));
        }
    }
    private static HttpURLConnection open(String raw) throws Exception {
        URL url=new URL(raw);
        for(int redirects=0;redirects<6;redirects++) {
            String host=url.getHost();
            if(!"https".equals(url.getProtocol())||url.getUserInfo()!=null
                ||!(host.equals("api.github.com")||host.equals("github.com")||host.equals("release-assets.githubusercontent.com")||host.equals("objects.githubusercontent.com"))) throw new IOException("Invalid host");
            HttpURLConnection c=(HttpURLConnection)url.openConnection();
            c.setConnectTimeout(20000); c.setReadTimeout(30000); c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent","UniPlan/"+BuildConfig.VERSION_NAME);
            int status=c.getResponseCode();
            if(status>=300&&status<400) { String next=c.getHeaderField("Location"); c.disconnect(); if(next==null) throw new IOException("Missing redirect"); url=new URL(url,next); continue; }
            if(status!=200) { c.disconnect(); throw new IOException("Download failed"); }
            return c;
        }
        throw new IOException("Too many redirects");
    }
    private static JSONObject json(String url) throws Exception {
        HttpURLConnection c=open(url);
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[8192]; int n;
            while((n=in.read(buffer))!=-1) { if(out.size()+n>1024*1024) throw new IOException("Metadata too large"); out.write(buffer,0,n); }
            return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
        } finally { c.disconnect(); }
    }
    private static void download(Activity activity, ReleaseInfo info) {
        if (transfer != null || checking) return;
        Transfer running = new Transfer(info);
        transfer = running;
        Context context = activity.getApplicationContext();
        showProgress(activity);
        WORKER.execute(() -> receive(context,running));
    }

    private static void receive(Context context, Transfer running) {
        ReleaseInfo info = running.info;
        File file = apk(context), partial = new File(file.getParentFile(),"UniPlan-partial.apk");
        boolean verified = false;
        try {
            File directory = file.getParentFile();
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create directory");
            // Only a completely downloaded and verified file can be handed to the Android installer.
            prefs(context).edit().remove("readyVersion").apply();
            requireActive(running);
            long start = SystemClock.elapsedRealtime(), lastReport = start, count = 0;
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            HttpURLConnection connection = open(info.url);
            try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(partial)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    requireActive(running);
                    count += n;
                    if (count > info.size) throw new IOException("APK too large");
                    out.write(buffer,0,n);
                    digest.update(buffer,0,n);
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastReport >= 300 && count < info.size) {
                        publishProgress(running, DownloadProgress.from(count,info.size,now-start));
                        lastReport = now;
                    }
                }
            } finally { connection.disconnect(); }
            requireActive(running);
            if (count != info.size) throw new IOException("Wrong APK size");
            publishProgress(running, DownloadProgress.from(count,info.size,SystemClock.elapsedRealtime()-start));
            if (!hex(digest.digest()).equalsIgnoreCase(info.sha256)) throw new IOException("Checksum mismatch");
            verify(context,partial,info.versionCode);
            requireActive(running);
            if ((file.exists() && !file.delete()) || !partial.renameTo(file)) throw new IOException("Cannot stage update");
            verified = true;
        } catch (Exception ignored) {
            // Never keep a partial APK for installation.
        } finally {
            if (partial.exists()) partial.delete();
        }
        boolean ready = verified;
        MAIN.post(() -> finishTransfer(context,running,ready));
    }

    private static void requireActive(Transfer running) throws IOException {
        if (running.cancelled.get()) throw new IOException("Cancelled");
    }

    private static void publishProgress(Transfer running, DownloadProgress progress) {
        MAIN.post(() -> {
            if (transfer != running || running.cancelled.get()) return;
            running.progress = progress;
            Activity activity = foreground.get();
            if (alive(activity)) renderProgress(activity,progress);
        });
    }

    private static void finishTransfer(Context context, Transfer running, boolean ready) {
        if (transfer != running) return;
        transfer = null;
        dismissDialog();
        if (running.cancelled.get()) return;
        Activity activity = foreground.get();
        if (ready) {
            prefs(context).edit().putLong("readyVersion",running.info.versionCode).apply();
            if (alive(activity)) install(activity);
        } else if (alive(activity)) notice(activity,R.string.update_failed);
    }

    @SuppressWarnings("deprecation")
    private static void verify(Context context,File file,long expected) throws Exception {
        PackageManager pm=context.getPackageManager();
        int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        PackageInfo archive=pm.getPackageArchiveInfo(file.getAbsolutePath(),flags),installed=pm.getPackageInfo(context.getPackageName(),flags);
        if(archive==null||!context.getPackageName().equals(archive.packageName)) throw new IOException("Wrong package");
        long code=Build.VERSION.SDK_INT>=28?archive.getLongVersionCode():archive.versionCode;
        if(code!=expected||code<=BuildConfig.VERSION_CODE) throw new IOException("Wrong version");
        Signature[] next=Build.VERSION.SDK_INT>=28?(archive.signingInfo == null ? null : archive.signingInfo.getApkContentsSigners()):archive.signatures;
        Signature[] current=Build.VERSION.SDK_INT>=28?(installed.signingInfo == null ? null : installed.signingInfo.getApkContentsSigners()):installed.signatures;
        if(next==null||current==null||next.length!=1||current.length!=1||!Arrays.equals(next[0].toByteArray(),current[0].toByteArray())) throw new IOException("Wrong signer");
    }
    private static String hex(byte[] bytes) { StringBuilder out=new StringBuilder(); for(byte b:bytes) out.append(String.format(java.util.Locale.ROOT,"%02x",b&255)); return out.toString(); }
    private static void install(Activity activity) {
        try {
            File file=apk(activity); long version=prefs(activity).getLong("readyVersion",0); verify(activity,file,version);
            // Consume the prompt before leaving this Activity, including when the user cancels.
            prefs(activity).edit().putLong("readyVersion",0).apply();
            if(Build.VERSION.SDK_INT>=26&&!activity.getPackageManager().canRequestPackageInstalls()) {
                new MaterialAlertDialogBuilder(activity).setTitle(R.string.update_available).setMessage(R.string.update_permission)
                    .setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.ok,(d,w)-> {
                        prefs(activity).edit().putLong("readyVersion",version).putBoolean("awaitingPermission",true).apply();
                        activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+activity.getPackageName())));
                    }).show(); return;
            }
            Uri uri=FileProvider.getUriForFile(activity,activity.getPackageName()+".updates",file);
            activity.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch(Exception error) { prefs(activity).edit().putLong("readyVersion",0).apply(); notice(activity,R.string.update_failed); }
    }
    private static void notice(Activity activity,int text) { Toast.makeText(activity,text,Toast.LENGTH_LONG).show(); }
}
