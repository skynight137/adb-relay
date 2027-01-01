package com.xi.adbrelay;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.app.AlertDialog;
import android.net.Uri;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {
    private TextView status;
    private Button toggle;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        RelayLog.init(this);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 48, 48, 48);
        TextView title = new TextView(this);
        title.setText("AdbRelay");
        title.setTextSize(28);
        root.addView(title);
        status = new TextView(this);
        status.setTextSize(16);
        root.addView(status);
        toggle = new Button(this);
        toggle.setOnClickListener(v -> {
            if (RelayService.running) {
                stopService(new Intent(this, RelayService.class));
            } else {
                Intent i = new Intent(this, RelayService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            }
            handler.postDelayed(this::refreshToggle, 300);
        });
        root.addView(toggle);
        refreshToggle();
        Button export = new Button(this);
        export.setText("Export log");
        export.setOnClickListener(v -> {
            String log = RelayLog.readAll();
            if (log.length() > 200000) log = log.substring(log.length() - 200000);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_SUBJECT, "AdbRelay log");
            share.putExtra(Intent.EXTRA_TEXT, log);
            startActivity(Intent.createChooser(share, "Export log"));
        });
        root.addView(export);
        Button copy = new Button(this);
        copy.setText("Copy log");
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("AdbRelay log", RelayLog.readAll()));
            Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show();
        });
        root.addView(copy);
        Button update = new Button(this);
        update.setText("Check update");
        update.setOnClickListener(v -> checkUpdate(true));
        root.addView(update);
        Button report = new Button(this);
        report.setText("Report Issues");
        report.setOnClickListener(v -> {
            // Prefills the bug form fields (ids version/device in
            // .github/ISSUE_TEMPLATE/bug_report.yaml).
            String url = "https://github.com/xi-mobiles/adb-relay/issues/new"
                    + "?template=bug_report.yaml"
                    + "&version=" + Uri.encode(versionName())
                    + "&device=" + Uri.encode(Build.MANUFACTURER + " " + Build.MODEL
                            + ", Android " + Build.VERSION.RELEASE);
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception e) {
                Toast.makeText(this, "Could not open the issue form", Toast.LENGTH_LONG).show();
            }
        });
        root.addView(report);
        setContentView(root);
        handler.post(tick);
        checkUpdate(false);
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }
    private long currentVersionCode() {
        try {
            if (Build.VERSION.SDK_INT >= 28)
                return getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode();
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception e) { return 0; }
    }

    private void checkUpdate(boolean manual) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(
                    "https://github.com/xi-mobiles/adb-relay/releases/download/dev/update.json").openConnection();
                c.setConnectTimeout(10000); c.setReadTimeout(10000);
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
                    String line; while ((line = r.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                long latest = j.getLong("versionCode");
                String name = j.optString("versionName", "");
                String apkUrl = j.getString("apkUrl");
                long current = currentVersionCode();
                handler.post(() -> {
                    if (latest > current) {
                        new AlertDialog.Builder(this)
                            .setTitle("Update available")
                            .setMessage("AdbRelay " + name + " (build " + latest + ") is available. Current build " + current + ".")
                            .setPositiveButton("Download", (d, w) ->
                                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))))
                            .setNegativeButton("Later", null)
                            .show();
                    } else if (manual) {
                        Toast.makeText(this, "Already latest (build " + current + ")", Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                RelayLog.log("update", "check failed: " + e);
                if (manual) handler.post(() ->
                    Toast.makeText(this, "Check update failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void refreshToggle() {
        if (toggle != null) toggle.setText(RelayService.running ? "Stop relay" : "Start relay");
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refreshToggle();
            status.setText("Version: " + versionName() + " (build " + currentVersionCode() + ")"
                    + "\nWi-Fi IP: " + RelayService.detectWifiIp()
                    + "\nRunning: " + RelayService.running
                    + "\nBound ports: " + RelayService.boundCount
                    + "\nTarget: " + RelayService.targetIp
                    + "\nRange: 15000-45000 -> same port on Wi-Fi IP"
                    + "\nLast error: " + RelayLog.lastError);
            handler.postDelayed(this, 1000);
        }
    };

    @Override protected void onDestroy() {
        handler.removeCallbacks(tick);
        super.onDestroy();
    }
}
