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
    private static final String[] UPSTREAM = {"1.1.1.1", "8.8.8.8", "9.9.9.9"};
    /** With this many lookups unanswered in a row the block turns itself off so Smile Master keeps working. */
    private static final int GIVE_UP = 6;
    private static volatile boolean running;
    private static final java.util.concurrent.atomic.AtomicInteger queries = new java.util.concurrent.atomic.AtomicInteger(),
            blocked = new java.util.concurrent.atomic.AtomicInteger(), answered = new java.util.concurrent.atomic.AtomicInteger(),
            failed = new java.util.concurrent.atomic.AtomicInteger(), failedInRow = new java.util.concurrent.atomic.AtomicInteger();
    private static volatile String stopReason = "";
    private static final java.util.concurrent.atomic.AtomicInteger cached = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger bySystem = new java.util.concurrent.atomic.AtomicInteger(),
            byPublic = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicLong waitedMillis = new java.util.concurrent.atomic.AtomicLong();
    private final FontBlockDns.Cache cache = new FontBlockDns.Cache();

    /** One lookup for the loading diagnostic: host name and timing only. */
    private static final class Lookup {
        final long at = android.os.SystemClock.elapsedRealtime();
        final String name;
        volatile String outcome = "대기 중";
        volatile long millis = -1;
        Lookup(String name) { this.name = name; }
    }
    private static final java.util.ArrayDeque<Lookup> lookupLog = new java.util.ArrayDeque<>();

    private static Lookup logLookup(String name, String outcome) {
        var lookup = new Lookup(name.toLowerCase(java.util.Locale.ROOT));
        if (outcome != null) { lookup.outcome = outcome; lookup.millis = 0; }
        synchronized (lookupLog) {
            lookupLog.addLast(lookup);
            while (lookupLog.size() > 300) lookupLog.removeFirst();
        }
        return lookup;
    }

    /** Lookups started between from and to (elapsedRealtime; -1 for no bound), newest last. */
    static String recentLookups(int limit, long from, long to) {
        var picked = new java.util.ArrayList<Lookup>();
        synchronized (lookupLog) {
            for (var lookup : lookupLog)
                if ((from < 0 || lookup.at >= from) && (to < 0 || lookup.at <= to)) picked.add(lookup);
        }
        if (picked.isEmpty()) return "  (없음)";
        var out = new StringBuilder();
        long base = from >= 0 ? from + 2_000 : picked.get(0).at;
        int skip = Math.max(0, picked.size() - limit);
        if (skip > 0) out.append("  … 앞의 ").append(skip).append("건 생략\n");
        for (int i = skip; i < picked.size(); i++) {
            var lookup = picked.get(i);
            out.append(String.format(java.util.Locale.KOREA, "  %+.1f초 %s · %s", (lookup.at - base) / 1000.0, lookup.name,
                    lookup.outcome)).append(lookup.millis > 0 ? " " + lookup.millis + "ms" : "");
            if (i < picked.size() - 1) out.append('\n');
        }
        return out.toString();
    }
    private ParcelFileDescriptor tun;
    private Thread reader;
    private ExecutorService lookups;

    static boolean running() { return running; }

    /** Counts since the block last started, for the switch's status line. No names are kept. */
    static String status() {
        if (!running) return stopReason.isEmpty() ? "꺼짐" : "꺼짐 · " + stopReason;
        int asked = answered.get();
        return "작동 중 · 조회 " + queries.get() + " · 차단 " + blocked.get() + " · 기억 " + cached.get()
                + " · 응답 " + asked + (asked > 0 ? " (평균 " + waitedMillis.get() / asked + "ms)" : "")
                + " · 실패 " + failed.get() + "\n먼저 답한 곳 · 휴대폰 DNS " + bySystem.get() + " · 공용 DNS " + byPublic.get();
    }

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
        stopReason = "";
        queries.set(0); blocked.set(0); answered.set(0); failed.set(0); failedInRow.set(0); cached.set(0); waitedMillis.set(0); bySystem.set(0); byPublic.set(0);
        // Six real workers: a core size of 0 would run every lookup one at a time behind slow ones.
        var pool = new ThreadPoolExecutor(6, 6, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(128),
                new ThreadPoolExecutor.DiscardPolicy());
        pool.allowCoreThreadTimeOut(true);
        lookups = pool;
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
                try {
                    var query = FontBlockDns.parse(buffer, length);
                    if (query == null) continue;
                    queries.incrementAndGet();
                    if (FontBlockDns.blocked(query.name())) {
                        blocked.incrementAndGet();
                        logLookup(query.name(), "차단");
                        byte[] refused = FontBlockDns.sinkhole(query.dns());
                        write(out, FontBlockDns.reply(query, refused, refused.length));
                        continue;
                    }
                    byte[] remembered = cache.get(query.dns(), System.currentTimeMillis());
                    if (remembered != null) {
                        cached.incrementAndGet();
                        logLookup(query.name(), "기억");
                        write(out, FontBlockDns.reply(query, remembered, remembered.length));
                        continue;
                    }
                    lookups.execute(() -> forward(out, query));
                } catch (RuntimeException oddPacket) {
                    // One unreadable packet must never stop every lookup.
                }
            }
        } catch (IOException | RuntimeException closed) {
            // The interface closed: switch turned off, consent revoked or another VPN took over.
        }
        // If the reader stops while the VPN is still up, Smile Master would lose all lookups: give up.
        if (running && descriptor == tun) giveUp("조회 처리가 멈춤");
    }

    private void giveUp(String reason) {
        stopReason = reason;
        AddonState.preferences(this).edit().putBoolean(ENABLED, false).apply();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            close();
            stopSelf();
            android.widget.Toast.makeText(this, "구글 글꼴 차단을 껐어요 · " + reason, android.widget.Toast.LENGTH_LONG).show();
        });
    }

    private void write(FileOutputStream out, byte[] packet) {
        synchronized (out) {
            try { out.write(packet); } catch (IOException ignored) { }
        }
    }

    private void forward(FileOutputStream out, FontBlockDns.Query query) {
        long started = android.os.SystemClock.elapsedRealtime();
        var logged = logLookup(query.name(), null);
        byte[] answer = lookup(query.dns());
        logged.millis = android.os.SystemClock.elapsedRealtime() - started;
        logged.outcome = answer == null ? "실패" : (answer.length > 3 && (answer[3] & 0x0F) == 3) ? "없는 주소" : "응답";
        if (answer == null) {
            failed.incrementAndGet();
            if (failedInRow.incrementAndGet() >= GIVE_UP && running) giveUp("인터넷 주소 조회에 연속 실패");
            return;
        }
        waitedMillis.addAndGet(android.os.SystemClock.elapsedRealtime() - started);
        answered.incrementAndGet();
        failedInRow.set(0);
        cache.put(query.dns(), answer, answer.length, System.currentTimeMillis());
        write(out, FontBlockDns.reply(query, answer, answer.length));
    }

    /** The answer from the phone's resolver, else a public one; null when none answered. */
    /**
     * Asks the phone's own resolver on the real network and the public resolvers at the same time and
     * takes the first answer, so one slow or silent path never makes Smile Master wait for its timeout.
     */
    private byte[] lookup(byte[] dns) {
        var result = new java.util.concurrent.atomic.AtomicReference<byte[]>();
        var won = new java.util.concurrent.atomic.AtomicReference<String>();
        var cancel = new android.os.CancellationSignal();
        if (android.os.Build.VERSION.SDK_INT >= 29) systemLookup(dns, result, won, cancel);
        long deadline = android.os.SystemClock.elapsedRealtime() + 3_000;
        try (var socket = new DatagramSocket()) {
            if (protect(socket)) {
                for (String server : UPSTREAM) {
                    try { socket.send(new DatagramPacket(dns, dns.length, InetAddress.getByName(server), 53)); }
                    catch (IOException | RuntimeException ignored) { }
                }
            }
            byte[] answer = new byte[4_096];
            var packet = new DatagramPacket(answer, answer.length);
            socket.setSoTimeout(30);
            while (result.get() == null && android.os.SystemClock.elapsedRealtime() < deadline) {
                try {
                    socket.receive(packet);
                    if (FontBlockDns.answers(dns, answer, packet.getLength())
                            && result.compareAndSet(null, java.util.Arrays.copyOf(answer, packet.getLength())))
                        won.set("public");
                } catch (java.net.SocketTimeoutException waiting) {
                    // Check whether the phone's resolver answered meanwhile.
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall back to waiting for the phone's resolver alone.
            while (result.get() == null && android.os.SystemClock.elapsedRealtime() < deadline) {
                try { Thread.sleep(30); } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); break; }
            }
        }
        if (result.get() == null) cancel.cancel();
        if ("system".equals(won.get())) bySystem.incrementAndGet();
        else if ("public".equals(won.get())) byPublic.incrementAndGet();
        return result.get();
    }

    /** The real network this app uses (Smile Master's VPN is not it), never a VPN. */
    private android.net.Network underlying() {
        var connectivity = getSystemService(android.net.ConnectivityManager.class);
        if (connectivity == null) return null;
        var active = connectivity.getActiveNetwork();
        if (usable(connectivity, active)) return active;
        for (var network : connectivity.getAllNetworks()) if (usable(connectivity, network)) return network;
        return null;
    }

    private static boolean usable(android.net.ConnectivityManager connectivity, android.net.Network network) {
        if (network == null) return false;
        var caps = connectivity.getNetworkCapabilities(network);
        return caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN);
    }

    @android.annotation.TargetApi(29)
    private void systemLookup(byte[] dns, java.util.concurrent.atomic.AtomicReference<byte[]> result,
                              java.util.concurrent.atomic.AtomicReference<String> won, android.os.CancellationSignal cancel) {
        try {
            var network = underlying();
            if (network == null) return;
            android.net.DnsResolver.getInstance().rawQuery(network, dns, android.net.DnsResolver.FLAG_EMPTY,
                    Runnable::run, cancel, new android.net.DnsResolver.Callback<byte[]>() {
                        @Override public void onAnswer(byte[] answer, int rcode) {
                            if (answer != null && FontBlockDns.answers(dns, answer, answer.length)
                                    && result.compareAndSet(null, answer)) won.set("system");
                        }
                        @Override public void onError(android.net.DnsResolver.DnsException error) { }
                    });
        } catch (RuntimeException unavailable) {
            // The public resolvers still run.
        }
    }

    @Override public void onRevoke() {
        // Another VPN (for example Tailscale) took over, or the driver revoked consent in settings.
        AddonState.preferences(this).edit().putBoolean(ENABLED, false).apply();
        stopReason = "다른 VPN이 켜짐";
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
