package com.hotelgtv.shell;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class HotelConfig {

    public static final String PREFS = "hotelgtv_prefs";
    public static final String KEY_SERVER_URL = "server_url";
    public static final String KEY_ROOM_NUM = "room_number";
    public static final String KEY_CACHED_JSON = "cached_config_json";
    public static final String KEY_LOCAL_PIN_HASH = "local_pin_hash";
    public static final String KEY_LOCAL_PIN_LEN = "local_pin_len";
    public static final String DEFAULT_SERVER_URL = "http://127.0.0.1:5080";
    public static final String DEFAULT_ROOM = "204";

    private static final Set<String> WEAK_PINS = new HashSet<>(Arrays.asList(
            "0000", "1111", "1234", "2222", "3333", "4321", "4444", "5555",
            "6666", "7777", "8888", "9999", "000000", "111111", "123456", "654321"
    ));

    public static final class InfoCard {
        public String title = "";
        public String subtitle = "";
        public String body = "";
    }

    public static final class GuestNotice {
        public String id = "";
        public String title = "";
        public String body = "";
    }

    public String hotelName = "THE GRANDVIEW INN";
    public String tagline = "Boutique Hospitality & Suites";
    public String accentHex = "#D4A853";
    public int accentColor = Color.parseColor("#D4A853");
    public String roomNumber = DEFAULT_ROOM;
    public String guestName = "";
    public String welcomeHeadline = "Welcome to your stay — Room 204";
    public String announcement = "Complimentary Wi-Fi and curated streaming apps ready for your stay.";
    public String checkoutTime = "11:00 AM";
    public String frontDeskPhone = "Dial 0";
    public String wifiSsid = "Grandview-Guest";
    public String wifiPassword = "Relax2026";
    public String wifiQrPath = "/api/wifi-qr.png";
    public String wallpaperPath = "";
    public String logoPath = "";
    public String staffPinHash = "";
    public int staffPinLength = 6;
    public long configVersion = 0;
    public List<String> approvedApps = new ArrayList<>(Arrays.asList(
            "org.jellyfin.androidtv",
            "com.google.android.youtube.tv",
            "com.disney.disneyplus",
            "com.amazon.amazonvideo.livingroom",
            "com.watchvelocity.android",
            "com.netflix.ninja",
            "com.plexapp.android"
    ));
    public List<InfoCard> infoCards = new ArrayList<>();
    public GuestNotice activeMessage = null;

    public static HotelConfig createFallback(String room) {
        HotelConfig c = new HotelConfig();
        c.roomNumber = room;
        c.welcomeHeadline = "Welcome to your stay — Room " + room;
        InfoCard ic = new InfoCard();
        ic.title = "Hotel Information";
        ic.subtitle = "Offline Mode";
        ic.body = "Connect this TV to the property HotelGTV Server in the Staff Console (PIN) to load live branding, amenities, and room check-in data.";
        c.infoCards.add(ic);
        return c;
    }

    public static HotelConfig parse(String jsonStr, String fallbackRoom) {
        HotelConfig c = createFallback(fallbackRoom);
        try {
            JSONObject o = new JSONObject(jsonStr);
            c.hotelName = o.optString("hotelName", c.hotelName);
            c.tagline = o.optString("tagline", c.tagline);
            c.accentHex = o.optString("accentColor", c.accentHex);
            try {
                c.accentColor = Color.parseColor(c.accentHex);
            } catch (Throwable ignored) {
                c.accentColor = Color.parseColor("#D4A853");
            }
            c.roomNumber = o.optString("roomNumber", fallbackRoom);
            c.guestName = o.optString("guestName", "");
            c.welcomeHeadline = o.optString("welcomeHeadline", c.welcomeHeadline);
            c.announcement = o.optString("announcement", c.announcement);
            c.checkoutTime = o.optString("checkoutTime", c.checkoutTime);
            c.frontDeskPhone = o.optString("frontDeskPhone", c.frontDeskPhone);
            c.wifiSsid = o.optString("wifiSsid", c.wifiSsid);
            c.wifiPassword = o.optString("wifiPassword", c.wifiPassword);
            c.wifiQrPath = o.optString("wifiQrPath", "/api/wifi-qr.png");
            c.wallpaperPath = o.optString("wallpaperPath", "");
            c.logoPath = o.optString("logoPath", "");
            c.staffPinHash = o.optString("staffPinHash", "").trim().toLowerCase();
            c.staffPinLength = Math.max(4, Math.min(8, o.optInt("staffPinLength", 6)));
            c.configVersion = o.optLong("configVersion", 1);

            JSONArray appsArr = o.optJSONArray("approvedApps");
            if (appsArr != null && appsArr.length() > 0) {
                c.approvedApps = new ArrayList<>();
                for (int i = 0; i < appsArr.length(); i++) {
                    String pkg = appsArr.optString(i, "").trim();
                    if (!pkg.isEmpty()) c.approvedApps.add(pkg);
                }
            }

            JSONArray cardsArr = o.optJSONArray("infoCards");
            if (cardsArr != null) {
                c.infoCards = new ArrayList<>();
                for (int i = 0; i < cardsArr.length(); i++) {
                    JSONObject item = cardsArr.optJSONObject(i);
                    if (item == null) continue;
                    InfoCard card = new InfoCard();
                    card.title = item.optString("title", "");
                    card.subtitle = item.optString("subtitle", "");
                    card.body = item.optString("body", "");
                    c.infoCards.add(card);
                }
            }

            JSONObject msgObj = o.optJSONObject("activeMessage");
            if (msgObj != null && !msgObj.optString("body", "").isEmpty()) {
                GuestNotice gn = new GuestNotice();
                gn.id = msgObj.optString("id", "");
                gn.title = msgObj.optString("title", "Front Desk Notice");
                gn.body = msgObj.optString("body", "");
                c.activeMessage = gn;
            } else {
                c.activeMessage = null;
            }
        } catch (Throwable ignored) {
        }
        return c;
    }

    public static String getServerUrl(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String url = sp.getString(KEY_SERVER_URL, DEFAULT_SERVER_URL);
        if (url == null || url.trim().isEmpty()) return DEFAULT_SERVER_URL;
        url = url.trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url;
    }

    public static void setServerUrl(Context ctx, String url) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_SERVER_URL, url.trim()).apply();
    }

    public static String getRoomNumber(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String r = sp.getString(KEY_ROOM_NUM, DEFAULT_ROOM);
        return (r == null || r.trim().isEmpty()) ? DEFAULT_ROOM : r.trim();
    }

    public static void setRoomNumber(Context ctx, String room) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_ROOM_NUM, room.trim()).apply();
    }

    public static void saveCachedJson(Context ctx, String json) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_CACHED_JSON, json).apply();
    }

    public static HotelConfig loadCached(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String room = getRoomNumber(ctx);
        String cached = sp.getString(KEY_CACHED_JSON, null);
        if (cached != null && !cached.isEmpty()) {
            return parse(cached, room);
        }
        return createFallback(room);
    }

    public static boolean isWeakPin(String pin) {
        return pin == null || WEAK_PINS.contains(pin.trim());
    }

    public static String sha256Pin(String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(("hotelgtv:" + pin.trim()).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static void saveLocalCustomPin(Context ctx, String pin) {
        String p = pin.trim();
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LOCAL_PIN_HASH, sha256Pin(p))
                .putInt(KEY_LOCAL_PIN_LEN, p.length())
                .apply();
    }

    public String getActivePinHash(Context ctx) {
        if (staffPinHash != null && !staffPinHash.isEmpty()) {
            return staffPinHash;
        }
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LOCAL_PIN_HASH, "");
    }

    public int getActivePinLength(Context ctx) {
        if (staffPinHash != null && !staffPinHash.isEmpty()) {
            return Math.max(4, Math.min(8, staffPinLength));
        }
        return Math.max(4, Math.min(8,
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LOCAL_PIN_LEN, 6)));
    }

    public boolean hasConfiguredPin(Context ctx) {
        String h = getActivePinHash(ctx);
        return h != null && !h.isEmpty();
    }

    public boolean verifyPin(Context ctx, String entered) {
        String expected = getActivePinHash(ctx);
        if (expected == null || expected.isEmpty() || entered == null) return false;
        return expected.equalsIgnoreCase(sha256Pin(entered));
    }
}
