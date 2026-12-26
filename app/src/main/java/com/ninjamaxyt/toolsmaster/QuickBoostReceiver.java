package com.ninjamaxyt.toolsmaster;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;

public class QuickBoostReceiver extends BroadcastReceiver {

    public static final String ACTION_QUICK_BOOST = "com.ninjamaxyt.toolsmaster.ACTION_QUICK_BOOST";
    public static final String EXTRA_QUICK_BOOST = "quick_boost";
    public static final String CHANNEL_ID = "toolsmaster_quick_boost";
    public static final int NOTIF_ID = 7099;
    private static final String PREFS = "tm_quick_boost";
    private static final String KEY_ENABLED = "notif_boost_enabled";
    private static final String KEY_EXCLUDES = "custom_exclude_pkgs";

    public static boolean isEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply();
        if (enabled) {
            showPersistentNotification(ctx, "Tap to boost RAM & trim cache · or tap Boost & Clear");
        } else {
            cancelNotification(ctx);
        }
    }

    public static String getCustomExcludes(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_EXCLUDES, "");
    }

    public static void setCustomExcludes(Context ctx, String csv) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_EXCLUDES, csv == null ? "" : csv.trim())
                .apply();
    }

    public static void cancelNotification(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Throwable ignored) {}
    }

    public static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "Quick RAM & Cache Boost",
                        NotificationManager.IMPORTANCE_LOW
                );
                ch.setDescription("One-tap background app cleaner and cache trimmer");
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        }
    }

    public static void showPersistentNotification(Context ctx, String statusText) {
        if (!isEnabled(ctx)) return;
        try {
            ensureChannel(ctx);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                piFlags |= PendingIntent.FLAG_IMMUTABLE;
            }

            Intent openAppIntent = new Intent(ctx, MainActivity.class);
            openAppIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            openAppIntent.putExtra(EXTRA_QUICK_BOOST, true);
            PendingIntent contentPi = PendingIntent.getActivity(ctx, 100, openAppIntent, piFlags);

            Intent actionIntent = new Intent(ctx, QuickBoostReceiver.class);
            actionIntent.setAction(ACTION_QUICK_BOOST);
            PendingIntent actionPi = PendingIntent.getBroadcast(ctx, 101, actionIntent, piFlags);

            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_quick_boost)
                .setLargeIcon(android.graphics.BitmapFactory.decodeResource(ctx.getResources(), R.drawable.app_logo))
                    .setColor(0xFF2563EB)
                    .setContentTitle("Tools Master · Quick Boost")
                    .setContentText(statusText)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(statusText))
                    .setContentIntent(contentPi)
                    .addAction(android.R.drawable.ic_delete, "⚡ Boost & Clear", actionPi)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setPriority(NotificationCompat.PRIORITY_LOW);

            nm.notify(NOTIF_ID, b.build());
        } catch (Throwable ignored) {}
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_QUICK_BOOST.equals(intent.getAction())) return;

        final PendingResult pending = goAsync();
        final Context appCtx = context.getApplicationContext();
        showPersistentNotification(appCtx, "Checking Shizuku & cleaning background apps...");

        new Thread(() -> {
            try {
                boolean ready = false;
                for (int i = 0; i < 10; i++) {
                    if (ModuleEngine.isShizukuReady()) {
                        ready = true;
                        break;
                    }
                    try { Thread.sleep(200); } catch (InterruptedException ignored) {}
                }

                if (!ready) {
                    showPersistentNotification(appCtx, "Shizuku not active · Tap notification to open Tools Master");
                    return;
                }

                String summary = ModuleEngine.runQuickRamAndCacheBoost(appCtx);
                showPersistentNotification(appCtx, summary);
            } catch (Throwable t) {
                showPersistentNotification(appCtx, "Boost error: " + t.getMessage());
            } finally {
                try { pending.finish(); } catch (Throwable ignored) {}
            }
        }).start();
    }
}
