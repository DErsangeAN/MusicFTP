package ro.sundean.musicftp;

import android.content.Intent;
import android.content.ComponentName;
import android.content.Context;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

public final class FtpTileService extends TileService {
    private static FtpTileService listening;

    @Override
    public void onStartListening() {
        super.onStartListening();
        listening = this;
        updateTileState();
    }

    @Override
    public void onStopListening() {
        listening = null;
        super.onStopListening();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!AppState.prefs(this).contains(AppState.HOME_SSID)) {
            startActivityAndCollapse(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        boolean running = AppState.prefs(this).getBoolean(AppState.SERVER_RUNNING, false);
        Tile tile = getQsTile();
        if (tile != null) {
            // React at once; the service corrects the tile if starting fails.
            tile.setState(running ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
            tile.setLabel(running ? "FTP Music: off" : "FTP Music: on");
            tile.updateTile();
        }
        FtpMonitorService.start(this, FtpMonitorService.ACTION_TOGGLE);
    }

    static void requestRefresh(Context context) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (listening != null) {
                listening.updateTileState();
            } else {
                requestListeningState(context,
                        new ComponentName(context, FtpTileService.class));
            }
        });
    }

    private void updateTileState() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean configured = AppState.prefs(this).contains(AppState.HOME_SSID);
        boolean running = AppState.prefs(this).getBoolean(AppState.SERVER_RUNNING, false);
        tile.setLabel(configured ? (running ? "FTP Music: on" : "FTP Music: off")
                : "Set up FTP");
        tile.setState(configured
                ? (running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE)
                : Tile.STATE_UNAVAILABLE);
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(configured ? "Port " + AppState.FTP_PORT : "Open the app");
        }
        tile.updateTile();
    }
}
