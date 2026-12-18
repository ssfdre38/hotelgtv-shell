package com.hotelgtv.shell;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class HotelUi {

    public static final int BG_TOP = Color.parseColor("#0C1018");
    public static final int BG_MID = Color.parseColor("#111722");
    public static final int BG_BOT = Color.parseColor("#090C12");
    public static final int SURFACE = Color.parseColor("#DD151C29");
    public static final int SURFACE_ELEVATED = Color.parseColor("#EB1B2435");
    public static final int BORDER = Color.parseColor("#273247");
    public static final int TEXT_PRIMARY = Color.parseColor("#F8FAFC");
    public static final int TEXT_SECONDARY = Color.parseColor("#9BA8BD");
    public static final int TEXT_MUTED = Color.parseColor("#6B7A90");
    public static final int EMERALD = Color.parseColor("#34D399");
    public static final int CORAL = Color.parseColor("#F87171");

    public static int dp(Context ctx, float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    public static Drawable createHospitalityBackdrop(final int accentColor) {
        return new Drawable() {
            private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint glow1 = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint glow2 = new Paint(Paint.ANTI_ALIAS_FLAG);
            private int lw = -1, lh = -1;

            @Override
            public void draw(Canvas canvas) {
                int w = getBounds().width();
                int h = getBounds().height();
                if (w <= 0 || h <= 0) return;
                if (w != lw || h != lh) {
                    lw = w;
                    lh = h;
                    bg.setShader(new LinearGradient(
                            0, 0, w * 0.3f, h,
                            new int[]{BG_TOP, BG_MID, BG_BOT},
                            new float[]{0f, 0.55f, 1f},
                            Shader.TileMode.CLAMP));
                    glow1.setShader(new RadialGradient(
                            w * 0.14f, h * 0.08f, w * 0.48f,
                            new int[]{withAlpha(accentColor, 44), withAlpha(accentColor, 0)},
                            null, Shader.TileMode.CLAMP));
                    glow2.setShader(new RadialGradient(
                            w * 0.88f, h * 0.20f, w * 0.35f,
                            new int[]{withAlpha(accentColor, 28), withAlpha(accentColor, 0)},
                            null, Shader.TileMode.CLAMP));
                }
                canvas.drawRect(getBounds(), bg);
                canvas.drawRect(getBounds(), glow1);
                canvas.drawRect(getBounds(), glow2);
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
        };
    }

    public static GradientDrawable rounded(Context ctx, int fill, int stroke, float strokeDp, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(dp(ctx, radiusDp));
        if (strokeDp > 0) d.setStroke(dp(ctx, strokeDp), stroke);
        return d;
    }

    public static void clipRounded(View v, final float radiusPx) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        v.setClipToOutline(true);
    }

    public static void animateFocus(View v, boolean hasFocus, float scale, float elevPx) {
        v.animate()
                .scaleX(hasFocus ? scale : 1.0f)
                .scaleY(hasFocus ? scale : 1.0f)
                .setDuration(120)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        v.setElevation(hasFocus ? elevPx : 0f);
        v.setZ(hasFocus ? elevPx : 0f);
    }

    public static LinearLayout createGuestActionCard(final Context ctx, String badge, String title,
                                                     String subtitle, final int accent,
                                                     final Runnable onClick) {
        final LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(ctx, 14), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10));
        card.setFocusable(true);
        card.setFocusableInTouchMode(false);
        card.setClickable(true);

        final Drawable normal = rounded(ctx, SURFACE, BORDER, 1f, 12f);
        final Drawable focused = rounded(ctx, SURFACE_ELEVATED, accent, 2.2f, 12f);
        card.setBackground(normal);

        TextView tvBadge = new TextView(ctx);
        tvBadge.setText(badge);
        tvBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        tvBadge.setTextColor(accent);
        tvBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvBadge.setLetterSpacing(0.12f);
        tvBadge.setSingleLine(true);
        card.addView(tvBadge);

        final TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvTitle.setTextColor(TEXT_PRIMARY);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setSingleLine(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(ctx, 2);
        card.addView(tvTitle, tlp);

        TextView tvSub = new TextView(ctx);
        tvSub.setText(subtitle);
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvSub.setTextColor(TEXT_SECONDARY);
        tvSub.setSingleLine(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(ctx, 1);
        card.addView(tvSub, slp);

        card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                card.setBackground(hasFocus ? focused : normal);
                animateFocus(v, hasFocus, 1.03f, dp(ctx, 8));
            }
        });
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (onClick != null) onClick.run(); }
        });
        return card;
    }

    public static View createStreamingCard(final Context ctx, final AppCatalog.GuestApp app,
                                           final int accent, int widthDp, int heightDp,
                                           final Runnable onClick) {
        final FrameLayout outer = new FrameLayout(ctx);
        outer.setFocusable(true);
        outer.setFocusableInTouchMode(false);
        outer.setClickable(true);
        int pad = dp(ctx, 2.5f);
        outer.setPadding(pad, pad, pad, pad);

        final Drawable normal = rounded(ctx, Color.TRANSPARENT, BORDER, 1f, 13f);
        final Drawable focused = rounded(ctx, withAlpha(accent, 42), accent, 2.5f, 13f);
        outer.setBackground(normal);

        FrameLayout inner = new FrameLayout(ctx);
        inner.setBackgroundColor(SURFACE);
        clipRounded(inner, dp(ctx, 10.5f));

        boolean hasWideBanner = app.banner != null
                && app.banner.getIntrinsicWidth() > 0
                && app.banner.getIntrinsicHeight() > 0
                && app.banner.getIntrinsicWidth() >= app.banner.getIntrinsicHeight() * 1.25f;

        if (hasWideBanner) {
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageDrawable(app.banner);
            inner.addView(iv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        } else {
            inner.setBackgroundColor(app.fallbackColor);
            if (app.icon != null) {
                ImageView iv = new ImageView(ctx);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setImageDrawable(app.icon);
                FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44));
                ilp.gravity = Gravity.CENTER;
                ilp.bottomMargin = dp(ctx, 8);
                inner.addView(iv, ilp);
            }
        }

        GradientDrawable scrim = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.argb(210, 9, 12, 18)});
        final TextView tvLabel = new TextView(ctx);
        tvLabel.setText(app.label);
        tvLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvLabel.setTextColor(Color.parseColor("#E2E8F0"));
        tvLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvLabel.setSingleLine(true);
        tvLabel.setPadding(dp(ctx, 10), dp(ctx, 12), dp(ctx, 10), dp(ctx, 6));
        tvLabel.setBackground(scrim);

        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        llp.gravity = Gravity.BOTTOM;
        inner.addView(tvLabel, llp);

        outer.addView(inner, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        outer.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, widthDp), dp(ctx, heightDp)));

        outer.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                outer.setBackground(hasFocus ? focused : normal);
                tvLabel.setTextColor(hasFocus ? Color.WHITE : Color.parseColor("#E2E8F0"));
                animateFocus(v, hasFocus, 1.05f, dp(ctx, 10));
            }
        });
        outer.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (onClick != null) onClick.run(); }
        });
        return outer;
    }

    public static TextView createModalBtn(final Context ctx, String label, final int accent,
                                          final boolean primary, final Runnable onClick) {
        final TextView b = new TextView(ctx);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        b.setTextColor(primary ? Color.parseColor("#0B0E16") : TEXT_PRIMARY);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(ctx, 14), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10));
        b.setFocusable(true);
        b.setFocusableInTouchMode(false);
        b.setClickable(true);

        final Drawable normal = rounded(ctx,
                primary ? accent : SURFACE_ELEVATED,
                primary ? accent : BORDER, 1f, 10f);
        final Drawable focused = rounded(ctx,
                primary ? accent : withAlpha(accent, 45),
                primary ? Color.WHITE : accent, 2.2f, 10f);
        b.setBackground(normal);

        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                b.setBackground(hasFocus ? focused : normal);
                animateFocus(v, hasFocus, 1.02f, dp(ctx, 6));
            }
        });
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (onClick != null) onClick.run(); }
        });
        return b;
    }
}
