package com.xi.adbrelay;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class RelayLog {
    public static volatile String lastError = "-";
    private static File file;
    private static boolean handlerInstalled = false;
    private static final long CAP = 1024 * 1024;

    private RelayLog() {}

    public static synchronized void init(Context ctx) {
        if (file == null) file = new File(ctx.getFilesDir(), "relay.log");
        installHandler(ctx);
    }

    private static void installHandler(Context ctx) {
        if (handlerInstalled) return;
        handlerInstalled = true;
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            log("CRASH", "thread=" + thread.getName()
                    + " device=" + Build.MANUFACTURER + " " + Build.MODEL
                    + " android=" + Build.VERSION.RELEASE + " sdk=" + Build.VERSION.SDK_INT
                    + "\n" + sw);
            if (prev != null) prev.uncaughtException(thread, e);
        });
    }

    public static synchronized void log(String tag, String msg) {
        if ("ERROR".equals(tag) || "CRASH".equals(tag)) {
            String first = msg == null ? "" : msg.split("\n", 2)[0];
            lastError = tag + ": " + first;
        }
        if (file == null) return;
        try {
            rotateIfNeeded();
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
            String line = ts + " " + tag + " " + msg + "\n";
            try (FileOutputStream out = new FileOutputStream(file, true)) {
                out.write(line.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}
    }

    public static void error(String where, int port, Throwable e) {
        log("ERROR", where + " port=" + port + " " + e.getClass().getSimpleName() + ": " + e.getMessage());
    }

    private static void rotateIfNeeded() {
        try {
            if (file == null || !file.exists() || file.length() <= CAP) return;
            byte[] all = readAllBytes();
            int keep = (int) (CAP / 2);
            int start = Math.max(0, all.length - keep);
            try (FileOutputStream out = new FileOutputStream(file, false)) {
                out.write(all, start, all.length - start);
            }
        } catch (Exception ignored) {}
    }

    private static byte[] readAllBytes() throws Exception {
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[(int) Math.min(file.length(), CAP + 65536)];
            int n = 0, r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            if (n == buf.length) return buf;
            byte[] exact = new byte[n];
            System.arraycopy(buf, 0, exact, 0, n);
            return exact;
        }
    }

    public static synchronized String readAll() {
        if (file == null || !file.exists()) return "(log empty)";
        try {
            String s = new String(readAllBytes(), StandardCharsets.UTF_8);
            return s.isEmpty() ? "(log empty)" : s;
        } catch (Exception e) {
            return "(log read failed: " + e.getMessage() + ")";
        }
    }
}
