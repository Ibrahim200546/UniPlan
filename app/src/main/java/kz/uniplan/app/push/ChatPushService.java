package kz.uniplan.app.push;

import androidx.annotation.NonNull;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import kz.uniplan.app.UniPlanApp;

public final class ChatPushService extends FirebaseMessagingService {
    @Override public void onNewToken(@NonNull String token) {
        UniPlanApp.get(this).chatPush().tokenChanged(token);
    }

    @Override public void onMessageReceived(@NonNull RemoteMessage message) {
        // Backend deliberately uses data-only messages. Reject unexpected notification envelopes.
        if (message.getNotification() == null) UniPlanApp.get(this).chatPush().receive(message.getData());
    }
}
