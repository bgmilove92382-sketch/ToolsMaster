package com.ninjamaxyt.toolsmaster;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.Settings;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.Locale;

import rikka.shizuku.Shizuku;

public class MainActivity extends AppCompatActivity {

    private static final String BGMI_PKG = "com.pubg.imobile";
    private static final String URL_YOUTUBE = "https://www.youtube.com/@ninjamaxyt92";
    private static final String URL_TELEGRAM = "https://t.me/ninjamaxyt92";
    private static final int SHIZUKU_REQ_CODE = 1001;

    private View gatewayContainer, dashboardContainer, circleRevealView, launchOverlay, shizukuRow, successPopupOverlay, cardSuccessPopup, supportPopupOverlay, advancePopupOverlay;
    private View btnModeLegacy, btnModeModern, btnAction, gaugeRingContainer;
    private RogLaunchView rogLaunchView;
    private TextView tvSuccessDetails, tvAdvanceSummary, tvShadowState, tvAaState;
    private TextView tvDeviceModel, tvAndroidVer, tvStorageFree, tvShizukuSub, tvModeLegacy, tvModeModern;
    private TextView tvHeroStatusTitle, tvHeroStatusSub, tvActionBtnText;
    private TextView tvValResolution, tvValGraphics, tvValFps, tvValStyle;
    private TextView btnAaDefault, btnAa2x, btnAa4x;
    private SwitchCompat swShizuku, swShadows, swAntiAliasing;

    private boolean isModernAndroidMode = true;
    private boolean isAppliedState = false;
    private String lastAppliedSignature = "";

    private int idxResolution = 0;
    private int idxGraphics = 0;
    private int idxFps = 2; // 60 FPS
    private int idxStyle = 1; // Colorful

    private boolean isShadowEnabled = false;
    private int selectedAaMode = 0; // 0 = Default, 1 = 2x, 2 = 4x

    private final String[] resLabels = {
            "Default", "640x480", "768x480", "800x600", "960x540",
            "1024x576", "1280x720", "1366x768", "1440x810", "1600x900", "1920x1080"
    };
    private static final int REQ_PICK_AIR_ZIP = 3003;
    private android.net.Uri selectedAirZipUri = null;
    private String selectedAirZipName = "";

    private final String[] gfxLabels = {
            "Air Exclusive (Beta)", "Super Smooth", "Smooth", "Balanced", "HD", "HDR"
    };
    private final int[] gfxVals = {0, 1, 2, 3, 4, 5};

    private final String[] fpsLabels = {
            "30 FPS", "40 FPS", "60 FPS", "90 FPS", "120 FPS"
    };
    private final int[] fpsVals = {4, 5, 6, 7, 8};

    private final String[] styleLabels = {
            "Classic", "Colorful", "Realistic", "Soft", "Movie"
    };
    private final int[] styleVals = {1, 2, 3, 4, 5};

    private final Shizuku.OnRequestPermissionResultListener shizukuPermListener = (requestCode, grantResult) -> {
        runOnUiThread(this::refreshShizukuToggleState);
    };

