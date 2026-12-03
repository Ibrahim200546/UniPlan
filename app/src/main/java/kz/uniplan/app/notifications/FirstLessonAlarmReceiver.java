package kz.uniplan.app.notifications;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.Observer;
import kz.uniplan.app.UniPlanApp;
import kz.uniplan.app.data.auth.AuthRepository;

public final class FirstLessonAlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        String action = intent.getAction();
        UniPlanApp app = UniPlanApp.get(context);
        Runnable deliver = () -> FirstLessonAlarm.worker.execute(() -> {
            try { new FirstLessonAlarm(app).handle(action); }
            finally { pending.finish(); }
        });
        if (FirstLessonAlarm.DISMISS.equals(action) || app.auth().current() != null) {
            deliver.run();
            return;
        }
        // A receiver may cold-start the process. Wait briefly for encrypted Supabase session restoration.
        Handler main = new Handler(Looper.getMainLooper());
        final class AwaitSession implements Observer<AuthRepository.Session> {
            final Runnable timeout = this::finish;
            boolean finished;
            @Override public void onChanged(AuthRepository.Session session) {
                if (session != null) finish();
            }
            void finish() {
                if (finished) return;
                finished = true;
                main.removeCallbacks(timeout);
                app.auth().session().removeObserver(this);
                deliver.run();
            }
        }
        AwaitSession wait = new AwaitSession();
        main.postDelayed(wait.timeout, 4000);
        app.auth().session().observeForever(wait);
    }
}
