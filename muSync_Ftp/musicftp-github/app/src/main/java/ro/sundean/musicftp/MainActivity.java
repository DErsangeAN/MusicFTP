package ro.sundean.musicftp;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ScrollView;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.text.InputType;
import android.widget.Toast;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private static final int REQUEST_MUSIC_FOLDER = 2;
    private TextView status;
    private Button wifiButton;
    private Button folderButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(28, 36, 28, 28);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("Music FTP");
        title.setTextSize(26);
        layout.addView(title);

        TextView description = new TextView(this);
        description.setText("Shares the Music folder only over the chosen Wi-Fi. The server is for listening only.");
        description.setTextSize(16);
        description.setPadding(0, 20, 0, 20);
        layout.addView(description);

        status = new TextView(this);
        status.setTextSize(15);
        layout.addView(status);

        EditText userField = new EditText(this);
        userField.setHint("User");
        userField.setSingleLine(true);
        userField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        userField.setText(AppState.prefs(this).getString(AppState.FTP_USER, ""));
        layout.addView(userField, new LinearLayout.LayoutParams(-1, -2));

        EditText passwordField = new EditText(this);
        passwordField.setHint("Password (at least 8 characters)");
        passwordField.setSingleLine(true);
        passwordField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordField.setText(AppState.prefs(this).getString(AppState.FTP_PASSWORD, ""));
        layout.addView(passwordField, new LinearLayout.LayoutParams(-1, -2));

        Button saveLogin = new Button(this);
        saveLogin.setText("Save user and password");
        saveLogin.setOnClickListener(v -> {
            String user = userField.getText().toString().trim();
            String password = passwordField.getText().toString().trim();
            if (user.isEmpty() || password.length() < 8) {
                Toast.makeText(this, "Enter a user and a password of at least 8 characters",
                        Toast.LENGTH_LONG).show();
                return;
            }
            AppState.prefs(this).edit()
                    .putString(AppState.FTP_USER, user)
                    .putString(AppState.FTP_PASSWORD, password)
                    .apply();
            if (AppState.prefs(this).contains(AppState.HOME_SSID)) {
                FtpMonitorService.start(this, FtpMonitorService.ACTION_MONITOR);
            }
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        });
        layout.addView(saveLogin);

        folderButton = new Button(this);
        folderButton.setText("Choose music folder (SD card too)");
        folderButton.setOnClickListener(v -> chooseMusicFolder());
        layout.addView(folderButton);

        wifiButton = new Button(this);
        wifiButton.setText("Choose home Wi-Fi");
        wifiButton.setOnClickListener(v -> chooseHomeWifi());
        layout.addView(wifiButton);

        Button openWifiSettings = new Button(this);
        openWifiSettings.setText("Don't let the app sleep");
        openWifiSettings.setOnClickListener(v -> openBatterySettings());
        layout.addView(openWifiSettings);

        applyColors(layout);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.addView(layout);
        setContentView(scroll);
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_MUSIC_FOLDER || resultCode != RESULT_OK
                || data == null || data.getData() == null) return;

        Uri treeUri = data.getData();
        int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if ((flags & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
            status.setText("Android did not grant read access to the chosen folder.");
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(treeUri,
                    flags & Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            status.setText("Android did not grant permanent access to the folder. Choose it again.");
            return;
        }
        AppState.prefs(this).edit()
                .putString(AppState.MUSIC_TREE_URI, treeUri.toString())
                .apply();
        if (AppState.prefs(this).contains(AppState.HOME_SSID)) {
            FtpMonitorService.start(this, FtpMonitorService.ACTION_MONITOR);
        }
        refreshStatus();
    }

    // Change these colors to restyle the app (format: #RRGGBB).
    private static final int BACKGROUND = Color.parseColor("#0F1020");
    private static final int TITLE = Color.parseColor("#2DE2C5");
    private static final int TEXT = Color.parseColor("#E8E8F5");
    private static final int HINT = Color.parseColor("#8A8CB0");
    private static final int BUTTON = Color.parseColor("#2DE2C5");
    private static final int BUTTON_TEXT = Color.parseColor("#0F1020");

    private void applyColors(LinearLayout layout) {
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        float dp = getResources().getDisplayMetrics().density;
        for (int i = 0; i < layout.getChildCount(); i++) {
            View view = layout.getChildAt(i);
            if (view instanceof Button) {
                GradientDrawable shape = new GradientDrawable();
                shape.setColor(BUTTON);
                shape.setCornerRadius(24 * dp);
                view.setBackground(shape);
                ((Button) view).setTextColor(BUTTON_TEXT);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                params.topMargin = (int) (10 * dp);
                view.setLayoutParams(params);
            } else if (view instanceof EditText) {
                ((EditText) view).setTextColor(TEXT);
                ((EditText) view).setHintTextColor(HINT);
                view.setBackgroundTintList(ColorStateList.valueOf(TITLE));
            } else if (view instanceof TextView) {
                ((TextView) view).setTextColor(i == 0 ? TITLE : TEXT);
            }
        }
    }

    private void openBatterySettings() {
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        Uri app = Uri.parse("package:" + getPackageName());
        // Ask for the exemption; if already granted, show the app's own settings page.
        Intent intent = Build.VERSION.SDK_INT >= 23
                && !power.isIgnoringBatteryOptimizations(getPackageName())
                ? new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app)
                : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app);
        startActivity(intent);
    }

    private void chooseMusicFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQUEST_MUSIC_FOLDER);
    }

    private void chooseHomeWifi() {
        if (!AppState.prefs(this).contains(AppState.MUSIC_TREE_URI)) {
            status.setText("First choose the music folder, including from the SD card.");
            return;
        }

        String network = NetworkInfo.currentNetworkId(this);
        if (network == null) {
            status.setText("Connect to your home Wi-Fi first.");
            return;
        }

        AppState.prefs(this).edit()
                .putString(AppState.HOME_SSID, network)
                .putBoolean(AppState.MANUALLY_PAUSED, false)
                .apply();
        FtpMonitorService.start(this, FtpMonitorService.ACTION_MONITOR);
        status.setText("Wi-Fi saved: " + network + "\nAdd “FTP Music” to Quick Settings.");
        refreshStatus();
    }

    private void refreshStatus() {
        String home = AppState.prefs(this).getString(AppState.HOME_SSID, null);
        boolean running = AppState.prefs(this).getBoolean(AppState.SERVER_RUNNING, false);
        String address = AppState.prefs(this).getString(AppState.FTP_ADDRESS, null);
        if (status == null) return;
        if (home == null) {
            String folder = AppState.prefs(this).getString(AppState.MUSIC_TREE_URI, null);
            status.setText("Music folder: " + (folder == null ? "not chosen" : "chosen")
                    + "\nChoose the folder and home Wi-Fi for automatic start.");
        } else {
            status.setText("Home Wi-Fi (router): " + home + "\nMusic folder: chosen\nFTP: "
                    + (running ? "on" : "off")
                    + (running && address != null ? "\nAddress: " + address : "")
                    + "\nPort: " + AppState.FTP_PORT);
        }
    }
}
