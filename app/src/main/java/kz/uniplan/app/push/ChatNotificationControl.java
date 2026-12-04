package kz.uniplan.app.push;

import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import com.google.android.material.button.MaterialButton;
import kz.uniplan.app.R;
import kz.uniplan.app.UniPlanApp;
import kz.uniplan.app.ui.MainActivity;

/** App opt-in is separate from system notification permission and belongs to the current account. */
public final class ChatNotificationControl {
    private ChatNotificationControl() {}

    public static void addTo(Fragment owner, LinearLayout panel) {
        if (!(owner.getActivity() instanceof MainActivity activity)) return;
        ChatPush push = UniPlanApp.get(activity).chatPush();
        if (!push.available()) return;
        MaterialButton toggle = new MaterialButton(panel.getContext(), null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        toggle.setAllCaps(false);
        Observer<ChatPush.State> observer = value -> toggle.setText(value == ChatPush.State.OFF
                ? R.string.chat_push_enable : value == ChatPush.State.PENDING
                ? R.string.chat_push_pending : R.string.chat_push_disable);
        toggle.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                push.state().observe(owner.getViewLifecycleOwner(), observer);
            }
            @Override public void onViewDetachedFromWindow(View view) {
                push.state().removeObserver(observer);
            }
        });
        toggle.setOnClickListener(view -> {
            if (push.state().getValue() != ChatPush.State.OFF) {
                push.disable();
            } else if (push.notificationSettingsBlocked() && Build.VERSION.SDK_INT >= 26) {
                activity.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName()));
            } else {
                activity.requestChatNotifications();
            }
        });
        panel.addView(toggle, new LinearLayout.LayoutParams(-1, -2));
    }
}
