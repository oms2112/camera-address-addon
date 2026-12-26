package org.delivery.overlaytest;

import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.system.OsConstants;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 글꼴 차단: a VPN for Smile Master alone that carries only its DNS lookups. Google Fonts names get
 * NXDOMAIN so its pages stop waiting for the font download; every other lookup is forwarded to a
 * public resolver. No other traffic and no other app passes through it.
 */
public final class FontBlockVpnService extends VpnService {
    static final String ENABLED = "font_block_enabled";
    private static final String STOP = "org.delivery.overlaytest.FONT_BLOCK_STOP";
    private static final String ADDRESS = "10.111.222.1", DNS = "10.111.222.2";
    private static final String[] UPSTREAM = {"1.1.1.1", "8.8.8.8"};
    private static volatile boolean running;
    private ParcelFileDescriptor tun;
    private Thread reader;
    private ExecutorService lookups;

    static boolean running() { return running; }

    static void start(Context context) {
        context.startService(new Intent(context, FontBlockVpnService.class));
    }

    static void stop(Context context) {
        context.startService(new Intent(context, FontBlockVpnService.class).setAction(STOP));
    }

    /** After boot or an update: only when the switch is on and the VPN consent still stands. */
    static void restore(Context context) {
        if (AddonState.preferences(context).getBoolean(ENABLED, false) && VpnService.prepare(context) == null) {
            try { start(context); } catch (RuntimeException ignored) { }
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            close();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (tun == null && !open()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private boolean open() {
        try {
            var builder = new Builder()
                    .setSession("스마일 마스터 글꼴 차단")
                    .setMtu(1500)
                    .addAddress(ADDRESS, 32)
                    .addDnsServer(DNS)
                    .addRoute(DNS, 32)
                    .addAllowedApplication(DeliveryService.MALPS)
                    .setBlocking(true);
            // Only the DNS address is routed; IPv6 and all other IPv4 stay on the normal network.
            builder.allowFamily(OsConstants.AF_INET6);
            if (android.os.Build.VERSION.SDK_INT >= 29) builder.setMetered(false);
            tun = builder.establish();
        } catch (Exception failure) {
            tun = null;
        }
        if (tun == null) {
            // Smile Master missing or the VPN refused: the switch must not claim it is on.
            AddonState.preferences(this).edit().putBoolean(ENABLED, false).apply();
            return false;
        }
        running = true;
        lookups = new ThreadPoolExecutor(0, 6, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(64),
                new ThreadPoolExecutor.DiscardPolicy());
        var descriptor = tun;
        reader = new Thread(() -> loop(descriptor), "font-block-dns");
        reader.start();
        return true;
    }

    private void loop(ParcelFileDescriptor descriptor) {
        try (var in = new FileInputStream(descriptor.getFileDescriptor());
             var out = new FileOutputStream(descriptor.getFileDescriptor())) {
            byte[] buffer = new byte[32_767];
            while (!Thread.currentThread().isInterrupted()) {
                int length = in.read(buffer);
                if (length <= 0) continue;
                var query = FontBlockDns.parse(buffer, length);
                if (query == null) continue;
                if (FontBlockDns.blocked(query.name())) {
                    byte[] refused = FontBlockDns.nxdomain(query.dns());
                    write(out, FontBlockDns.reply(query, refused, refused.length));
                    continue;
                }
                lookups.execute(() -> forward(out, query));
            }
        } catch (IOException | RuntimeException ignored) {
            // The interface closed: switch turned off, consent revoked or another VPN took over.
        }
    }

    private void write(FileOutputStream out, byte[] packet) {
        synchronized (out) {
            try { out.write(packet); } catch (IOException ignored) { }
        }
    }

    private void forward(FileOutputStream out, FontBlockDns.Query query) {
        for (String server : UPSTREAM) {
            try (var socket = new DatagramSocket()) {
                if (!protect(socket)) return;
                socket.setSoTimeout(2_500);
                socket.send(new DatagramPacket(query.dns(), query.dns().length, InetAddress.getByName(server), 53));
                byte[] answer = new byte[4_096];
                var packet = new DatagramPacket(answer, answer.length);
                socket.receive(packet);
                if (!FontBlockDns.answers(query.dns(), answer, packet.getLength())) continue;
                write(out, FontBlockDns.reply(query, answer, packet.getLength()));
                return;
            } catch (IOException | RuntimeException ignored) {
                // Try the next resolver; with none the app's own retry handles it.
            }
        }
    }

    @Override public void onRevoke() {
        // Another VPN (for example Tailscale) took over, or the driver revoked consent in settings.
        AddonState.preferences(this).edit().putBoolean(ENABLED, false).apply();
        close();
        stopSelf();
    }

    @Override public void onDestroy() {
        close();
        super.onDestroy();
    }

    private void close() {
        running = false;
        if (reader != null) reader.interrupt();
        reader = null;
        if (lookups != null) lookups.shutdownNow();
        lookups = null;
        if (tun != null) {
            try { tun.close(); } catch (IOException ignored) { }
        }
        tun = null;
    }
}
