package app.tivimuse.companion;

import android.content.*;
import android.service.notification.NotificationListenerService;

public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        NotificationListenerService.requestRebind(new ComponentName(context, SessionService.class));
    }
}
