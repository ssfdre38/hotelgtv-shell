package com.hotelgtv.shell;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class HotelApiClient {

    public static final class ServerCommand {
        public String id = "";
        public String type = "";
        public String payload = "";
    }

    public static final class HeartbeatResult {
        public boolean ok;
        public long configVersion;
        public List<ServerCommand> commands = new ArrayList<>();
    }

    public static final class SyncResult {
        public boolean ok;
        public HotelConfig config;
        public Bitmap qrBitmap;
        public Bitmap wallpaperBitmap;
        public Bitmap logoBitmap;
        public boolean hasWallpaper;
        public boolean hasLogo;
        public String error;
    }

    public static final class DiscoveryResult {
        public boolean found;
        public String serverUrl = "";
        public String hotelName = "";
    }

    public static DiscoveryResult discoverServerOnLan() {
        DiscoveryResult res = new DiscoveryResult();
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket();
            sock.setBroadcast(true);
            sock.setSoTimeout(1800);

            byte[] probe = "HOTELGTV_DISCOVER".getBytes(StandardCharsets.UTF_8);
            List<InetAddress> targets = new ArrayList<>();
            targets.add(InetAddress.getByName("255.255.255.255"));

            // Also send to subnet-directed broadcast addresses (needed on some Wi-Fi / Ethernet routers)
            try {
                Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
                if (ifaces != null) {
                    for (NetworkInterface ni : Collections.list(ifaces)) {
                        if (!ni.isUp() || ni.isLoopback()) continue;
                        for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                            InetAddress bc = ia.getBroadcast();
                            if (bc != null && !targets.contains(bc)) {
                                targets.add(bc);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }

            for (InetAddress target : targets) {
                try {
                    sock.send(new DatagramPacket(probe, probe.length, target, 5081));
                } catch (Throwable ignored) {
                }
            }

            byte[] buf = new byte[1024];
            DatagramPacket resp = new DatagramPacket(buf, buf.length);
            sock.receive(resp);
            String json = new String(resp.getData(), 0, resp.getLength(), StandardCharsets.UTF_8).trim();
            JSONObject o = new JSONObject(json);
            String url = o.optString("serverUrl", "").trim();
            if (!url.isEmpty()) {
                res.found = true;
                res.serverUrl = url;
                res.hotelName = o.optString("hotelName", "");
            }
        } catch (Throwable ignored) {
        } finally {
            if (sock != null) {
                try { sock.close(); } catch (Throwable ignored) {}
            }
        }
        return res;
    }

    public static SyncResult fetchConfigAndQr(Context ctx) {
        SyncResult res = new SyncResult();
        String baseUrl = HotelConfig.getServerUrl(ctx);
        String room = HotelConfig.getRoomNumber(ctx);
        try {
            String url = baseUrl + "/api/tv/config?room=" + URLEncoder.encode(room, "UTF-8");
            String body = httpGetString(url, 3500);
            if (body == null || body.isEmpty()) {
                res.error = "Empty response";
                return res;
            }
            HotelConfig.saveCachedJson(ctx, body);
            HotelConfig cfg = HotelConfig.parse(body, room);
            res.config = cfg;
            res.ok = true;

            // Fetch scannable Wi-Fi QR PNG generated by C# server
            try {
                String qrPath = cfg.wifiQrPath;
                if (qrPath == null || qrPath.isEmpty()) qrPath = "/api/wifi-qr.png";
                String qrUrl = qrPath.startsWith("http") ? qrPath : (baseUrl + qrPath);
                res.qrBitmap = httpGetBitmapScaled(qrUrl, 400, 400, 3500);
            } catch (Throwable ignored) {
            }

            // Fetch uploaded property wallpaper if configured
            if (cfg.wallpaperPath != null && !cfg.wallpaperPath.isEmpty()) {
                res.hasWallpaper = true;
                try {
                    String wpUrl = cfg.wallpaperPath.startsWith("http") ? cfg.wallpaperPath : (baseUrl + cfg.wallpaperPath);
                    res.wallpaperBitmap = httpGetBitmapScaled(wpUrl, 1280, 720, 6000);
                } catch (Throwable ignored) {
                }
            }

            // Fetch uploaded property logo if configured
            if (cfg.logoPath != null && !cfg.logoPath.isEmpty()) {
                res.hasLogo = true;
                try {
                    String logoUrl = cfg.logoPath.startsWith("http") ? cfg.logoPath : (baseUrl + cfg.logoPath);
                    res.logoBitmap = httpGetBitmapScaled(logoUrl, 256, 256, 4000);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            res.error = t.getMessage();
        }
        return res;
    }

    public static HeartbeatResult sendHeartbeat(Context ctx) {
        HeartbeatResult res = new HeartbeatResult();
        String baseUrl = HotelConfig.getServerUrl(ctx);
        String room = HotelConfig.getRoomNumber(ctx);
        try {
            JSONObject body = new JSONObject();
            body.put("deviceId", getDeviceId(ctx));
            body.put("roomNumber", room);
            body.put("deviceModel", Build.MODEL != null ? Build.MODEL : "Android TV");
            body.put("ipAddress", getLocalIp(ctx));
            body.put("androidVersion", Build.VERSION.RELEASE);
            body.put("ramUsedPct", getRamUsedPct(ctx));
            body.put("diskFreeGb", getDiskFreeGb());
            body.put("uptime", getUptimeStr());
            body.put("appVersion", "1.1.0");
            body.put("installedApps", collectInstalledApps(ctx));

            String resp = httpPostJson(baseUrl + "/api/tv/heartbeat", body.toString(), 3000);
            if (resp != null && !resp.isEmpty()) {
                JSONObject o = new JSONObject(resp);
                res.ok = o.optBoolean("ok", true);
                res.configVersion = o.optLong("configVersion", 0);
                JSONArray arr = o.optJSONArray("commands");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject co = arr.optJSONObject(i);
                        if (co == null) continue;
                        ServerCommand sc = new ServerCommand();
                        sc.id = co.optString("id", "");
                        sc.type = co.optString("type", "");
                        sc.payload = co.optString("payload", "");
                        res.commands.add(sc);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return res;
    }

    public static void dismissRoomMessage(Context ctx) {
        try {
            String url = HotelConfig.getServerUrl(ctx) + "/api/rooms/"
                    + URLEncoder.encode(HotelConfig.getRoomNumber(ctx), "UTF-8") + "/dismiss-message";
            httpPostJson(url, "{}", 2500);
        } catch (Throwable ignored) {
        }
    }

    public static void triggerRoomCheckout(Context ctx) {
        try {
            String url = HotelConfig.getServerUrl(ctx) + "/api/rooms/"
                    + URLEncoder.encode(HotelConfig.getRoomNumber(ctx), "UTF-8") + "/checkout";
            httpPostJson(url, "{}", 2500);
        } catch (Throwable ignored) {
        }
    }

    public static boolean sendHousekeepingStatus(Context ctx, String status, String note) {
        try {
            String url = HotelConfig.getServerUrl(ctx) + "/api/rooms/"
                    + URLEncoder.encode(HotelConfig.getRoomNumber(ctx), "UTF-8") + "/housekeeping";
            JSONObject body = new JSONObject();
            body.put("status", status);
            body.put("note", note != null ? note : "");
            httpPostJson(url, body.toString(), 3000);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String httpGetString(String urlStr, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestMethod("GET");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                return sb.toString();
            }
        } finally {
            conn.disconnect();
        }
    }

    private static JSONArray collectInstalledApps(Context ctx) {
        JSONArray arr = new JSONArray();
        try {
            PackageManager pm = ctx.getPackageManager();
            String selfPkg = ctx.getPackageName();
            Map<String, ResolveInfo> found = new LinkedHashMap<>();

            for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                Intent q = new Intent(Intent.ACTION_MAIN);
                q.addCategory(cat);
                List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
                if (list == null) continue;
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (selfPkg.equals(pkg)) continue;
                    if (!found.containsKey(pkg)) found.put(pkg, ri);
                }
            }

            for (ResolveInfo ri : found.values()) {
                String pkg = ri.activityInfo.packageName;
                CharSequence lblSeq = ri.loadLabel(pm);
                String label = (lblSeq != null && lblSeq.length() > 0) ? lblSeq.toString().trim() : pkg;
                ApplicationInfo ai = ri.activityInfo.applicationInfo;
                boolean isSys = ai != null && (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;

                JSONObject item = new JSONObject();
                item.put("packageName", pkg);
                item.put("label", label);
                item.put("isSystem", isSys);
                arr.put(item);
            }
        } catch (Throwable ignored) {
        }
        return arr;
    }

    private static Bitmap httpGetBitmapScaled(String urlStr, int reqW, int reqH, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestMethod("GET");
        try {
            if (conn.getResponseCode() != 200) return null;
            byte[] raw;
            try (InputStream is = conn.getInputStream();
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                raw = bos.toByteArray();
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, bounds);

            int sample = 1;
            while (bounds.outWidth / sample > reqW * 2 || bounds.outHeight / sample > reqH * 2) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
        } finally {
            conn.disconnect();
        }
    }

    private static String httpPostJson(String urlStr, String json, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        try {
            byte[] data = json.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(data);
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                return sb.toString();
            }
        } finally {
            conn.disconnect();
        }
    }

    public static String getDeviceId(Context ctx) {
        try {
            String id = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (id != null && !id.isEmpty()) return id;
        } catch (Throwable ignored) {
        }
        return "tv-" + Build.DEVICE;
    }

    public static String getLocalIp(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                Network n = cm.getActiveNetwork();
                if (n != null) {
                    LinkProperties lp = cm.getLinkProperties(n);
                    if (lp != null) {
                        for (LinkAddress la : lp.getLinkAddresses()) {
                            InetAddress a = la.getAddress();
                            if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                                return a.getHostAddress();
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            if (ifaces != null) {
                for (NetworkInterface ni : Collections.list(ifaces)) {
                    if (!ni.isUp() || ni.isLoopback()) continue;
                    for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                        if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                            return addr.getHostAddress();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "Local";
    }

    public static int getRamUsedPct(Context ctx) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                if (mi.totalMem > 0) {
                    return (int) Math.round(((mi.totalMem - mi.availMem) * 100.0) / mi.totalMem);
                }
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    public static String getDiskFreeGb() {
        try {
            StatFs st = new StatFs(Environment.getDataDirectory().getPath());
            double gb = st.getAvailableBytes() / (1024.0 * 1024.0 * 1024.0);
            return String.format(Locale.US, "%.2f GB", gb);
        } catch (Throwable ignored) {
            return "--";
        }
    }

    public static String getUptimeStr() {
        long s = SystemClock.elapsedRealtime() / 1000L;
        long h = s / 3600;
        long m = (s % 3600) / 60;
        return h > 0 ? String.format(Locale.US, "%dh %dm", h, m) : String.format(Locale.US, "%dm", Math.max(1, m));
    }
}
