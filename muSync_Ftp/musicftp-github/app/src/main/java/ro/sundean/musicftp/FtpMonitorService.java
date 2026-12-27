package ro.sundean.musicftp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.net.wifi.WifiManager;

import java.net.InetAddress;

public final class FtpMonitorService extends Service {
    static final String ACTION_MONITOR = "ro.sundean.musicftp.MONITOR";
    static final String ACTION_TOGGLE = "ro.sundean.musicftp.TOGGLE";
    private static final String CHANNEL_ID = "ftp_monitor";
    private static final int NOTIFICATION_ID = 8;

    private ConnectivityManager connectivity;
    private ConnectivityManager.NetworkCallback callback;
    private FolderFtpServer server;
    private PowerManager.WakeLock cpuLock;
    private WifiManager.WifiLock wifiLock;
    private volatile boolean startCommandReceived;

    static void start(Context context, String action) {
        Intent intent = new Intent(context, FtpMonitorService.class).setAction(action);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
        else context.startService(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        cpuLock = ((PowerManager) getSystemService(POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "musicftp:server");
        cpuLock.setReferenceCounted(false);
        wifiLock = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE))
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "musicftp:wifi");
        wifiLock.setReferenceCounted(false);
        startForeground(NOTIFICATION_ID, makeNotification("Watching the chosen Wi-Fi"));
        connectivity = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        callback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                evaluateNetworkWhenReady();
            }

            @Override
            public void onLinkPropertiesChanged(Network network, LinkProperties link) {
                evaluateNetworkWhenReady();
            }

            @Override
            public void onLost(Network network) {
                evaluateNetworkWhenReady();
            }

            @Override
            public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                evaluateNetworkWhenReady();
            }
        };
        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build();
        connectivity.registerNetworkCallback(request, callback);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startCommandReceived = true;
        String action = intent == null ? ACTION_MONITOR : intent.getAction();
        if (ACTION_TOGGLE.equals(action)) {
            boolean running = AppState.prefs(this).getBoolean(AppState.SERVER_RUNNING, false);
            if (running) {
                AppState.prefs(this).edit().putBoolean(AppState.MANUALLY_PAUSED, true).apply();
                stopFtp();
                updateNotification("FTP stopped manually; it will restart after Wi-Fi reconnects");
            } else {
                AppState.prefs(this).edit().putBoolean(AppState.MANUALLY_PAUSED, false).apply();
                evaluateNetwork();
            }
        } else {
            stopFtp();
            evaluateNetwork();
        }
        FtpTileService.requestRefresh(this);
        return START_STICKY;
    }

    private void evaluateNetworkWhenReady() {
        if (startCommandReceived) evaluateNetwork();
    }

    private synchronized void evaluateNetwork() {
        String home = AppState.prefs(this).getString(AppState.HOME_SSID, null);
        String current = NetworkInfo.currentNetworkId(this);
        boolean isHome = home != null && home.equals(current);
        if (!isHome) {
            AppState.prefs(this).edit().putBoolean(AppState.MANUALLY_PAUSED, false).apply();
            stopFtp();
            updateNotification("Waiting for home Wi-Fi");
            return;
        }
        if (AppState.prefs(this).getBoolean(AppState.MANUALLY_PAUSED, false)) {
            updateNotification("FTP stopped manually until Wi-Fi reconnects");
            return;
        }
        // Restart if the router gave the phone a different IP address.
        InetAddress now = NetworkInfo.currentIpv4(this);
        String started = AppState.prefs(this).getString(AppState.FTP_ADDRESS, null);
        if (server != null && now != null
                && !(now.getHostAddress() + ":" + AppState.FTP_PORT).equals(started)) {
            stopFtp();
        }
        if (server == null) startFtp();
    }

    private synchronized void startFtp() {
        try {
            String savedTree = AppState.prefs(this).getString(AppState.MUSIC_TREE_URI, null);
            if (savedTree == null) {
                updateNotification("First choose the music folder");
                return;
            }
            String user = AppState.prefs(this).getString(AppState.FTP_USER, "");
            String password = AppState.prefs(this).getString(AppState.FTP_PASSWORD, "");
            if (user.isEmpty() || password.isEmpty()) {
                updateNotification("Set the user and password in the app");
                return;
            }
            InetAddress address = NetworkInfo.currentIpv4(this);
            if (address == null) {
                updateNotification("Wi-Fi connected, but the local address is unavailable");
                return;
            }
            server = new FolderFtpServer(getContentResolver(), Uri.parse(savedTree),
                    address, AppState.FTP_PORT, user, password);
            server.start();
            // Keep CPU and Wi-Fi awake with the screen off, only while serving.
            cpuLock.acquire();
            wifiLock.acquire();
            AppState.prefs(this).edit()
                    .putBoolean(AppState.SERVER_RUNNING, true)
                    .putString(AppState.FTP_ADDRESS,
                            address.getHostAddress() + ":" + AppState.FTP_PORT)
                    .apply();
            updateNotification("FTP available: " + address.getHostAddress() + ":"
                    + AppState.FTP_PORT);
        } catch (Exception e) {
            stopFtp();
            updateNotification("Could not start FTP: " + e.getMessage());
        }
        FtpTileService.requestRefresh(this);
    }

    private synchronized void stopFtp() {
        if (server != null) {
            server.stop();
            server = null;
        }
        if (cpuLock != null && cpuLock.isHeld()) cpuLock.release();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        AppState.prefs(this).edit().remove(AppState.FTP_ADDRESS).apply();
        AppState.prefs(this).edit().putBoolean(AppState.SERVER_RUNNING, false).apply();
        FtpTileService.requestRefresh(this);
    }

    private void updateNotification(String text) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.notify(NOTIFICATION_ID, makeNotification(text));
    }

    private Notification makeNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Music FTP")
                .setContentText(text)
                .setContentIntent(pending)
                .setOngoing(true)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                "FTP monitoring", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Status of the music FTP server");
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                .createNotificationChannel(channel);
    }

    @Override
    public void onDestroy() {
        stopFtp();
        if (connectivity != null && callback != null) {
            connectivity.unregisterNetworkCallback(callback);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
