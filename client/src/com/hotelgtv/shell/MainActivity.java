package com.hotelgtv.shell;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    public static final String EXTRA_PROVISION_ROOM = "hotel_room";
    public static final String EXTRA_PROVISION_SERVER = "hotel_server";
    public static final String EXTRA_PROVISION_PIN = "hotel_pin";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService netExec = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("h:mm", Locale.US);
    private final SimpleDateFormat amPmFmt = new SimpleDateFormat("a", Locale.US);
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, MMM d", Locale.US);

    private HotelConfig config;
    private Bitmap wifiQrBitmap;
    private Bitmap wallpaperBitmap;
    private Bitmap logoBitmap;
    private List<AppCatalog.GuestApp> guestApps = new ArrayList<>();
    private boolean serverOnline = false;
    private String lastShownMessageId = "";

    private FrameLayout rootFrame;
    private ImageView wallpaperView;
    private View wallpaperScrim;
    private LinearLayout pageShell;
    private FrameLayout modalOverlay;
    private TextView tvClock;
    private TextView tvAmPm;
    private TextView tvDate;
    private TextView tvSyncPill;
    private View firstFocusView;
    private View returnFocusView;
    private boolean modalOpen = false;
    private int secretBackCount = 0;
    private long lastSecretKeyMs = 0L;
    private boolean swallowNextOkUp = false;

    private final Runnable clockTicker = new Runnable() {
        @Override
        public void run() {
            updateClock();
            mainHandler.postDelayed(this, 1000L);
        }
    };

    private final Runnable heartbeatTicker = new Runnable() {
        @Override
        public void run() {
            runHeartbeatAsync();
            mainHandler.postDelayed(this, 5000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyProvisioningIntent(getIntent(), false);
        config = HotelConfig.loadCached(this);
        guestApps = AppCatalog.loadApprovedApps(this, config.approvedApps);
        buildShellUi();
        syncFromServerAsync(true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (applyProvisioningIntent(intent, true)) {
            config = HotelConfig.loadCached(this);
            rebuildBody();
            syncFromServerAsync(true);
            runHeartbeatAsync();
        }
    }

    private boolean applyProvisioningIntent(Intent intent, boolean showToast) {
        if (intent == null) return false;
        boolean changed = false;

        String room = intent.getStringExtra(EXTRA_PROVISION_ROOM);
        if (room != null && !room.trim().isEmpty()) {
            HotelConfig.setRoomNumber(this, room.trim());
            lastShownMessageId = "";
            intent.removeExtra(EXTRA_PROVISION_ROOM);
            changed = true;
        }

        String server = intent.getStringExtra(EXTRA_PROVISION_SERVER);
        if (server != null && !server.trim().isEmpty()) {
            String u = server.trim();
            if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://" + u;
            HotelConfig.setServerUrl(this, u);
            intent.removeExtra(EXTRA_PROVISION_SERVER);
            changed = true;
        }

        String customPin = intent.getStringExtra(EXTRA_PROVISION_PIN);
        if (customPin != null && !customPin.trim().isEmpty()) {
            String p = customPin.trim();
            if (p.length() >= 4 && p.length() <= 8 && !HotelConfig.isWeakPin(p)) {
                HotelConfig.saveLocalCustomPin(this, p);
                changed = true;
            }
            intent.removeExtra(EXTRA_PROVISION_PIN);
        }

        if (changed && showToast) {
            Toast.makeText(this,
                    "Provisioned Room " + HotelConfig.getRoomNumber(this),
                    Toast.LENGTH_SHORT).show();
        }
        return changed;
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateClock();
        mainHandler.removeCallbacks(clockTicker);
        mainHandler.removeCallbacks(heartbeatTicker);
        mainHandler.postDelayed(clockTicker, 1000L);
        mainHandler.postDelayed(heartbeatTicker, 2500L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        mainHandler.removeCallbacks(clockTicker);
        mainHandler.removeCallbacks(heartbeatTicker);
    }

    @Override
    protected void onDestroy() {
        netExec.shutdownNow();
        super.onDestroy();
    }

    private void syncFromServerAsync(final boolean showActiveNotice) {
        netExec.execute(new Runnable() {
            @Override
            public void run() {
                HotelApiClient.SyncResult res = HotelApiClient.fetchConfigAndQr(MainActivity.this);
                // If configured URL is unreachable, auto-discover any HotelGTV server on the LAN!
                if (!res.ok) {
                    HotelApiClient.DiscoveryResult disc = HotelApiClient.discoverServerOnLan();
                    if (disc.found && !disc.serverUrl.isEmpty()) {
                        HotelConfig.setServerUrl(MainActivity.this, disc.serverUrl);
                        res = HotelApiClient.fetchConfigAndQr(MainActivity.this);
                    }
                }
                final HotelApiClient.SyncResult finalRes = res;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (finalRes.ok && finalRes.config != null) {
                            serverOnline = true;
                            config = finalRes.config;
                            if (finalRes.qrBitmap != null) wifiQrBitmap = finalRes.qrBitmap;
                            if (finalRes.hasWallpaper) {
                                if (finalRes.wallpaperBitmap != null) wallpaperBitmap = finalRes.wallpaperBitmap;
                            } else {
                                wallpaperBitmap = null;
                            }
                            if (finalRes.hasLogo) {
                                if (finalRes.logoBitmap != null) logoBitmap = finalRes.logoBitmap;
                            } else {
                                logoBitmap = null;
                            }
                            guestApps = AppCatalog.loadApprovedApps(MainActivity.this, config.approvedApps);
                            rebuildBody();
                            if (showActiveNotice && config.activeMessage != null
                                    && !config.activeMessage.id.equals(lastShownMessageId)) {
                                lastShownMessageId = config.activeMessage.id;
                                showFrontDeskMessageModal(config.activeMessage);
                            }
                        } else {
                            serverOnline = false;
                            updateSyncBadge();
                        }
                    }
                });
            }
        });
    }

    private void runHeartbeatAsync() {
        netExec.execute(new Runnable() {
            @Override
            public void run() {
                final HotelApiClient.HeartbeatResult hb = HotelApiClient.sendHeartbeat(MainActivity.this);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        serverOnline = hb.ok;
                        updateSyncBadge();
                        if (!hb.ok) return;

                        boolean needSync = (hb.configVersion > 0 && hb.configVersion != config.configVersion);
                        for (HotelApiClient.ServerCommand cmd : hb.commands) {
                            if ("REFRESH_CONFIG".equals(cmd.type)) {
                                needSync = true;
                            } else if ("SHOW_MESSAGE".equals(cmd.type)) {
                                try {
                                    JSONObject o = new JSONObject(cmd.payload);
                                    HotelConfig.GuestNotice gn = new HotelConfig.GuestNotice();
                                    gn.id = o.optString("Id", o.optString("id", ""));
                                    gn.title = o.optString("Title", o.optString("title", "Front Desk Notice"));
                                    gn.body = o.optString("Body", o.optString("body", ""));
                                    if (!gn.body.isEmpty()) {
                                        lastShownMessageId = gn.id;
                                        showFrontDeskMessageModal(gn);
                                    }
                                } catch (Throwable ignored) {
                                    needSync = true;
                                }
                            } else if ("CHECKOUT_RESET".equals(cmd.type)) {
                                lastShownMessageId = "";
                                needSync = true;
                                Toast.makeText(MainActivity.this,
                                        "Room " + config.roomNumber + " reset for next guest", Toast.LENGTH_LONG).show();
                            } else if ("LAUNCH_APP".equals(cmd.type) && !cmd.payload.isEmpty()) {
                                AppCatalog.launch(MainActivity.this, cmd.payload);
                            }
                        }
                        if (needSync) {
                            syncFromServerAsync(true);
                        }
                    }
                });
            }
        });
    }

    private void buildShellUi() {
        rootFrame = new FrameLayout(this);
        rootFrame.setClipChildren(false);
        rootFrame.setClipToPadding(false);

        wallpaperView = new ImageView(this);
        wallpaperView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        wallpaperView.setVisibility(View.GONE);
        rootFrame.addView(wallpaperView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        wallpaperScrim = new View(this);
        wallpaperScrim.setVisibility(View.GONE);
        android.graphics.drawable.GradientDrawable scrimBg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(110, 10, 14, 22), Color.argb(138, 10, 14, 22), Color.argb(195, 8, 11, 18)});
        wallpaperScrim.setBackground(scrimBg);
        rootFrame.addView(wallpaperScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        pageShell = new LinearLayout(this);
        pageShell.setOrientation(LinearLayout.VERTICAL);
        pageShell.setClipChildren(false);
        pageShell.setClipToPadding(false);
        rootFrame.addView(pageShell, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        modalOverlay = new FrameLayout(this);
        modalOverlay.setBackgroundColor(Color.argb(210, 6, 8, 14));
        modalOverlay.setVisibility(View.GONE);
        modalOverlay.setClickable(true);
        rootFrame.addView(modalOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(rootFrame);
        rebuildBody();
    }

    private void rebuildBody() {
        final int accent = config.accentColor;
        rootFrame.setBackground(HotelUi.createHospitalityBackdrop(accent));
        if (wallpaperBitmap != null) {
            wallpaperView.setImageBitmap(wallpaperBitmap);
            wallpaperView.setVisibility(View.VISIBLE);
            wallpaperScrim.setVisibility(View.VISIBLE);
        } else {
            wallpaperView.setImageDrawable(null);
            wallpaperView.setVisibility(View.GONE);
            wallpaperScrim.setVisibility(View.GONE);
        }
        pageShell.removeAllViews();
        firstFocusView = null;

        ScrollView mainScroll = new ScrollView(this);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setFillViewport(true);
        mainScroll.setClipChildren(false);
        mainScroll.setClipToPadding(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setPadding(dp(32), dp(18), dp(32), dp(10));

        // 1. HEADER
        content.addView(buildHeader(accent));

        // 2. HERO WELCOME + WI-FI QR ROW
        LinearLayout heroRow = buildHeroRow(accent);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(148));
        hlp.topMargin = dp(14);
        content.addView(heroRow, hlp);

        // 3. GUEST CONCIERGE ACTIONS ROW (4 cards)
        LinearLayout conciergeRow = buildConciergeRow(accent);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(72));
        clp.topMargin = dp(14);
        content.addView(conciergeRow, clp);

        // 4. CURATED STREAMING APPS SECTION
        LinearLayout appSecHeader = new LinearLayout(this);
        appSecHeader.setOrientation(LinearLayout.HORIZONTAL);
        appSecHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams ashlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ashlp.topMargin = dp(14);

        TextView tvAppsTitle = new TextView(this);
        tvAppsTitle.setText("STREAMING & ENTERTAINMENT");
        tvAppsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tvAppsTitle.setTextColor(accent);
        tvAppsTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvAppsTitle.setLetterSpacing(0.14f);
        appSecHeader.addView(tvAppsTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvAppsHint = new TextView(this);
        tvAppsHint.setText("Curated Guest Apps  •  " + guestApps.size() + " Available");
        tvAppsHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvAppsHint.setTextColor(HotelUi.TEXT_MUTED);
        appSecHeader.addView(tvAppsHint);
        content.addView(appSecHeader, ashlp);

        HorizontalScrollView appScroll = new HorizontalScrollView(this);
        appScroll.setHorizontalScrollBarEnabled(false);
        appScroll.setClipChildren(false);
        appScroll.setClipToPadding(false);
        appScroll.setPadding(0, dp(8), 0, dp(8));

        LinearLayout appRow = new LinearLayout(this);
        appRow.setOrientation(LinearLayout.HORIZONTAL);
        appRow.setClipChildren(false);
        appRow.setClipToPadding(false);

        for (int i = 0; i < guestApps.size(); i++) {
            final AppCatalog.GuestApp app = guestApps.get(i);
            View card = HotelUi.createStreamingCard(this, app, accent, 168, 96, new Runnable() {
                @Override
                public void run() {
                    if (!AppCatalog.launch(MainActivity.this, app.packageName)) {
                        Toast.makeText(MainActivity.this, "Cannot launch " + app.label, Toast.LENGTH_SHORT).show();
                    }
                }
            });
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
            if (i < guestApps.size() - 1) lp.rightMargin = dp(14);
            appRow.addView(card, lp);
            if (firstFocusView == null) firstFocusView = card;
        }
        appScroll.addView(appRow);
        content.addView(appScroll);

        mainScroll.addView(content);
        pageShell.addView(mainScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 5. FOOTER BAR
        pageShell.addView(buildFooter(accent));

        updateClock();
        updateSyncBadge();

        if (!modalOpen && firstFocusView != null) {
            firstFocusView.requestFocus();
        }
    }

    private LinearLayout buildHeader(int accent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        // Property emblem (uploaded logo or monogram skipping leading "The ")
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(40), dp(40));
        elp.rightMargin = dp(13);
        if (logoBitmap != null) {
            FrameLayout logoBox = new FrameLayout(this);
            HotelUi.clipRounded(logoBox, dp(10));
            ImageView logoIv = new ImageView(this);
            logoIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            logoIv.setImageBitmap(logoBitmap);
            logoBox.addView(logoIv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            row.addView(logoBox, elp);
        } else {
            TextView emblem = new TextView(this);
            String cleanName = config.hotelName != null ? config.hotelName.trim() : "";
            if (cleanName.toUpperCase(Locale.US).startsWith("THE ") && cleanName.length() > 4) {
                cleanName = cleanName.substring(4).trim();
            }
            String initial = (!TextUtils.isEmpty(cleanName)) ? cleanName.substring(0, 1).toUpperCase(Locale.US) : "H";
            emblem.setText(initial);
            emblem.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
            emblem.setTextColor(Color.parseColor("#0B0E16"));
            emblem.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            emblem.setGravity(Gravity.CENTER);
            emblem.setBackground(HotelUi.rounded(this, accent, 0, 0, 10f));
            row.addView(emblem, elp);
        }

        LinearLayout nameCol = new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvHotel = new TextView(this);
        tvHotel.setText(config.hotelName);
        tvHotel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        tvHotel.setTextColor(HotelUi.TEXT_PRIMARY);
        tvHotel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHotel.setLetterSpacing(0.08f);
        tvHotel.setSingleLine(true);
        nameCol.addView(tvHotel);

        TextView tvSub = new TextView(this);
        tvSub.setText(config.tagline + "   •   Room " + config.roomNumber);
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvSub.setTextColor(HotelUi.TEXT_SECONDARY);
        tvSub.setSingleLine(true);
        nameCol.addView(tvSub);

        row.addView(nameCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Live sync badge
        tvSyncPill = new TextView(this);
        tvSyncPill.setText("● Connecting...");
        tvSyncPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvSyncPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvSyncPill.setPadding(dp(11), dp(5), dp(11), dp(5));
        tvSyncPill.setBackground(HotelUi.rounded(this, HotelUi.SURFACE, HotelUi.BORDER, 1f, 14f));
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        splp.rightMargin = dp(16);
        row.addView(tvSyncPill, splp);

        // Clock + date
        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        clockCol.setGravity(Gravity.END);

        LinearLayout timeLine = new LinearLayout(this);
        timeLine.setOrientation(LinearLayout.HORIZONTAL);
        timeLine.setGravity(Gravity.BOTTOM);

        tvClock = new TextView(this);
        tvClock.setText("9:40");
        tvClock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        tvClock.setTextColor(HotelUi.TEXT_PRIMARY);
        tvClock.setTypeface(Typeface.create("sans-serif-light", Typeface.BOLD));
        tvClock.setIncludeFontPadding(false);
        timeLine.addView(tvClock);

        tvAmPm = new TextView(this);
        tvAmPm.setText("PM");
        tvAmPm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvAmPm.setTextColor(accent);
        tvAmPm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams amlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        amlp.leftMargin = dp(4);
        amlp.bottomMargin = dp(2);
        timeLine.addView(tvAmPm, amlp);
        clockCol.addView(timeLine);

        tvDate = new TextView(this);
        tvDate.setText("Thu, Dec 17");
        tvDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvDate.setTextColor(HotelUi.TEXT_SECONDARY);
        clockCol.addView(tvDate);

        row.addView(clockCol);
        return row;
    }

    private LinearLayout buildHeroRow(int accent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        // Left: Welcome Hero Card
        LinearLayout welcomeCard = new LinearLayout(this);
        welcomeCard.setOrientation(LinearLayout.VERTICAL);
        welcomeCard.setPadding(dp(20), dp(15), dp(20), dp(14));
        welcomeCard.setBackground(HotelUi.rounded(this, HotelUi.SURFACE, HotelUi.withAlpha(accent, 95), 1.2f, 14f));

        TextView eyebrow = new TextView(this);
        eyebrow.setText("ROOM " + config.roomNumber + "   •   GUEST PORTAL");
        eyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        eyebrow.setTextColor(accent);
        eyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        eyebrow.setLetterSpacing(0.14f);
        welcomeCard.addView(eyebrow);

        TextView headline = new TextView(this);
        headline.setText(config.welcomeHeadline);
        headline.setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f);
        headline.setTextColor(HotelUi.TEXT_PRIMARY);
        headline.setTypeface(Typeface.create("sans-serif-light", Typeface.BOLD));
        headline.setSingleLine(true);
        headline.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(3);
        welcomeCard.addView(headline, hlp);

        TextView ann = new TextView(this);
        ann.setText(config.announcement);
        ann.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        ann.setTextColor(Color.parseColor("#CBD5E1"));
        ann.setMaxLines(2);
        ann.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        alp.topMargin = dp(5);
        welcomeCard.addView(ann, alp);

        // Bottom info chips
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        addInfoChip(chips, "Check-Out: " + config.checkoutTime, accent);
        addInfoChip(chips, "Front Desk: " + config.frontDeskPhone, HotelUi.TEXT_PRIMARY);
        addInfoChip(chips, "Privacy: Reset Between Stays", HotelUi.EMERALD);
        welcomeCard.addView(chips);

        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.72f);
        wlp.rightMargin = dp(14);
        row.addView(welcomeCard, wlp);

        // Right: Complimentary Wi-Fi + Live C# QR Code Card
        LinearLayout wifiCard = new LinearLayout(this);
        wifiCard.setOrientation(LinearLayout.HORIZONTAL);
        wifiCard.setGravity(Gravity.CENTER_VERTICAL);
        wifiCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        wifiCard.setBackground(HotelUi.rounded(this, HotelUi.SURFACE, HotelUi.BORDER, 1f, 14f));

        LinearLayout wifiMeta = new LinearLayout(this);
        wifiMeta.setOrientation(LinearLayout.VERTICAL);

        TextView wEyebrow = new TextView(this);
        wEyebrow.setText("COMPLIMENTARY WI-FI");
        wEyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        wEyebrow.setTextColor(accent);
        wEyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        wEyebrow.setLetterSpacing(0.11f);
        wifiMeta.addView(wEyebrow);

        TextView wSsidLbl = new TextView(this);
        wSsidLbl.setText("Network");
        wSsidLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        wSsidLbl.setTextColor(HotelUi.TEXT_MUTED);
        LinearLayout.LayoutParams sl1 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sl1.topMargin = dp(6);
        wifiMeta.addView(wSsidLbl, sl1);

        TextView wSsid = new TextView(this);
        wSsid.setText(config.wifiSsid);
        wSsid.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        wSsid.setTextColor(HotelUi.TEXT_PRIMARY);
        wSsid.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        wSsid.setSingleLine(true);
        wSsid.setEllipsize(TextUtils.TruncateAt.END);
        wifiMeta.addView(wSsid);

        TextView wPassLbl = new TextView(this);
        wPassLbl.setText("Password");
        wPassLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        wPassLbl.setTextColor(HotelUi.TEXT_MUTED);
        LinearLayout.LayoutParams sl2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sl2.topMargin = dp(5);
        wifiMeta.addView(wPassLbl, sl2);

        TextView wPass = new TextView(this);
        wPass.setText(TextUtils.isEmpty(config.wifiPassword) ? "Open Network" : config.wifiPassword);
        wPass.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        wPass.setTextColor(Color.parseColor("#E2E8F0"));
        wPass.setTypeface(Typeface.create("monospace", Typeface.BOLD));
        wPass.setSingleLine(true);
        wifiMeta.addView(wPass);

        TextView wHint = new TextView(this);
        wHint.setText("Scan QR to connect");
        wHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        wHint.setTextColor(HotelUi.TEXT_SECONDARY);
        LinearLayout.LayoutParams sh = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sh.topMargin = dp(6);
        wifiMeta.addView(wHint, sh);

        LinearLayout.LayoutParams wmlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        wmlp.rightMargin = dp(10);
        wifiCard.addView(wifiMeta, wmlp);

        // QR Frame
        FrameLayout qrFrame = new FrameLayout(this);
        qrFrame.setBackground(HotelUi.rounded(this, Color.WHITE, 0, 0, 10f));
        qrFrame.setPadding(dp(4), dp(4), dp(4), dp(4));

        if (wifiQrBitmap != null) {
            ImageView qrIv = new ImageView(this);
            qrIv.setImageBitmap(wifiQrBitmap);
            qrIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            qrFrame.addView(qrIv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        } else {
            TextView qrPh = new TextView(this);
            qrPh.setText("WI-FI\nQR");
            qrPh.setGravity(Gravity.CENTER);
            qrPh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            qrPh.setTextColor(Color.parseColor("#334155"));
            qrPh.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            qrFrame.addView(qrPh);
        }
        wifiCard.addView(qrFrame, new LinearLayout.LayoutParams(dp(106), dp(106)));

        row.addView(wifiCard, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f));
        return row;
    }

    private void addInfoChip(LinearLayout parent, String text, int textColor) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        chip.setTextColor(textColor);
        chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        chip.setSingleLine(true);
        chip.setPadding(dp(9), dp(4), dp(9), dp(4));
        chip.setBackground(HotelUi.rounded(this, Color.parseColor("#0D121D"), HotelUi.BORDER, 1f, 8f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        parent.addView(chip, lp);
    }

    private LinearLayout buildConciergeRow(final int accent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);

        LinearLayout c1 = HotelUi.createGuestActionCard(this, "AMENITIES & SERVICES", "Hotel Guide",
                "Breakfast, Pool, Fitness & Local Info", accent, new Runnable() {
            @Override public void run() { showHotelGuideModal(); }
        });
        LinearLayout c2 = HotelUi.createGuestActionCard(this, "PHONE TO TV", "How to Cast",
                "Stream directly via " + config.wifiSsid, accent, new Runnable() {
            @Override public void run() { showCastGuideModal(); }
        });
        LinearLayout c3 = HotelUi.createGuestActionCard(this, "GUEST PRIVACY", "Sign Out & Clear",
                "Wipe your personal streaming logins", accent, new Runnable() {
            @Override public void run() { showPrivacyModal(); }
        });

        addWeightedCard(row, c1, true);
        addWeightedCard(row, c2, true);
        addWeightedCard(row, c3, false);
        return row;
    }

    private void addWeightedCard(LinearLayout row, View card, boolean marginRight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        if (marginRight) lp.rightMargin = dp(12);
        row.addView(card, lp);
    }

    private LinearLayout buildFooter(int accent) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        View line = new View(this);
        line.setBackgroundColor(HotelUi.BORDER);
        wrap.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor("#080B12"));
        bar.setPadding(dp(32), dp(6), dp(32), dp(7));

        TextView left = new TextView(this);
        left.setText("OK  Select     •     BACK  Return     •     Need Assistance? Front Desk: " + config.frontDeskPhone);
        left.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        left.setTextColor(HotelUi.TEXT_MUTED);
        bar.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView right = new TextView(this);
        right.setText(config.hotelName + "  •  Room " + config.roomNumber);
        right.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        right.setTextColor(accent);
        bar.addView(right);

        wrap.addView(bar);
        return wrap;
    }

    private void updateClock() {
        if (tvClock == null) return;
        Date now = new Date();
        tvClock.setText(clockFmt.format(now));
        tvAmPm.setText(amPmFmt.format(now));
        tvDate.setText(dateFmt.format(now));
    }

    private void updateSyncBadge() {
        if (tvSyncPill == null) return;
        if (serverOnline) {
            tvSyncPill.setText("● Live Server");
            tvSyncPill.setTextColor(HotelUi.EMERALD);
        } else {
            tvSyncPill.setText("○ Offline Cache");
            tvSyncPill.setTextColor(HotelUi.TEXT_MUTED);
        }
    }

    // ================= MODALS =================

    private void openModal(View contentView, int widthDp, View initialFocus) {
        if (!modalOpen) returnFocusView = getCurrentFocus();
        modalOpen = true;
        pageShell.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        modalOverlay.removeAllViews();
        modalOverlay.setVisibility(View.VISIBLE);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(widthDp), FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        modalOverlay.addView(contentView, lp);
        if (initialFocus != null) initialFocus.requestFocus();
    }

    private void closeModal() {
        modalOpen = false;
        modalOverlay.removeAllViews();
        modalOverlay.setVisibility(View.GONE);
        pageShell.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (returnFocusView != null && returnFocusView.isAttachedToWindow()) {
            returnFocusView.requestFocus();
        } else if (firstFocusView != null) {
            firstFocusView.requestFocus();
        }
        returnFocusView = null;
    }

    private void showFrontDeskMessageModal(final HotelConfig.GuestNotice notice) {
        int accent = config.accentColor;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(26), dp(22), dp(26), dp(22));
        card.setBackground(HotelUi.rounded(this, Color.parseColor("#111622"), accent, 2f, 16f));

        TextView tag = new TextView(this);
        tag.setText("● MESSAGE FROM " + config.hotelName);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tag.setTextColor(accent);
        tag.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tag.setLetterSpacing(0.12f);
        card.addView(tag);

        TextView title = new TextView(this);
        title.setText(notice.title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setTextColor(HotelUi.TEXT_PRIMARY);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(8);
        card.addView(title, tlp);

        TextView body = new TextView(this);
        body.setText(notice.body);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        body.setTextColor(Color.parseColor("#E2E8F0"));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(10);
        card.addView(body, blp);

        TextView btnOk = HotelUi.createModalBtn(this, "Acknowledge & Dismiss", accent, true, new Runnable() {
            @Override
            public void run() {
                closeModal();
                netExec.execute(new Runnable() {
                    @Override public void run() { HotelApiClient.dismissRoomMessage(MainActivity.this); }
                });
            }
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        olp.topMargin = dp(20);
        card.addView(btnOk, olp);

        openModal(card, 520, btnOk);
    }

    private void showHotelGuideModal() {
        int accent = config.accentColor;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        card.setBackground(HotelUi.rounded(this, Color.parseColor("#111622"), accent, 1.5f, 16f));

        TextView title = new TextView(this);
        title.setText(config.hotelName + "  •  PROPERTY GUIDE");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        title.setTextColor(accent);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.1f);
        card.addView(title);

        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(true);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(10), 0, dp(6));

        View firstGuideFocus = null;
        for (int i = 0; i < config.infoCards.size(); i++) {
            HotelConfig.InfoCard ic = config.infoCards.get(i);
            final LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(dp(14), dp(11), dp(14), dp(11));
            item.setFocusable(true);
            item.setFocusableInTouchMode(false);
            final android.graphics.drawable.Drawable itemNormal = HotelUi.rounded(this, HotelUi.SURFACE, HotelUi.BORDER, 1f, 10f);
            final android.graphics.drawable.Drawable itemFocused = HotelUi.rounded(this, HotelUi.SURFACE_ELEVATED, accent, 2f, 10f);
            item.setBackground(itemNormal);
            item.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    item.setBackground(hasFocus ? itemFocused : itemNormal);
                }
            });
            if (firstGuideFocus == null) firstGuideFocus = item;

            TextView it = new TextView(this);
            it.setText(ic.title);
            it.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            it.setTextColor(HotelUi.TEXT_PRIMARY);
            it.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            item.addView(it);

            if (!TextUtils.isEmpty(ic.subtitle)) {
                TextView is = new TextView(this);
                is.setText(ic.subtitle);
                is.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                is.setTextColor(accent);
                item.addView(is);
            }

            TextView ib = new TextView(this);
            ib.setText(ic.body);
            ib.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            ib.setTextColor(HotelUi.TEXT_SECONDARY);
            LinearLayout.LayoutParams iblp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            iblp.topMargin = dp(4);
            item.addView(ib, iblp);

            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) itemLp.topMargin = dp(8);
            list.addView(item, itemLp);
        }
        sc.addView(list);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(310));
        sclp.topMargin = dp(8);
        card.addView(sc, sclp);

        TextView close = HotelUi.createModalBtn(this, "Close Guide", accent, true, new Runnable() {
            @Override public void run() { closeModal(); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(12);
        card.addView(close, clp);

        openModal(card, 640, firstGuideFocus != null ? firstGuideFocus : close);
    }

    private void showCastGuideModal() {
        int accent = config.accentColor;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(22), dp(24), dp(20));
        card.setBackground(HotelUi.rounded(this, Color.parseColor("#111622"), accent, 1.5f, 16f));

        TextView title = new TextView(this);
        title.setText("CAST FROM YOUR PHONE OR TABLET");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        title.setTextColor(accent);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.1f);
        card.addView(title);

        String steps = "1. Scan the Wi-Fi QR code on the home screen (or join \"" + config.wifiSsid + "\").\n\n"
                + "2. Open YouTube, Disney+, Prime Video, Netflix, or Spotify on your phone.\n\n"
                + "3. Tap the Cast icon and select Room " + config.roomNumber + " (" + android.os.Build.MODEL + ").\n\n"
                + "4. Your phone stays in control — no passwords ever need to be typed on the TV.";
        TextView body = new TextView(this);
        body.setText(steps);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        body.setTextColor(HotelUi.TEXT_PRIMARY);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(14);
        card.addView(body, blp);

        TextView close = HotelUi.createModalBtn(this, "Got It", accent, true, new Runnable() {
            @Override public void run() { closeModal(); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(18);
        card.addView(close, clp);

        openModal(card, 560, close);
    }

    private void showPrivacyModal() {
        final int accent = config.accentColor;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        card.setBackground(HotelUi.rounded(this, Color.parseColor("#111622"), accent, 1.5f, 16f));

        TextView title = new TextView(this);
        title.setText("GUEST PRIVACY & ACCOUNT SIGN-OUT");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        title.setTextColor(accent);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        card.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Select any streaming app below to open its Storage / Clear Data screen, or request Express Room Checkout Reset.");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        sub.setTextColor(HotelUi.TEXT_SECONDARY);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(6);
        card.addView(sub, slp);

        ScrollView sc = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(3), dp(10), dp(3), dp(4));

        View firstBtn = null;
        TextView btnCheckout = HotelUi.createModalBtn(this, "Notify Front Desk: Clear Room " + config.roomNumber + " Profile", accent, true, new Runnable() {
            @Override
            public void run() {
                closeModal();
                netExec.execute(new Runnable() {
                    @Override public void run() { HotelApiClient.triggerRoomCheckout(MainActivity.this); }
                });
                Toast.makeText(MainActivity.this, "Room checkout reset sent to server", Toast.LENGTH_LONG).show();
            }
        });
        list.addView(btnCheckout);
        firstBtn = btnCheckout;

        for (final AppCatalog.GuestApp app : guestApps) {
            TextView b = HotelUi.createModalBtn(this, "Clear / Sign Out:  " + app.label, accent, false, new Runnable() {
                @Override
                public void run() {
                    closeModal();
                    try {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        i.setData(Uri.parse("package:" + app.packageName));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                    } catch (Throwable ignored) {
                    }
                }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            blp.topMargin = dp(7);
            list.addView(b, blp);
        }

        sc.addView(list);
        card.addView(sc, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(245)));

        TextView close = HotelUi.createModalBtn(this, "Close", accent, false, new Runnable() {
            @Override public void run() { closeModal(); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(10);
        card.addView(close, clp);

        openModal(card, 540, firstBtn);
    }

    private void showStaffPinModal() {
        if (!config.hasConfiguredPin(this)) {
            showCreateCustomPinModal(null);
            return;
        }
        final int accent = config.accentColor;
        final int targetLen = config.getActivePinLength(this);
        final StringBuilder entered = new StringBuilder();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        card.setBackground(HotelUi.rounded(this, Color.parseColor("#111622"), accent, 1.5f, 16f));

        TextView title = new TextView(this);
        title.setText("STAFF & HOUSEKEEPING PIN");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        title.setTextColor(accent);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.12f);
        card.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Enter your " + targetLen + "-digit property Staff PIN");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        sub.setTextColor(HotelUi.TEXT_SECONDARY);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(3);
        card.addView(sub, slp);

        final TextView tvDots = new TextView(this);
        tvDots.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        tvDots.setTextColor(HotelUi.TEXT_PRIMARY);
        tvDots.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(12);
        card.addView(tvDots, dlp);

        final Runnable updateDots = new Runnable() {
            @Override
            public void run() {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < targetLen; i++) {
                    if (i > 0) sb.append("  ");
                    sb.append(i < entered.length() ? "●" : "○");
                }
                tvDots.setText(sb.toString());
            }
        };
        updateDots.run();

        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"CLR", "0", "BACK"}
        };

        View firstKey = null;
        for (String[] r : rows) {
            LinearLayout kRow = new LinearLayout(this);
            kRow.setOrientation(LinearLayout.HORIZONTAL);
            kRow.setClipChildren(false);
            kRow.setClipToPadding(false);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(7);

            for (int c = 0; c < r.length; c++) {
                final String lbl = r[c];
                TextView btn = HotelUi.createModalBtn(this, lbl, accent, false, new Runnable() {
                    @Override
                    public void run() {
                        if ("CLR".equals(lbl)) {
                            entered.setLength(0);
                            updateDots.run();
                        } else if ("BACK".equals(lbl)) {
                            closeModal();
                        } else {
                            if (entered.length() < targetLen) {
                                entered.append(lbl);
                                updateDots.run();
                                if (entered.length() == targetLen) {
                                    if (config.verifyPin(MainActivity.this, entered.toString())) {
                                        showStaffConsoleModal();
                                    } else {
                                        tvDots.setTextColor(HotelUi.CORAL);
                                        Toast.makeText(MainActivity.this, "Incorrect Staff PIN", Toast.LENGTH_SHORT).show();
                                        entered.setLength(0);
                                        mainHandler.postDelayed(new Runnable() {
                                            @Override
                                            public void run() {
                                                tvDots.setTextColor(HotelUi.TEXT_PRIMARY);
                                                updateDots.run();
                                            }
                                        }, 500L);
                                    }
                                }
                            }
                        }
                    }
                });
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (c < r.length - 1) klp.rightMargin = dp(8);
                kRow.addView(btn, klp);
                if (firstKey == null) firstKey = btn;
            }
            card.addView(kRow, rlp);
        }

        openModal(card, 360, firstKey);
    }

    private void showCreateCustomPinModal(final String firstAttempt) {
        final int accent = config.accentColor;
        final boolean confirming = firstAttempt != null;
        final StringBuilder entered = new StringBuilder();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(24), dp(18), dp(24), dp(18));
        card.setBackground(HotelUi.rounded(this, Color.parseColor("#111622"), accent, 1.5f, 16f));

        TextView title = new TextView(this);
        title.setText(confirming ? "CONFIRM CUSTOM STAFF PIN" : "CREATE CUSTOM STAFF PIN");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        title.setTextColor(accent);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.1f);
        card.addView(title);

        TextView sub = new TextView(this);
        sub.setText(confirming
                ? "Re-enter your " + firstAttempt.length() + "-digit PIN to confirm"
                : "Choose a custom 4–8 digit PIN (default 1234/0000 blocked)");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        sub.setTextColor(HotelUi.TEXT_SECONDARY);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(3);
        card.addView(sub, slp);

        final TextView tvDots = new TextView(this);
        tvDots.setText("Enter 4–8 digits");
        tvDots.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        tvDots.setTextColor(HotelUi.TEXT_PRIMARY);
        tvDots.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(10);
        card.addView(tvDots, dlp);

        final Runnable updateDots = new Runnable() {
            @Override
            public void run() {
                if (entered.length() == 0) {
                    tvDots.setText("Enter 4–8 digits");
                    tvDots.setTextColor(HotelUi.TEXT_MUTED);
                    return;
                }
                tvDots.setTextColor(HotelUi.TEXT_PRIMARY);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < entered.length(); i++) {
                    if (i > 0) sb.append("  ");
                    sb.append("●");
                }
                tvDots.setText(sb.toString());
            }
        };

        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"CLR", "0", "SET"}
        };

        View firstKey = null;
        for (String[] r : rows) {
            LinearLayout kRow = new LinearLayout(this);
            kRow.setOrientation(LinearLayout.HORIZONTAL);
            kRow.setClipChildren(false);
            kRow.setClipToPadding(false);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(7);

            for (int c = 0; c < r.length; c++) {
                final String lbl = r[c];
                boolean isSet = "SET".equals(lbl);
                TextView btn = HotelUi.createModalBtn(this, lbl, accent, isSet, new Runnable() {
                    @Override
                    public void run() {
                        if ("CLR".equals(lbl)) {
                            entered.setLength(0);
                            updateDots.run();
                        } else if ("SET".equals(lbl)) {
                            String pin = entered.toString();
                            if (pin.length() < 4 || pin.length() > 8) {
                                Toast.makeText(MainActivity.this, "PIN must be 4 to 8 digits", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            if (HotelConfig.isWeakPin(pin)) {
                                Toast.makeText(MainActivity.this, "Choose a stronger PIN (no 1234/0000)", Toast.LENGTH_LONG).show();
                                entered.setLength(0);
                                updateDots.run();
                                return;
                            }
                            if (!confirming) {
                                showCreateCustomPinModal(pin);
                            } else if (pin.equals(firstAttempt)) {
                                HotelConfig.saveLocalCustomPin(MainActivity.this, pin);
                                Toast.makeText(MainActivity.this, "Custom Staff PIN saved!", Toast.LENGTH_SHORT).show();
                                showStaffConsoleModal();
                            } else {
                                Toast.makeText(MainActivity.this, "PINs did not match — try again", Toast.LENGTH_LONG).show();
                                showCreateCustomPinModal(null);
                            }
                        } else if (entered.length() < 8) {
                            entered.append(lbl);
                            updateDots.run();
                        }
                    }
                });
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (c < r.length - 1) klp.rightMargin = dp(8);
                kRow.addView(btn, klp);
                if (firstKey == null) firstKey = btn;
            }
            card.addView(kRow, rlp);
        }

        TextView cancel = HotelUi.createModalBtn(this, "Cancel", accent, false, new Runnable() {
            @Override public void run() { closeModal(); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(10);
        card.addView(cancel, clp);

        openModal(card, 380, firstKey);
    }

    private void showStaffConsoleModal() {
        final int accent = config.accentColor;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(18), dp(24), dp(18));
        card.setBackground(HotelUi.rounded(this, Color.parseColor("#111622"), accent, 1.5f, 16f));

        TextView title = new TextView(this);
        title.setText("HOTELGTV STAFF & HOUSEKEEPING CONSOLE");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        title.setTextColor(accent);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.1f);
        card.addView(title);

        String diag = "Room: " + HotelConfig.getRoomNumber(this)
                + "   •   Server: " + HotelConfig.getServerUrl(this)
                + "\nIP: " + HotelApiClient.getLocalIp(this)
                + "   •   RAM: " + HotelApiClient.getRamUsedPct(this) + "%"
                + "   •   Free: " + HotelApiClient.getDiskFreeGb()
                + "   •   Status: " + (serverOnline ? "Connected" : "Offline");
        TextView tvDiag = new TextView(this);
        tvDiag.setText(diag);
        tvDiag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvDiag.setTextColor(HotelUi.TEXT_SECONDARY);
        tvDiag.setPadding(dp(12), dp(8), dp(12), dp(8));
        tvDiag.setBackground(HotelUi.rounded(this, HotelUi.SURFACE, HotelUi.BORDER, 1f, 8f));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(10);
        card.addView(tvDiag, dlp);

        ScrollView sc = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(3), dp(3), dp(3), dp(3));

        TextView bClean = HotelUi.createModalBtn(this,
                "✓  Mark Room " + config.roomNumber + " CLEAN & READY  (Notify Front Desk)",
                HotelUi.EMERALD, true, new Runnable() {
            @Override
            public void run() {
                sendHousekeepingFromTv("CleanReady", "Marked clean & ready from Room " + config.roomNumber + " TV");
            }
        });
        list.addView(bClean);

        addStaffBtn(list, "Report Maintenance Issue to Front Desk...", accent, new Runnable() {
            @Override public void run() { showMaintenancePickerModal(); }
        });

        addStaffBtn(list, "Mark Room Needs Cleaning (Dirty)", accent, new Runnable() {
            @Override public void run() {
                sendHousekeepingFromTv("NeedsCleaning", "Marked dirty from Room " + config.roomNumber + " TV");
            }
        });

        addStaffBtn(list, "Configure Server URL & Room Number...", accent, new Runnable() {
            @Override public void run() { showServerAndRoomSetupModal(); }
        });

        addStaffBtn(list, "Auto-Discover HotelGTV Server on LAN", accent, new Runnable() {
            @Override public void run() { runLanAutoDiscovery(); }
        });

        addStaffBtn(list, "Set Local Offline Staff PIN (4–8 digits)...", accent, new Runnable() {
            @Override public void run() { showCreateCustomPinModal(null); }
        });

        addStaffBtn(list, "Force Sync Config & Wallpaper Now", accent, new Runnable() {
            @Override
            public void run() {
                closeModal();
                syncFromServerAsync(true);
                Toast.makeText(MainActivity.this, "Syncing with HotelGTV Server...", Toast.LENGTH_SHORT).show();
            }
        });

        addStaffBtn(list, "Open Android TV Settings", accent, new Runnable() {
            @Override public void run() {
                closeModal();
                openAction(Settings.ACTION_SETTINGS);
            }
        });

        addStaffBtn(list, "Open Network / Wi-Fi Settings", accent, new Runnable() {
            @Override public void run() {
                closeModal();
                openAction(Settings.ACTION_WIFI_SETTINGS);
            }
        });

        if (canResolveAction("com.google.android.tv.IR_WIZARD")) {
            addStaffBtn(list, "Set Up TV Remote Buttons (IR / CEC)", accent, new Runnable() {
                @Override public void run() {
                    closeModal();
                    openAction("com.google.android.tv.IR_WIZARD");
                }
            });
        }

        if (isPackageLaunchable("com.decktv.launcher")) {
            addStaffBtn(list, "Switch to DeckTV Launcher", accent, new Runnable() {
                @Override public void run() {
                    closeModal();
                    AppCatalog.launch(MainActivity.this, "com.decktv.launcher");
                }
            });
        }

        addStaffBtn(list, "Exit HotelGTV Shell", accent, new Runnable() {
            @Override public void run() {
                closeModal();
                finish();
            }
        });

        addStaffBtn(list, "Close Staff Console", accent, new Runnable() {
            @Override public void run() { closeModal(); }
        });

        sc.addView(list);
        card.addView(sc, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(285)));

        openModal(card, 580, bClean);
    }

    private void showServerAndRoomSetupModal() {
        final int accent = config.accentColor;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        card.setBackground(HotelUi.rounded(this, Color.parseColor("#111622"), accent, 1.5f, 16f));

        TextView title = new TextView(this);
        title.setText("SERVER & ROOM CONFIGURATION");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        title.setTextColor(accent);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.1f);
        card.addView(title);

        TextView lRoom = new TextView(this);
        lRoom.setText("ROOM NUMBER / SUITE ID");
        lRoom.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        lRoom.setTextColor(HotelUi.TEXT_MUTED);
        LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lrLp.topMargin = dp(12);
        card.addView(lRoom, lrLp);

        final EditText etRoom = createStyledInput(HotelConfig.getRoomNumber(this), "e.g. 204 or Suite-A", accent);
        LinearLayout.LayoutParams erLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        erLp.topMargin = dp(4);
        card.addView(etRoom, erLp);

        TextView lUrl = new TextView(this);
        lUrl.setText("HOTELGTV SERVER URL (LAN IP OR HOSTNAME)");
        lUrl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        lUrl.setTextColor(HotelUi.TEXT_MUTED);
        LinearLayout.LayoutParams luLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        luLp.topMargin = dp(12);
        card.addView(lUrl, luLp);

        final EditText etUrl = createStyledInput(HotelConfig.getServerUrl(this), "http://192.168.1.10:5080", accent);
        LinearLayout.LayoutParams euLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        euLp.topMargin = dp(4);
        card.addView(etUrl, euLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(16);

        TextView btnSave = HotelUi.createModalBtn(this, "Save & Connect", accent, true, new Runnable() {
            @Override
            public void run() {
                String r = etRoom.getText().toString().trim();
                String u = etUrl.getText().toString().trim();
                if (!r.isEmpty()) HotelConfig.setRoomNumber(MainActivity.this, r);
                if (!u.isEmpty()) {
                    if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://" + u;
                    HotelConfig.setServerUrl(MainActivity.this, u);
                }
                lastShownMessageId = "";
                closeModal();
                syncFromServerAsync(true);
                Toast.makeText(MainActivity.this, "Saved Room " + HotelConfig.getRoomNumber(MainActivity.this) + " — connecting...", Toast.LENGTH_SHORT).show();
            }
        });

        TextView btnDiscover = HotelUi.createModalBtn(this, "Auto-Discover LAN", accent, false, new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, "Scanning LAN for HotelGTV Server...", Toast.LENGTH_SHORT).show();
                netExec.execute(new Runnable() {
                    @Override
                    public void run() {
                        final HotelApiClient.DiscoveryResult disc = HotelApiClient.discoverServerOnLan();
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (disc.found) {
                                    etUrl.setText(disc.serverUrl);
                                    Toast.makeText(MainActivity.this, "Found " + disc.hotelName + " at " + disc.serverUrl, Toast.LENGTH_LONG).show();
                                } else {
                                    Toast.makeText(MainActivity.this, "No server replied on UDP :5081", Toast.LENGTH_LONG).show();
                                }
                            }
                        });
                    }
                });
            }
        });

        TextView btnBack = HotelUi.createModalBtn(this, "Back", accent, false, new Runnable() {
            @Override public void run() { showStaffConsoleModal(); }
        });

        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f);
        b1.rightMargin = dp(8);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f);
        b2.rightMargin = dp(8);
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f);

        btnRow.addView(btnSave, b1);
        btnRow.addView(btnDiscover, b2);
        btnRow.addView(btnBack, b3);
        card.addView(btnRow, brLp);

        openModal(card, 560, btnSave);
    }

    private EditText createStyledInput(String value, String hint, final int accent) {
        final EditText et = new EditText(this);
        et.setText(value);
        et.setHint(hint);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        et.setTextColor(HotelUi.TEXT_PRIMARY);
        et.setHintTextColor(HotelUi.TEXT_MUTED);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        final android.graphics.drawable.Drawable nBg = HotelUi.rounded(this, HotelUi.SURFACE, HotelUi.BORDER, 1f, 8f);
        final android.graphics.drawable.Drawable fBg = HotelUi.rounded(this, HotelUi.SURFACE_ELEVATED, accent, 2f, 8f);
        et.setBackground(nBg);
        et.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                et.setBackground(hasFocus ? fBg : nBg);
            }
        });
        return et;
    }

    private void runLanAutoDiscovery() {
        closeModal();
        Toast.makeText(this, "Scanning LAN for HotelGTV Server...", Toast.LENGTH_SHORT).show();
        netExec.execute(new Runnable() {
            @Override
            public void run() {
                final HotelApiClient.DiscoveryResult disc = HotelApiClient.discoverServerOnLan();
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (disc.found) {
                            HotelConfig.setServerUrl(MainActivity.this, disc.serverUrl);
                            Toast.makeText(MainActivity.this,
                                    "Connected to " + disc.hotelName + " (" + disc.serverUrl + ")",
                                    Toast.LENGTH_LONG).show();
                            syncFromServerAsync(true);
                        } else {
                            Toast.makeText(MainActivity.this,
                                    "No HotelGTV Server found via UDP broadcast — configure URL manually",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    private boolean canResolveAction(String action) {
        try {
            return getPackageManager().resolveActivity(new Intent(action), 0) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isPackageLaunchable(String pkg) {
        try {
            return getPackageManager().getLeanbackLaunchIntentForPackage(pkg) != null
                    || getPackageManager().getLaunchIntentForPackage(pkg) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void showMaintenancePickerModal() {
        final int accent = config.accentColor;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        card.setBackground(HotelUi.rounded(this, Color.parseColor("#111622"), HotelUi.CORAL, 1.5f, 16f));

        TextView title = new TextView(this);
        title.setText("REPORT MAINTENANCE  •  ROOM " + config.roomNumber);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        title.setTextColor(HotelUi.CORAL);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLetterSpacing(0.1f);
        card.addView(title);

        String[] issues = {
                "TV / Remote / Audio Issue",
                "Wi-Fi / Internet Problem",
                "HVAC / Heating / Cooling",
                "Plumbing / Bathroom Repair",
                "General Room Maintenance"
        };

        View first = null;
        for (final String issue : issues) {
            TextView b = HotelUi.createModalBtn(this, issue, HotelUi.CORAL, false, new Runnable() {
                @Override public void run() {
                    sendHousekeepingFromTv("Maintenance", issue);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            card.addView(b, lp);
            if (first == null) first = b;
        }

        TextView back = HotelUi.createModalBtn(this, "Back to Staff Console", accent, false, new Runnable() {
            @Override public void run() { showStaffConsoleModal(); }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(12);
        card.addView(back, blp);

        openModal(card, 480, first);
    }

    private void sendHousekeepingFromTv(final String status, final String note) {
        closeModal();
        netExec.execute(new Runnable() {
            @Override
            public void run() {
                final boolean ok = HotelApiClient.sendHousekeepingStatus(MainActivity.this, status, note);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ok) {
                            String label = "CleanReady".equals(status) ? "CLEAN & READY"
                                    : ("Maintenance".equals(status) ? "MAINTENANCE (" + note + ")" : "NEEDS CLEANING");
                            Toast.makeText(MainActivity.this,
                                    "✓ Front Desk Notified: Room " + config.roomNumber + " — " + label,
                                    Toast.LENGTH_LONG).show();
                            syncFromServerAsync(false);
                        } else {
                            Toast.makeText(MainActivity.this,
                                    "Could not reach Front Desk server", Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    private void addStaffBtn(LinearLayout list, String label, int accent, Runnable action) {
        TextView b = HotelUi.createModalBtn(this, label, accent, false, action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(7);
        list.addView(b, lp);
    }

    private void openAction(String action) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "Unavailable on this device", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (swallowNextOkUp && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)
                && event.getAction() == KeyEvent.ACTION_UP) {
            swallowNextOkUp = false;
            return true;
        }
        if (!modalOpen && event.getAction() == KeyEvent.ACTION_DOWN) {
            long now = System.currentTimeMillis();
            if (now - lastSecretKeyMs > 3500L) {
                secretBackCount = 0;
            }
            if (code == KeyEvent.KEYCODE_BACK) {
                secretBackCount++;
                lastSecretKeyMs = now;
                if (firstFocusView != null) firstFocusView.requestFocus();
                return true;
            }
            if ((code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)
                    && secretBackCount >= 3 && (now - lastSecretKeyMs) <= 3500L) {
                secretBackCount = 0;
                swallowNextOkUp = true;
                showStaffPinModal();
                return true;
            }
            secretBackCount = 0;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (modalOpen) {
                closeModal();
                return true;
            }
            if (firstFocusView != null) {
                firstFocusView.requestFocus();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO) {
            if (modalOpen) closeModal();
            else showStaffPinModal();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private int dp(float v) {
        return HotelUi.dp(this, v);
    }
}