    private final Shizuku.OnBinderReceivedListener binderListener = () -> {
        runOnUiThread(this::refreshShizukuToggleState);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initWebUi();
        setupBottomSections();

        gatewayContainer = findViewById(R.id.gatewayContainer);
        dashboardContainer = findViewById(R.id.dashboardContainer);
        circleRevealView = findViewById(R.id.circleRevealView);
        launchOverlay = findViewById(R.id.launchOverlay);
        rogLaunchView = findViewById(R.id.rogLaunchView);
        successPopupOverlay = findViewById(R.id.successPopupOverlay);
        cardSuccessPopup = findViewById(R.id.cardSuccessPopup);
        supportPopupOverlay = findViewById(R.id.supportPopupOverlay);
        advancePopupOverlay = findViewById(R.id.advancePopupOverlay);
        gaugeRingContainer = findViewById(R.id.gaugeRingContainer);

        tvSuccessDetails = findViewById(R.id.tvSuccessDetails);
        tvAdvanceSummary = findViewById(R.id.tvAdvanceSummary);
        tvShadowState = findViewById(R.id.tvShadowState);
        tvAaState = findViewById(R.id.tvAaState);
        shizukuRow = findViewById(R.id.shizukuRow);

        tvDeviceModel = findViewById(R.id.tvDeviceModel);
        tvAndroidVer = findViewById(R.id.tvAndroidVer);
        tvStorageFree = findViewById(R.id.tvStorageFree);
        tvShizukuSub = findViewById(R.id.tvShizukuSub);

        tvHeroStatusTitle = findViewById(R.id.tvHeroStatusTitle);
        tvHeroStatusSub = findViewById(R.id.tvHeroStatusSub);
        tvActionBtnText = findViewById(R.id.tvActionBtnText);

        tvValResolution = findViewById(R.id.tvValResolution);
        tvValGraphics = findViewById(R.id.tvValGraphics);
        tvValFps = findViewById(R.id.tvValFps);
        tvValStyle = findViewById(R.id.tvValStyle);

        btnModeLegacy = findViewById(R.id.btnModeLegacy);
        btnModeModern = findViewById(R.id.btnModeModern);
        tvModeLegacy = findViewById(R.id.tvModeLegacy);
        tvModeModern = findViewById(R.id.tvModeModern);

        swShizuku = findViewById(R.id.swShizuku);
        swShadows = findViewById(R.id.swShadows);
        swAntiAliasing = findViewById(R.id.swAntiAliasing);

        btnAaDefault = findViewById(R.id.btnAaDefault);
        btnAa2x = findViewById(R.id.btnAa2x);
        btnAa4x = findViewById(R.id.btnAa4x);
        btnAction = findViewById(R.id.btnAction);

        ImageView ivLogo = findViewById(R.id.ivBgmiLogo);
        try {
            Drawable icon = getPackageManager().getApplicationIcon(BGMI_PKG);
            ivLogo.setImageDrawable(icon);
        } catch (Exception ignored) {}

        loadUserSelections();
        populateDeviceSpecs();
        updateGridLabels();
        updateAndroidModeUI();

        btnModeLegacy.setOnClickListener(v -> {
            isModernAndroidMode = false;
            syncApplyButtonState();
            saveUserSelections();
            updateAndroidModeUI();
        });

        btnModeModern.setOnClickListener(v -> {
            isModernAndroidMode = true;
            syncApplyButtonState();
            saveUserSelections();
            updateAndroidModeUI();
        });

        // 2x2 Grid Card Click Listeners
        findViewById(R.id.cardResolution).setOnClickListener(v -> showOptionPicker("Select Resolution", resLabels, idxResolution, which -> {
            idxResolution = which;
            updateGridLabels();
            syncApplyButtonState();
            saveUserSelections();
        }));

        findViewById(R.id.cardGraphics).setOnClickListener(v -> showOptionPicker("Select Graphics Quality", gfxLabels, idxGraphics, which -> {
            idxGraphics = which;
            updateGridLabels();
            syncApplyButtonState();
            saveUserSelections();
            if (idxGraphics == 0) {
                openAirPackFilePicker();
            }
        }));

        findViewById(R.id.cardFps).setOnClickListener(v -> showCustomFrameRateDialog());

        findViewById(R.id.cardStyle).setOnClickListener(v -> showOptionPicker("Select Color Style", styleLabels, idxStyle, which -> {
            idxStyle = which;
            updateGridLabels();
            syncApplyButtonState();
            saveUserSelections();
        }));

        // Advance Graphics Card & Header Link
        View.OnClickListener openAdvanceListener = v -> advancePopupOverlay.setVisibility(View.VISIBLE);
        findViewById(R.id.cardAdvanceGraphics).setOnClickListener(openAdvanceListener);
        findViewById(R.id.tvHeaderAdvancedLink).setOnClickListener(openAdvanceListener);

        findViewById(R.id.btnCloseAdvance).setOnClickListener(v -> advancePopupOverlay.setVisibility(View.GONE));
        advancePopupOverlay.setOnClickListener(v -> advancePopupOverlay.setVisibility(View.GONE));

        swShadows.setOnCheckedChangeListener((buttonView, isChecked) -> {
            isShadowEnabled = isChecked;
            updateAdvanceUI();
            syncApplyButtonState();
            saveUserSelections();
        });

        swAntiAliasing.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                if (selectedAaMode == 0) selectedAaMode = 1;
            } else {
                selectedAaMode = 0;
            }
            updateAdvanceUI();
            syncApplyButtonState();
            saveUserSelections();
        });

        btnAaDefault.setOnClickListener(v -> {
            selectedAaMode = 0;
            swAntiAliasing.setChecked(false);
            updateAdvanceUI();
            syncApplyButtonState();
            saveUserSelections();
        });

        btnAa2x.setOnClickListener(v -> {
            selectedAaMode = 1;
            if (!swAntiAliasing.isChecked()) swAntiAliasing.setChecked(true);
            updateAdvanceUI();
            syncApplyButtonState();
            saveUserSelections();
        });

        btnAa4x.setOnClickListener(v -> {
            selectedAaMode = 2;
            if (!swAntiAliasing.isChecked()) swAntiAliasing.setChecked(true);
            updateAdvanceUI();
            syncApplyButtonState();
            saveUserSelections();
        });

        updateAdvanceUI();

        try {
            Shizuku.addBinderReceivedListenerSticky(binderListener);
            Shizuku.addRequestPermissionResultListener(shizukuPermListener);
        } catch (Throwable ignored) {}

        swShizuku.setOnClickListener(v -> {
            refreshShizukuToggleState();
            if (!isShizukuRunning()) {
                showAlert("Shizuku Not Running", "Please open the Shizuku app and start the service first, then tap this toggle again.");
            } else if (!isShizukuGranted()) {
                try {
                    Shizuku.requestPermission(SHIZUKU_REQ_CODE);
                } catch (Throwable t) {
                    showAlert("Shizuku Error", "Unable to request Shizuku permission: " + t.getMessage());
                }
            }
        });

        // Support Card & Header Menu
        View.OnClickListener openSupportListener = v -> supportPopupOverlay.setVisibility(View.VISIBLE);
        findViewById(R.id.btnSupport).setOnClickListener(openSupportListener);
        findViewById(R.id.btnHeaderMenu).setOnClickListener(openSupportListener);

        findViewById(R.id.btnCloseSupport).setOnClickListener(v -> supportPopupOverlay.setVisibility(View.GONE));
        supportPopupOverlay.setOnClickListener(v -> supportPopupOverlay.setVisibility(View.GONE));

        findViewById(R.id.btnSupportYoutube).setOnClickListener(v -> {
            supportPopupOverlay.setVisibility(View.GONE);
            openExternalUrl(URL_YOUTUBE);
        });

        findViewById(R.id.btnSupportTelegram).setOnClickListener(v -> {
            supportPopupOverlay.setVisibility(View.GONE);
            openExternalUrl(URL_TELEGRAM);
        });

        // Default Reset Card
        findViewById(R.id.btnDefaultReset).setOnClickListener(v -> confirmAndResetGameFiles());

        findViewById(R.id.cardBgmiSelect).setOnClickListener(v -> startGatewayTransition());

        btnAction.setOnClickListener(v -> {
            if (!isAppliedState) {
                handleApplySettings();
            } else {
                startGamingLaunchAnimation();
            }
        });
    }

    private interface OnPickCallback {
        void onPicked(int index);
    }

    private void showOptionPicker(String title, String[] options, int currentIndex, OnPickCallback callback) {
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_option_buttons);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(
                (int) (getResources().getDisplayMetrics().widthPixels * 0.88),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            );
        }

        TextView tvTitle = dialog.findViewById(R.id.tvPickerTitle);
        android.widget.LinearLayout container = dialog.findViewById(R.id.llOptionButtonsContainer);
        TextView btnCancel = dialog.findViewById(R.id.btnPickerCancel);
        if (tvTitle != null) tvTitle.setText(title);

        final int[] selectedIdx = new int[]{currentIndex};
        android.widget.Button[] btns = new android.widget.Button[options.length];
        float density = getResources().getDisplayMetrics().density;

        Runnable refreshColors = () -> {
            for (int i = 0; i < btns.length; i++) {
                boolean active = (selectedIdx[0] == i);
                android.graphics.drawable.GradientDrawable pillBg = new android.graphics.drawable.GradientDrawable();
                pillBg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
                pillBg.setCornerRadius(999f * density);
                pillBg.setColor(Color.parseColor(active ? "#00E676" : "#FFFFFF"));
                btns[i].setBackground(pillBg);
                btns[i].setTextColor(Color.parseColor("#111116"));
            }
        };

        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            android.widget.Button btn = new android.widget.Button(this);
            btn.setStateListAnimator(null);
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (46 * density)
            );
            lp.bottomMargin = (int) (10 * density);
            btn.setLayoutParams(lp);
            btn.setGravity(android.view.Gravity.CENTER);
            btn.setText(options[i]);
            btn.setAllCaps(false);
            btn.setTextSize(15f);
            btn.setTypeface(null, android.graphics.Typeface.BOLD);

            btn.setOnClickListener(v -> {
                selectedIdx[0] = idx;
                refreshColors.run();
                callback.onPicked(idx);
                v.postDelayed(dialog::dismiss, 180);
            });
            btns[i] = btn;
            container.addView(btn);
        }

        refreshColors.run();
        if (btnCancel != null) btnCancel.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private static final String PREFS_NAME = "ToolsMasterPrefs";

    private void saveUserSelections() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                .putBoolean("isModernAndroidMode", isModernAndroidMode)
                .putInt("idxResolution", idxResolution)
                .putInt("idxGraphics", idxGraphics)
                .putInt("idxFps", idxFps)
                .putInt("idxStyle", idxStyle)
                .putBoolean("isShadowEnabled", isShadowEnabled)
                .putInt("selectedAaMode", selectedAaMode)
                .apply();
    }

    private void loadUserSelections() {
        android.content.SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        isModernAndroidMode = prefs.getBoolean("isModernAndroidMode", Build.VERSION.SDK_INT >= Build.VERSION_CODES.R);
        idxResolution = prefs.getInt("idxResolution", 0);
        idxGraphics = prefs.getInt("idxGraphics", 0);
        idxFps = prefs.getInt("idxFps", 2);
        idxStyle = prefs.getInt("idxStyle", 1);
        isShadowEnabled = prefs.getBoolean("isShadowEnabled", false);
        selectedAaMode = prefs.getInt("selectedAaMode", 0);
    }

    private void clearUserSelections() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().clear().apply();
    }

    private void populateDeviceSpecs() {
        String brand = Build.MANUFACTURER != null && !Build.MANUFACTURER.isEmpty()
                ? Build.MANUFACTURER.substring(0, 1).toUpperCase(Locale.US) + Build.MANUFACTURER.substring(1)
                : "";
        tvDeviceModel.setText((brand + " " + Build.MODEL).trim());
        tvAndroidVer.setText(Build.VERSION.RELEASE);
        try {
            StatFs stat = new StatFs(Environment.getExternalStorageDirectory().getPath());
            double freeGb = (stat.getAvailableBlocksLong() * stat.getBlockSizeLong()) / (1024.0 * 1024.0 * 1024.0);
            tvStorageFree.setText(String.format(Locale.US, "Free: %.1f GB", freeGb));
        } catch (Exception e) {
            tvStorageFree.setText("Free: Available");
        }
    }

    private void updateGridLabels() {
        tvValResolution.setText(resLabels[idxResolution]);
        tvValGraphics.setText(gfxLabels[idxGraphics]);
        tvValFps.setText(fpsLabels[idxFps]);
        tvValStyle.setText(styleLabels[idxStyle]);
    }

    private void updateAdvanceUI() {
        if (isShadowEnabled) {
            swShadows.setThumbTintList(ColorStateList.valueOf(Color.parseColor("#00E676")));
            swShadows.setTrackTintList(ColorStateList.valueOf(Color.parseColor("#1B5E20")));
            tvShadowState.setText("Enabled");
            tvShadowState.setTextColor(Color.parseColor("#00E676"));
        } else {
            swShadows.setThumbTintList(ColorStateList.valueOf(Color.parseColor("#94A3B8")));
            swShadows.setTrackTintList(ColorStateList.valueOf(Color.parseColor("#1E293B")));
            tvShadowState.setText("Default");
            tvShadowState.setTextColor(Color.parseColor("#94A3B8"));
        }

        boolean aaOn = selectedAaMode > 0;
        if (aaOn) {
            swAntiAliasing.setThumbTintList(ColorStateList.valueOf(Color.parseColor("#00E676")));
            swAntiAliasing.setTrackTintList(ColorStateList.valueOf(Color.parseColor("#1B5E20")));
            tvAaState.setText(selectedAaMode == 1 ? "Enabled (2x)" : "Enabled (4x)");
            tvAaState.setTextColor(Color.parseColor("#00E676"));
        } else {
            swAntiAliasing.setThumbTintList(ColorStateList.valueOf(Color.parseColor("#94A3B8")));
            swAntiAliasing.setTrackTintList(ColorStateList.valueOf(Color.parseColor("#1E293B")));
            tvAaState.setText("Default");
            tvAaState.setTextColor(Color.parseColor("#94A3B8"));
        }

        styleAaPill(btnAaDefault, selectedAaMode == 0);
        styleAaPill(btnAa2x, selectedAaMode == 1);
        styleAaPill(btnAa4x, selectedAaMode == 2);

        if (!isShadowEnabled && selectedAaMode == 0) {
            tvAdvanceSummary.setText("Shadows & Anti-Aliasing");
        } else {
            String sText = isShadowEnabled ? "Shadow: On" : "Shadow: Default";
            String aText = selectedAaMode == 0 ? "AA: Default" : (selectedAaMode == 1 ? "AA: 2x" : "AA: 4x");
            tvAdvanceSummary.setText(sText + " • " + aText);
        }
    }

    private void styleAaPill(TextView pill, boolean active) {
        if (active) {
            pill.setBackgroundResource(R.drawable.bg_neon_pill_purple);
            pill.setTextColor(Color.parseColor("#FFFFFF"));
        } else {
            pill.setBackgroundResource(R.drawable.bg_neon_pill_dark);
            pill.setTextColor(Color.parseColor("#CBD5E1"));
        }
    }

    private void setAppliedVisualState(boolean applied) {
        isAppliedState = applied;
        if (applied) {
            btnAction.setBackgroundResource(R.drawable.bg_neon_cta_launch);
            tvActionBtnText.setText("LAUNCH GAME");
            gaugeRingContainer.setBackgroundResource(R.drawable.bg_gauge_ring_ready);
            tvHeroStatusTitle.setText("Optimized & Ready");
            tvHeroStatusTitle.setTextColor(Color.parseColor("#00E676"));
            tvHeroStatusSub.setText("Tap Launch Game Below");
        } else {
            btnAction.setBackgroundResource(R.drawable.bg_neon_cta_apply);
            tvActionBtnText.setText("APPLY SETTINGS TO GAME");
            gaugeRingContainer.setBackgroundResource(R.drawable.bg_gauge_ring);
            tvHeroStatusTitle.setText("Ready to Optimize");
            tvHeroStatusTitle.setTextColor(Color.parseColor("#FFFFFF"));
            tvHeroStatusSub.setText("Tap to Apply Settings");
        }
    }

    private void syncApplyButtonState() {
        if (!lastAppliedSignature.isEmpty()) {
            setAppliedVisualState(getCurrentSelectionSignature().equals(lastAppliedSignature));
        } else {
            setAppliedVisualState(false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshShizukuToggleState();
    }

    private void openExternalUrl(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Unable to open link", Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmAndResetGameFiles() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Default Reset")
                .setMessage("This will remove patched graphics & resolution files (Active.sav, GameUserSettings.ini, UserCustom.ini). BGMI will restore default settings automatically when opened. Continue?")
                .setPositiveButton("RESET NOW", (dialog, which) -> performDefaultReset())
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void performDefaultReset() {
        if (isModernAndroidMode) {
            if (!isShizukuRunning()) {
                showAlert("Shizuku Not Running", "Please start Shizuku first to reset game files.");
                return;
            }
            if (!isShizukuGranted()) {
                showAlert("Shizuku Permission Required", "Please enable the Shizuku toggle first.");
                return;
            }
        } else {
            if (!checkLegacyStoragePermission()) {
                requestLegacyStoragePermission();
                return;
            }
        }

        new Thread(() -> {
            try {
                ConfigEngine.resetToDefault(BGMI_PKG, isModernAndroidMode);
                runOnUiThread(() -> {
                    lastAppliedSignature = "";
                    idxResolution = 0;
                    idxGraphics = 0;
                    idxFps = 2;
                    idxStyle = 1;
                    updateGridLabels();
                    isShadowEnabled = false;
                    selectedAaMode = 0;
                    swShadows.setChecked(false);
                    swAntiAliasing.setChecked(false);
                    updateAdvanceUI();
                    setAppliedVisualState(false);
                    selectedAirZipUri = null;
                    selectedAirZipName = "";
                    clearUserSelections();
                    Toast.makeText(this, "Game config reset to Default!", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    String msg = e.getMessage() != null ? e.getMessage() : "Reset failed";
                    showAlert("Reset Failed", msg);
                });
            }
        }).start();
    }

    private void startGatewayTransition() {
        ObjectAnimator anim = ObjectAnimator.ofPropertyValuesHolder(
                circleRevealView,
                PropertyValuesHolder.ofFloat("scaleX", 0f, 12f),
                PropertyValuesHolder.ofFloat("scaleY", 0f, 12f),
                PropertyValuesHolder.ofFloat("alpha", 0.35f, 1f)
        );
        anim.setDuration(550);
        anim.setInterpolator(new AccelerateDecelerateInterpolator());
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (isBgmiInstalled()) {
                    gatewayContainer.setVisibility(View.GONE);
                    dashboardContainer.setVisibility(View.VISIBLE);
                    refreshShizukuToggleState();
                } else {
                    circleRevealView.setScaleX(0f);
                    circleRevealView.setScaleY(0f);
                    showAlert("Failed: Game Not Installed", "BGMI (com.pubg.imobile) is not installed on this device. Please install BGMI first.");
                }
            }
        });
        anim.start();
    }

    private boolean isBgmiInstalled() {
        try {
            getPackageManager().getPackageInfo(BGMI_PKG, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void updateAndroidModeUI() {
        if (isModernAndroidMode) {
            btnModeModern.setBackgroundResource(R.drawable.bg_neon_pill_purple);
            tvModeModern.setTextColor(Color.parseColor("#FFFFFF"));
            btnModeLegacy.setBackgroundResource(R.drawable.bg_neon_pill_dark);
            tvModeLegacy.setTextColor(Color.parseColor("#CBD5E1"));
            shizukuRow.setVisibility(View.VISIBLE);
            refreshShizukuToggleState();
        } else {
            btnModeLegacy.setBackgroundResource(R.drawable.bg_neon_pill_purple);
            tvModeLegacy.setTextColor(Color.parseColor("#FFFFFF"));
            btnModeModern.setBackgroundResource(R.drawable.bg_neon_pill_dark);
            tvModeModern.setTextColor(Color.parseColor("#CBD5E1"));
            shizukuRow.setVisibility(View.GONE);
        }
    }

    private boolean isShizukuRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isShizukuGranted() {
        try {
            return isShizukuRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private void refreshShizukuToggleState() {
        if (swShizuku == null) return;
        boolean granted = isShizukuGranted();
        swShizuku.setChecked(granted);
        if (granted) {
            swShizuku.setThumbTintList(ColorStateList.valueOf(Color.parseColor("#FFFFFF")));
            swShizuku.setTrackTintList(ColorStateList.valueOf(Color.parseColor("#00E676")));
            tvShizukuSub.setText("Permission Granted");
            tvShizukuSub.setTextColor(Color.parseColor("#00E676"));
        } else {
            swShizuku.setThumbTintList(ColorStateList.valueOf(Color.parseColor("#FF3B30")));
            swShizuku.setTrackTintList(ColorStateList.valueOf(Color.parseColor("#5C1916")));
            tvShizukuSub.setText(isShizukuRunning() ? "Permission Off (Tap switch to Allow)" : "Shizuku Not Running");
            tvShizukuSub.setTextColor(Color.parseColor("#FF5252"));
        }
    }

    private void openAirPackFilePicker() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Air Exclusive (Beta)")
                .setMessage("Select your Potato Graphics (.zip) file. Version will be matched against installed BGMI before deploying the .pak file.")
                .setPositiveButton("SELECT FILE", (d, w) -> {
                    try {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("application/zip");
                        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
                        startActivityForResult(intent, REQ_PICK_AIR_ZIP);
                    } catch (Exception e) {
                        Toast.makeText(this, "Unable to open file picker", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private String getBgmiVersionName() {
        try {
            android.content.pm.PackageInfo pInfo = getPackageManager().getPackageInfo(BGMI_PKG, 0);
            return pInfo.versionName != null ? pInfo.versionName : "";
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_AIR_ZIP && resultCode == RESULT_OK && data != null && data.getData() != null) {
            selectedAirZipUri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(selectedAirZipUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            String name = "Selected Pack";
            try (android.database.Cursor c = getContentResolver().query(selectedAirZipUri, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0 && c.getString(idx) != null) name = c.getString(idx);
                }
            } catch (Exception ignored) {}
            selectedAirZipName = name;
            Toast.makeText(this, "Pack selected: " + selectedAirZipName + " — Tap APPLY SETTINGS TO GAME", Toast.LENGTH_LONG).show();
        }
    }

    private void handleApplySettings() {
        if (isModernAndroidMode) {
            if (!isShizukuRunning()) {
                showAlert("Shizuku Not Running", "Shizuku setup is not active. Please start Shizuku and enable the toggle.");
                return;
            }
            if (!isShizukuGranted()) {
                showAlert("Shizuku Permission Required", "Please enable the Shizuku toggle to grant permission.");
                return;
            }
        } else {
            if (!checkLegacyStoragePermission()) {
                requestLegacyStoragePermission();
                return;
            }
        }

        String selectedRes = resLabels[idxResolution];
        int gfx = gfxVals[idxGraphics];
        int fps = fpsVals[idxFps];
        int style = styleVals[idxStyle];

        btnAction.setEnabled(false);
        tvActionBtnText.setText("APPLYING LIVE PATCH...");

        final boolean isAirExclusive = (idxGraphics == 0);
        final android.net.Uri airUri = selectedAirZipUri;

        new Thread(() -> {
            try {
                if (isAirExclusive) {
                    ConfigEngine.deployAirExclusiveZip(this, BGMI_PKG, airUri, isModernAndroidMode);
                }
                int effectiveGfx = isAirExclusive ? 1 : gfx;
                ConfigEngine.patchAndApplyLive(this, BGMI_PKG, selectedRes, effectiveGfx, fps, style, isShadowEnabled, selectedAaMode, isModernAndroidMode);
                runOnUiThread(() -> {
                    btnAction.setEnabled(true);
                    lastAppliedSignature = getCurrentSelectionSignature();
                    setAppliedVisualState(true);
                    String aaText = selectedAaMode == 0 ? "AA Default" : (selectedAaMode == 1 ? "AA 2x" : "AA 4x");
                    String summary = fpsLabels[idxFps] + " • " + gfxLabels[idxGraphics] + " • " + aaText;
                    showSuccessPopup(summary);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnAction.setEnabled(true);
                    setAppliedVisualState(false);
                    String msg = e.getMessage() != null ? e.getMessage() : "Shizuku shell execution failed";
                    showAlert("Apply Failed", msg);
                });
            }
        }).start();
    }

    private String getCurrentSelectionSignature() {
        return isModernAndroidMode + "_"
                + idxResolution + "_"
                + idxGraphics + "_"
                + idxFps + "_"
                + idxStyle + "_"
                + isShadowEnabled + "_"
                + selectedAaMode;
    }

    private void showSuccessPopup(String summary) {
        tvSuccessDetails.setText(summary);
        successPopupOverlay.setVisibility(View.VISIBLE);
        successPopupOverlay.setAlpha(0f);
        cardSuccessPopup.setScaleX(0.75f);
        cardSuccessPopup.setScaleY(0.75f);

        successPopupOverlay.animate().alpha(1f).setDuration(200).start();
        cardSuccessPopup.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(280)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .start();

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            successPopupOverlay.animate().alpha(0f).setDuration(220).withEndAction(() -> {
                successPopupOverlay.setVisibility(View.GONE);
            }).start();
        }, 1600);
    }

    private void startGamingLaunchAnimation() {
        launchOverlay.setVisibility(View.VISIBLE);
        launchOverlay.setAlpha(1f);
        rogLaunchView.setProgress(0f);

        ValueAnimator rogAnim = ValueAnimator.ofFloat(0f, 1f);
        rogAnim.setDuration(2600);
        rogAnim.setInterpolator(new AccelerateDecelerateInterpolator());
        rogAnim.addUpdateListener(animation -> {
            float val = (float) animation.getAnimatedValue();
            rogLaunchView.setProgress(val);
        });
        rogAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                Intent launch = getPackageManager().getLaunchIntentForPackage(BGMI_PKG);
                if (launch != null) {
                    startActivity(launch);
                } else {
                    showAlert("Failed: Game Not Installed", "BGMI could not be launched.");
                }
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    launchOverlay.setVisibility(View.GONE);
                }, 400);
            }
        });
        rogAnim.start();
    }

    private boolean checkLegacyStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestLegacyStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, 2002);
        }
    }

    private void showAlert(String title, String message) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            Shizuku.removeBinderReceivedListener(binderListener);
            Shizuku.removeRequestPermissionResultListener(shizukuPermListener);
        } catch (Throwable ignored) {}
    }

    private void showCustomFrameRateDialog() {
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_frame_rate);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            dialog.getWindow().setLayout(
                (int) (getResources().getDisplayMetrics().widthPixels * 0.88),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            );
        }

        android.widget.Button b30 = dialog.findViewById(R.id.btnFps30);
        android.widget.Button b40 = dialog.findViewById(R.id.btnFps40);
        android.widget.Button b60 = dialog.findViewById(R.id.btnFps60);
        android.widget.Button b90 = dialog.findViewById(R.id.btnFps90);
        android.widget.Button b120 = dialog.findViewById(R.id.btnFps120);
        android.widget.TextView btnCancel = dialog.findViewById(R.id.btnCancel);

        android.widget.Button[] btns = new android.widget.Button[]{b30, b40, b60, b90, b120};
        int[] targetIndices = new int[]{0, 1, 2, 3, 4};

        Runnable refreshColors = () -> {
            for (int i = 0; i < btns.length; i++) {
                boolean active = (idxFps == targetIndices[i]);
                btns[i].setBackgroundTintList(ColorStateList.valueOf(
                    Color.parseColor(active ? "#00E676" : "#FFFFFF")
                ));
                btns[i].setTextColor(Color.parseColor("#111116"));
            }
        };
        refreshColors.run();

        for (int i = 0; i < btns.length; i++) {
            final int idx = i;
            btns[i].setOnClickListener(v -> {
                idxFps = targetIndices[idx];
                refreshColors.run();
                updateGridLabels();
                syncApplyButtonState();
            saveUserSelections();
                v.postDelayed(dialog::dismiss, 180);
            });
        }

        if (btnCancel != null) btnCancel.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private void setupBottomSections() {
        android.view.View infoSec = findViewById(R.id.infoSectionContainer);
        android.view.View bgmiSec = findViewById(R.id.bgmiSectionContainer);
        android.view.View perfSec = findViewById(R.id.performanceSectionContainer);
        android.view.View modSec = findViewById(R.id.modulesSectionContainer);

        android.widget.Button bInfo = findViewById(R.id.tabInfo);
        android.widget.Button bBgmi = findViewById(R.id.tabBgmi);
        android.widget.Button bPerf = findViewById(R.id.tabPerformance);
        android.widget.Button bMod = findViewById(R.id.tabModules);

        if (infoSec == null || bgmiSec == null || perfSec == null || modSec == null) return;

        populateInfoSection();

        android.view.View.OnClickListener switcher = v -> {
            infoSec.setVisibility(v.getId() == R.id.tabInfo ? android.view.View.VISIBLE : android.view.View.GONE);
            bgmiSec.setVisibility(v.getId() == R.id.tabBgmi ? android.view.View.VISIBLE : android.view.View.GONE);
            perfSec.setVisibility(v.getId() == R.id.tabPerformance ? android.view.View.VISIBLE : android.view.View.GONE);
            modSec.setVisibility(v.getId() == R.id.tabModules ? android.view.View.VISIBLE : android.view.View.GONE);
            if (v.getId() == R.id.tabInfo) {
                populateInfoSection();
            }
        };

        if (bInfo != null) bInfo.setOnClickListener(switcher);
        if (bBgmi != null) bBgmi.setOnClickListener(switcher);
        if (bPerf != null) bPerf.setOnClickListener(switcher);
        if (bMod != null) bMod.setOnClickListener(switcher);
    }

    private void populateInfoSection() {
        android.widget.TextView tvShizuku = findViewById(R.id.tvShizukuStatusInfo);
        android.widget.TextView tvDevice = findViewById(R.id.tvDeviceInfoDetails);

        boolean shizukuReady = false;
        try {
            if (rikka.shizuku.Shizuku.pingBinder()) {
                shizukuReady = rikka.shizuku.Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED;
            }
        } catch (Throwable ignored) {}

        if (tvShizuku != null) {
            tvShizuku.setText("Shizuku Status: " + (shizukuReady ? "Connected & Granted" : "Not Connected / Permission Needed"));
        }

        if (tvDevice != null) {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            if (am != null) am.getMemoryInfo(mi);
            long totalRamGb = mi.totalMem / (1024L * 1024L * 1024L);

            android.os.StatFs stat = new android.os.StatFs(android.os.Environment.getExternalStorageDirectory().getPath());
            long availStorageGb = stat.getAvailableBytes() / (1024L * 1024L * 1024L);

            String info = "Model: " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                    + "\nAndroid Version: " + android.os.Build.VERSION.RELEASE + " (SDK " + android.os.Build.VERSION.SDK_INT + ")"
                    + "\nTotal RAM: " + totalRamGb + " GB"
                    + "\nFree Storage: " + availStorageGb + " GB";
            tvDevice.setText(info);
        }
    }


    private WebView webView;
    private static final int REQ_SHIZUKU_PERM = 4001;
    private static final int REQ_PICK_AIR_ZIP = 3003;
    private android.net.Uri selectedAirZipUri;
    private static final String BGMI_PKG = "com.pubg.imobile";

    private final rikka.shizuku.Shizuku.OnRequestPermissionResultListener shizukuPermListener = (requestCode, grantResult) -> {
        if (requestCode == REQ_SHIZUKU_PERM) {
            pushShizukuAndDeviceStateToWeb();
        }
    };

    private void initWebUi() {
        webView = new WebView(this);
        setContentView(webView);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pushShizukuAndDeviceStateToWeb();
            }
        });
        webView.addJavascriptInterface(new NativeBridge(), "AndroidBridge");
        try {
            rikka.shizuku.Shizuku.addRequestPermissionResultListener(shizukuPermListener);
        } catch (Throwable ignored) {}
        webView.loadUrl("file:///android_asset/index.html");
    }

    private boolean isShizukuConnectedAndGranted() {
        try {
            if (!rikka.shizuku.Shizuku.pingBinder()) return false;
            if (rikka.shizuku.Shizuku.isPreV11()) return true;
            return rikka.shizuku.Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private void pushShizukuAndDeviceStateToWeb() {
        if (webView == null) return;
        boolean connected = isShizukuConnectedAndGranted();
        String statusText = connected ? "Running" : "Not connected";
        String chipText = connected ? "Shizuku service active" : "Waiting for Shizuku connection";

        android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        long ramTotGb = Math.max(1L, mi.totalMem / (1024L * 1024L * 1024L));
        long ramAvailGb = mi.availMem / (1024L * 1024L * 1024L);
        long ramUsedGb = Math.max(0L, ramTotGb - ramAvailGb);
        int ramPct = (int) Math.min(100L, Math.max(0L, (ramUsedGb * 100L) / ramTotGb));

        android.os.StatFs stat = new android.os.StatFs(android.os.Environment.getExternalStorageDirectory().getPath());
        long stTotGb = Math.max(1L, stat.getTotalBytes() / (1024L * 1024L * 1024L));
        long stFreeGb = stat.getAvailableBytes() / (1024L * 1024L * 1024L);
        long stUsedGb = Math.max(0L, stTotGb - stFreeGb);
        int stPct = (int) Math.min(100L, Math.max(0L, (stUsedGb * 100L) / stTotGb));

        String kernel = System.getProperty("os.version");
        if (kernel == null || kernel.isEmpty()) kernel = "Unavailable";

        String json = "{"
                + "\"model\":\"" + escapeJs(android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL) + "\","
                + "\"android\":\"Android " + escapeJs(android.os.Build.VERSION.RELEASE) + "\","
                + "\"kernel\":\"" + escapeJs(kernel) + "\","
                + "\"sdk\":\"SDK " + android.os.Build.VERSION.SDK_INT + "\","
                + "\"ramTotal\":\"" + ramTotGb + " GB\","
                + "\"ramUsed\":\"" + ramUsedGb + " GB\","
                + "\"ramFree\":\"" + ramAvailGb + " GB\","
                + "\"ramPct\":" + ramPct + ","
                + "\"storageTotal\":\"" + stTotGb + " GB\","
                + "\"storageUsed\":\"" + stUsedGb + " GB\","
                + "\"storageFree\":\"" + stFreeGb + " GB\","
                + "\"storagePct\":" + stPct
                + "}";

        String js = "if (window.onNativeShizukuUpdate) window.onNativeShizukuUpdate("
                + connected + ", '" + escapeJs(statusText) + "', '" + escapeJs(chipText) + "', '" + escapeJs(json) + "');";
        webView.post(() -> webView.evaluateJavascript(js, null));
    }

    private String escapeJs(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ");
    }

    @Override
    protected void onResume() {
        super.onResume();
        pushShizukuAndDeviceStateToWeb();
    }

    @Override
    protected void onDestroy() {
        try {
            rikka.shizuku.Shizuku.removeRequestPermissionResultListener(shizukuPermListener);
        } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_AIR_ZIP && resultCode == RESULT_OK && data != null && data.getData() != null) {
            selectedAirZipUri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(selectedAirZipUri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {}
            String name = "Selected Pack.zip";
            try (android.database.Cursor c = getContentResolver().query(selectedAirZipUri, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0 && c.getString(idx) != null) name = c.getString(idx);
                }
            } catch (Throwable ignored) {}
            final String safeName = escapeJs(name);
            if (webView != null) {
                webView.post(() -> webView.evaluateJavascript("if(window.onAirZipPicked) window.onAirZipPicked('" + safeName + "');", null));
            }
        }
    }

    private class NativeBridge {
        @JavascriptInterface
        public void refreshShizukuStatus() {
            runOnUiThread(() -> pushShizukuAndDeviceStateToWeb());
        }

        @JavascriptInterface
        public void requestShizukuPermission() {
            runOnUiThread(() -> {
                try {
                    if (!rikka.shizuku.Shizuku.pingBinder()) {
                        pushShizukuAndDeviceStateToWeb();
                        android.widget.Toast.makeText(MainActivity.this, "Shizuku service is not running", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (rikka.shizuku.Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        pushShizukuAndDeviceStateToWeb();
                        android.widget.Toast.makeText(MainActivity.this, "Shizuku service running", android.widget.Toast.LENGTH_SHORT).show();
                    } else {
                        rikka.shizuku.Shizuku.requestPermission(REQ_SHIZUKU_PERM);
                    }
                } catch (Throwable t) {
                    pushShizukuAndDeviceStateToWeb();
                    android.widget.Toast.makeText(MainActivity.this, "Shizuku request failed: " + t.getMessage(), android.widget.Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void pickAirZipFile() {
            runOnUiThread(() -> {
                android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                intent.setType("application/zip");
                intent.putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
                startActivityForResult(intent, REQ_PICK_AIR_ZIP);
            });
        }

        @JavascriptInterface
        public void applyBgmiSettings(String cfgJson) {
            new Thread(() -> {
                try {
                    org.json.JSONObject o = new org.json.JSONObject(cfgJson);
                    String quality = o.optString("quality", "Smooth");
                    String res = o.optString("resolution", "Default").replace("×", "x");
                    int fps = Integer.parseInt(o.optString("fps", "60 FPS").replaceAll("[^0-9]", ""));
                    String styleStr = o.optString("style", "Colorful");
                    int style = styleStr.equals("Classic") ? 1 : styleStr.equals("Colorful") ? 2 : styleStr.equals("Realistic") ? 3 : styleStr.equals("Soft") ? 4 : 5;
                    boolean shadows = o.optBoolean("shadows", false);
                    boolean aa = o.optBoolean("aa", false);
                    String aaLvl = o.optString("aaLevel", "Default");
                    int aaMode = aa ? (aaLvl.equals("4x") ? 2 : 1) : 0;
                    boolean useShizuku = isShizukuConnectedAndGranted();

                    boolean isAir = "Air Exclusive (Beta)".equals(quality);
                    if (isAir) {
                        ConfigEngine.deployAirExclusiveZip(MainActivity.this, BGMI_PKG, selectedAirZipUri, useShizuku);
                    }
                    int gfx = isAir ? 1 : ("Super Smooth".equals(quality) ? 1 : "Smooth".equals(quality) ? 2 : "Balanced".equals(quality) ? 3 : "HD".equals(quality) ? 4 : 5);
                    ConfigEngine.patchAndApplyLive(MainActivity.this, BGMI_PKG, res, gfx, fps, style, shadows, aaMode, useShizuku);
                    runOnUiThread(() -> android.widget.Toast.makeText(MainActivity.this, isAir ? "Air Exclusive applied to BGMI" : "BGMI settings applied", android.widget.Toast.LENGTH_SHORT).show());
                } catch (Throwable t) {
                    runOnUiThread(() -> android.widget.Toast.makeText(MainActivity.this, "Apply error: " + t.getMessage(), android.widget.Toast.LENGTH_LONG).show());
                }
            }).start();
        }
    }

}
