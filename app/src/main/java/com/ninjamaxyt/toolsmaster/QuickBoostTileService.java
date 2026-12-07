package com.ninjamaxyt.toolsmaster;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public class QuickBoostTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTileState(Tile.STATE_INACTIVE, "Ready");
    }

    private void updateTileState(int state, String subtitle) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(state);
        tile.setLabel("Quick Boost");
        int iconRes = (state == Tile.STATE_ACTIVE)
                ? R.drawable.ic_quick_boost_active
                : R.drawable.ic_quick_boost;
        tile.setIcon(Icon.createWithResource(this, iconRes));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.setSubtitle(subtitle);
        }
        tile.updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        updateTileState(Tile.STATE_ACTIVE, "Boosting...");

        new Thread(() -> {
            boolean ready = false;
            for (int i = 0; i < 8; i++) {
                if (ModuleEngine.isShizukuReady()) {
                    ready = true;
                    break;
                }
                try { Thread.sleep(150); } catch (InterruptedException ignored) {}
            }

            if (!ready) {
                updateTileState(Tile.STATE_INACTIVE, "Enable Shizuku");
                Intent openApp = new Intent(this, MainActivity.class);
                openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                openApp.putExtra(QuickBoostReceiver.EXTRA_QUICK_BOOST, true);
                try {
                    if (Build.VERSION.SDK_INT >= 34) {
                        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
                        PendingIntent pi = PendingIntent.getActivity(this, 105, openApp, flags);
                        startActivityAndCollapse(pi);
                    } else {
                        startActivityAndCollapse(openApp);
                    }
                } catch (Throwable ignored) {}
                return;
            }

            try {
                String summary = ModuleEngine.runQuickRamAndCacheBoost(getApplicationContext());
                String shortSub = summary.replace("Boosted! ", "");
                updateTileState(Tile.STATE_ACTIVE, shortSub);
                QuickBoostReceiver.showPersistentNotification(getApplicationContext(), summary);
                try { Thread.sleep(2500); } catch (InterruptedException ignored) {}
                updateTileState(Tile.STATE_INACTIVE, "Ready");
            } catch (Throwable t) {
                updateTileState(Tile.STATE_INACTIVE, "Error");
            }
        }).start();
    }
}
