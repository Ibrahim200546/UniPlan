package kz.uniplan.e2eprobe;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

/** Offline synthetic instrumentation sibling, never included in UniPlan. */
public final class SmokeActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        TextView status = new TextView(this);
        status.setText("Running offline synthetic E2E probe…");
        status.setPadding(20, 35, 20, 35);
        setContentView(status);
        new Thread(() -> {
            final String result;
            try {
                Smoke.run();
                result = "PASS Native JNI + Tink: synthetic authenticated exchange";
            } catch (Exception | LinkageError failure) {
                show(status, "FAIL Native JNI + Tink: " + failure.getClass().getSimpleName());
                return;
            }
            show(status, result);
        }, "e2e-synthetic").start();
    }

    private void show(TextView status, String result) {
        Log.i("UniPlanE2eProbe", result);
        runOnUiThread(() -> status.setText(result));
    }
}
