package ro.sundean.musicftp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && AppState.prefs(context).contains(AppState.HOME_SSID)) {
            FtpMonitorService.start(context, FtpMonitorService.ACTION_MONITOR);
        }
    }
}
