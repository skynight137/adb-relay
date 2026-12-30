package com.xi.adbrelay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public class RelayService extends Service {
    public static volatile boolean running = false;
    public static volatile int boundCount = 0;
    public static volatile String targetIp = "127.0.0.1";

    private Thread thread;
    private volatile Selector selector;

    public static String detectWifiIp() {
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                String name = ni.getName();
                if (!name.startsWith("wlan")) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return "127.0.0.1";
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        RelayLog.init(this);
        if (running) return START_STICKY;
        targetIp = detectWifiIp();
        RelayLog.log("START", "target=" + targetIp + " range=15000-45000");
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("relay", "AdbRelay", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "relay")
                .setContentTitle("AdbRelay running")
                .setContentText("Forwarding 15000-45000 -> " + targetIp)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(1, n);
        }
        running = true;
        thread = new Thread(this::loop, "relay");
        thread.start();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        RelayLog.log("STOP", "bound=" + boundCount + " target=" + targetIp);
        running = false;
        Selector s = selector;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) {}
        }
        boundCount = 0;
        super.onDestroy();
    }

    private void loop() {
        Map<SocketChannel, SocketChannel> pairs = new HashMap<>();
        ByteBuffer buf = ByteBuffer.allocate(65536);
        try {
            selector = Selector.open();
            int bound = 0;
            for (int port = 15000; port <= 45000; port++) {
                try {
                    ServerSocketChannel ssc = ServerSocketChannel.open();
                    ssc.configureBlocking(false);
                    ssc.socket().setReuseAddress(true);
                    ssc.bind(new InetSocketAddress("0.0.0.0", port));
                    ssc.register(selector, SelectionKey.OP_ACCEPT, port);
                    bound++;
                } catch (IOException ignored) {}
            }
            boundCount = bound;
            RelayLog.log("BOUND", "count=" + bound + " target=" + targetIp);
            while (running) {
                selector.select(5000);
                Iterator<SelectionKey> it = selector.selectedKeys().iterator();
                while (it.hasNext()) {
                    SelectionKey key = it.next();
                    it.remove();
                    if (!key.isValid()) continue;
                    try {
                        if (key.isAcceptable()) {
                            int port = (Integer) key.attachment();
                            SocketChannel client = ((ServerSocketChannel) key.channel()).accept();
                            if (client == null) continue;
                            client.configureBlocking(false);
                            SocketChannel upstream = SocketChannel.open();
                            upstream.configureBlocking(false);
                            boolean connected;
                            try {
                                connected = upstream.connect(new InetSocketAddress(targetIp, port));
                            } catch (IOException e) {
                                RelayLog.error("connect-start", port, e);
                                try { client.close(); } catch (IOException ignored) {}
                                try { upstream.close(); } catch (IOException ignored) {}
                                continue;
                            }
                            pairs.put(client, upstream);
                            pairs.put(upstream, client);
                            if (connected) {
                                client.register(selector, SelectionKey.OP_READ, port);
                                upstream.register(selector, SelectionKey.OP_READ, port);
                            } else {
                                // Hold client reads until upstream connect completes;
                                // writing earlier throws NotYetConnectedException.
                                client.register(selector, 0, port);
                                upstream.register(selector, SelectionKey.OP_CONNECT, port);
                            }
                        } else if (key.isConnectable()) {
                            SocketChannel ch = (SocketChannel) key.channel();
                            boolean done;
                            try { done = ch.finishConnect(); }
                            catch (IOException | RuntimeException e) { RelayLog.error("finishConnect", portOf(key), e); closePair(pairs, ch); continue; }
                            if (!done) continue;
                            key.interestOps(SelectionKey.OP_READ);
                            SocketChannel peer = pairs.get(ch);
                            if (peer != null) {
                                SelectionKey peerKey = peer.keyFor(selector);
                                if (peerKey != null && peerKey.isValid()) {
                                    peerKey.interestOps(SelectionKey.OP_READ);
                                }
                            }
                        } else if (key.isReadable()) {
                            SocketChannel ch = (SocketChannel) key.channel();
                            SocketChannel peer = pairs.get(ch);
                            buf.clear();
                            int read;
                            try { read = ch.read(buf); } catch (IOException e) { read = -1; }
                            if (read < 0 || peer == null || !peer.isConnected()) { closePair(pairs, ch); continue; }
                            buf.flip();
                            while (buf.hasRemaining()) {
                                try { if (peer.write(buf) == 0) break; }
                                catch (IOException | RuntimeException e) { RelayLog.error("write", portOf(key), e); closePair(pairs, ch); break; }
                            }
                        }
                    } catch (IOException | RuntimeException ignored) {}
                }
            }
        } catch (IOException | RuntimeException ignored) {
        } finally {
            boundCount = 0;
        }
    }

    private int portOf(SelectionKey key) {
        Object a = key.attachment();
        return a instanceof Integer ? (Integer) a : -1;
    }

    private void closePair(Map<SocketChannel, SocketChannel> pairs, SocketChannel ch) {
        SocketChannel peer = pairs.remove(ch);
        if (peer != null) pairs.remove(peer);
        try { ch.close(); } catch (IOException ignored) {}
        if (peer != null) { try { peer.close(); } catch (IOException ignored) {} }
    }
}
