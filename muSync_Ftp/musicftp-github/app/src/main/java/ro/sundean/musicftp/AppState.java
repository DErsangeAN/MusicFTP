package ro.sundean.musicftp;

import android.content.Context;
import android.content.SharedPreferences;

final class AppState {
    static final String PREFS = "music_ftp";
    static final String HOME_SSID = "home_network";
    static final String MUSIC_TREE_URI = "music_tree_uri";
    static final String FTP_ADDRESS = "ftp_address";
    static final String MANUALLY_PAUSED = "manually_paused";
    static final String SERVER_RUNNING = "server_running";
    static final String FTP_USER = "ftp_user";
    static final String FTP_PASSWORD = "ftp_password";
    static final int FTP_PORT = 7896;

    private AppState() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
