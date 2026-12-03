package com.ninjamaxyt.toolsmaster;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import rikka.shizuku.Shizuku;

public class MainActivity extends AppCompatActivity {

    private static final String BGMI_PKG = "com.pubg.imobile";
    private static final String URL_YOUTUBE = "https://www.youtube.com/@ninjamaxyt92";
    private static final String URL_TELEGRAM = "https://t.me/ninjamaxyt92";
    private static final int SHIZUKU_REQ_CODE = 1001;

    private View gatewayContainer, dashboardContainer, circleRevealView, launchOverlay, shizukuRow, successPopupOverlay, cardSuccessPopup, supportPopupOverlay, advancePopupOverlay;
    private RogLaunchView rogLaunchView;
    private TextView tvSuccessDetails, tvAdvanceSummary, tvShadowState, tvAaState;
    private TextView tvDeviceInfo, tvShizukuSub, btnModeLegacy, btnModeModern;
    private TextView btnAaDefault, btnAa2x, btnAa4x;
    private SwitchCompat swShizuku, swShadows, swAntiAliasing;
    private Spinner spResolution, spGraphics, spFps, spStyle;
    private Button btnAction;

    private boolean isModernAndroidMode = true;
    private boolean isAppliedState = false;
    private String lastAppliedSignature = "";

    // Advance Graphics State: shadowEnabled (false=Default, true=Enable), aaMode (0=Default, 1=2x, 2=4x)
    private boolean isShadowEnabled = false;
    private int selectedAaMode = 0;

    private final String[] resLabels = {
            "Default", "640x480", "768x480", "800x600", "960x540",
            "1024x576", "1280x720", "1366x768", "1440x810", "1600x900", "1920x1080"
    };
    private final String[] gfxLabels = {
            "Super Smooth", "Smooth", "Balanced", "HD", "HDR"
    };
    private final int[] gfxVals = {1, 2, 3, 4, 5};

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
        setContentView(R.layout.activity_main);

        gatewayContainer = findViewById(R.id.gatewayContainer);
        dashboardContainer = findViewById(R.id.dashboardContainer);
        circleRevealView = findViewById(R.id.circleRevealView);
        launchOverlay = findViewById(R.id.launchOverlay);
        rogLaunchView = findViewById(R.id.rogLaunchView);
        successPopupOverlay = findViewById(R.id.successPopupOverlay);
        cardSuccessPopup = findViewById(R.id.cardSuccessPopup);
        supportPopupOverlay = findViewById(R.id.supportPopupOverlay);
        advancePopupOverlay = findViewById(R.id.advancePopupOverlay);
        tvSuccessDetails = findViewById(R.id.tvSuccessDetails);
        tvAdvanceSummary = findViewById(R.id.tvAdvanceSummary);
        tvShadowState = findViewById(R.id.tvShadowState);
        tvAaState = findViewById(R.id.tvAaState);
        shizukuRow = findViewById(R.id.shizukuRow);

        tvDeviceInfo = findViewById(R.id.tvDeviceInfo);
        tvShizukuSub = findViewById(R.id.tvShizukuSub);
        btnModeLegacy = findViewById(R.id.btnModeLegacy);
        btnModeModern = findViewById(R.id.btnModeModern);
        swShizuku = findViewById(R.id.swShizuku);
        swShadows = findViewById(R.id.swShadows);
        swAntiAliasing = findViewById(R.id.swAntiAliasing);

        btnAaDefault = findViewById(R.id.btnAaDefault);
        btnAa2x = findViewById(R.id.btnAa2x);
        btnAa4x = findViewById(R.id.btnAa4x);

        spResolution = findViewById(R.id.spResolution);
        spGraphics = findViewById(R.id.spGraphics);
        spFps = findViewById(R.id.spFps);
        spStyle = findViewById(R.id.spStyle);
        btnAction = findViewById(R.id.btnAction);

        ImageView ivLogo = findViewById(R.id.ivBgmiLogo);
        try {
            Drawable icon = getPackageManager().getApplicationIcon(BGMI_PKG);
            ivLogo.setImageDrawable(icon);
        } catch (Exception ignored) {}

        tvDeviceInfo.setText("Device: " + Build.MANUFACTURER.toUpperCase() + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + ")");

        isModernAndroidMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
        updateAndroidModeUI();

        btnModeLegacy.setOnClickListener(v -> {
            isModernAndroidMode = false;
            syncApplyButtonState();
            updateAndroidModeUI();
        });

        btnModeModern.setOnClickListener(v -> {
            isModernAndroidMode = true;
            syncApplyButtonState();
            updateAndroidModeUI();
        });

        setupSpinner(spResolution, resLabels);
        setupSpinner(spGraphics, gfxLabels);
        setupSpinner(spFps, fpsLabels);
        setupSpinner(spStyle, styleLabels);
        spFps.setSelection(2);
        spStyle.setSelection(1);

        AdapterView.OnItemSelectedListener smartStateListener = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                syncApplyButtonState();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        };
        spResolution.setOnItemSelectedListener(smartStateListener);
        spGraphics.setOnItemSelectedListener(smartStateListener);
        spFps.setOnItemSelectedListener(smartStateListener);
        spStyle.setOnItemSelectedListener(smartStateListener);

        // Advance Graphics Card & Popup Controls
        findViewById(R.id.cardAdvanceGraphics).setOnClickListener(v -> advancePopupOverlay.setVisibility(View.VISIBLE));
        findViewById(R.id.btnCloseAdvance).setOnClickListener(v -> advancePopupOverlay.setVisibility(View.GONE));
        advancePopupOverlay.setOnClickListener(v -> advancePopupOverlay.setVisibility(View.GONE));

        swShadows.setOnCheckedChangeListener((buttonView, isChecked) -> {
            isShadowEnabled = isChecked;
            updateAdvanceUI();
            syncApplyButtonState();
        });

        swAntiAliasing.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                if (selectedAaMode == 0) selectedAaMode = 1; // Default to 2x when toggled ON
            } else {
                selectedAaMode = 0; // Revert to Default when toggled OFF
            }
            updateAdvanceUI();
            syncApplyButtonState();
        });

        btnAaDefault.setOnClickListener(v -> {
            selectedAaMode = 0;
            swAntiAliasing.setChecked(false);
            updateAdvanceUI();
            syncApplyButtonState();
        });

        btnAa2x.setOnClickListener(v -> {
            selectedAaMode = 1;
            if (!swAntiAliasing.isChecked()) swAntiAliasing.setChecked(true);
            updateAdvanceUI();
            syncApplyButtonState();
        });

        btnAa4x.setOnClickListener(v -> {
            selectedAaMode = 2;
            if (!swAntiAliasing.isChecked()) swAntiAliasing.setChecked(true);
            updateAdvanceUI();
            syncApplyButtonState();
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

        // Support Button & Popup Actions
        findViewById(R.id.btnSupport).setOnClickListener(v -> supportPopupOverlay.setVisibility(View.VISIBLE));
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

        // Default Reset Button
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

    private void updateAdvanceUI() {
        // Shadow Switch Tint & Label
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

        // Anti-Aliasing Switch Tint & Pills (Default | 2x | 4x)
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

        String shadowLabel = isShadowEnabled ? "On" : "Default";
        String aaLabel = selectedAaMode == 0 ? "Default" : (selectedAaMode == 1 ? "2x" : "4x");
        tvAdvanceSummary.setText("Shadow: " + shadowLabel + " • Anti-Aliasing: " + aaLabel);
    }

    private void styleAaPill(TextView pill, boolean active) {
        if (active) {
            pill.setBackgroundResource(R.drawable.bg_pill_active);
            pill.setTextColor(Color.parseColor("#090A0D"));
        } else {
            pill.setBackgroundResource(R.drawable.bg_pill_inactive);
            pill.setTextColor(Color.parseColor("#CBD5E1"));
        }
    }

    private void syncApplyButtonState() {
        if (!lastAppliedSignature.isEmpty()) {
            if (getCurrentSelectionSignature().equals(lastAppliedSignature)) {
                isAppliedState = true;
                btnAction.setBackgroundResource(R.drawable.bg_btn_launch);
                btnAction.setText("LAUNCH GAME");
            } else {
                resetActionButton();
            }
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
                showAlert("Shizuku Permission Required", "Please enable the Shizuku toggle at the top first.");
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
                    spResolution.setSelection(0);
                    spGraphics.setSelection(0);
                    spFps.setSelection(2);
                    spStyle.setSelection(1);
                    isShadowEnabled = false;
                    selectedAaMode = 0;
                    swShadows.setChecked(false);
                    swAntiAliasing.setChecked(false);
                    updateAdvanceUI();
                    resetActionButton();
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
            btnModeModern.setBackgroundResource(R.drawable.bg_pill_active);
            btnModeModern.setTextColor(Color.parseColor("#090A0D"));
            btnModeLegacy.setBackgroundResource(R.drawable.bg_pill_inactive);
            btnModeLegacy.setTextColor(Color.parseColor("#CBD5E1"));
            shizukuRow.setVisibility(View.VISIBLE);
            refreshShizukuToggleState();
        } else {
            btnModeLegacy.setBackgroundResource(R.drawable.bg_pill_active);
            btnModeLegacy.setTextColor(Color.parseColor("#090A0D"));
            btnModeModern.setBackgroundResource(R.drawable.bg_pill_inactive);
            btnModeModern.setTextColor(Color.parseColor("#CBD5E1"));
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
            swShizuku.setThumbTintList(ColorStateList.valueOf(Color.parseColor("#00E676")));
            swShizuku.setTrackTintList(ColorStateList.valueOf(Color.parseColor("#1B5E20")));
            tvShizukuSub.setText("Active & Permission Granted");
            tvShizukuSub.setTextColor(Color.parseColor("#00E676"));
        } else {
            swShizuku.setThumbTintList(ColorStateList.valueOf(Color.parseColor("#FF3B30")));
            swShizuku.setTrackTintList(ColorStateList.valueOf(Color.parseColor("#5C1916")));
            tvShizukuSub.setText(isShizukuRunning() ? "Permission Off (Tap switch to Allow)" : "Shizuku Not Running");
            tvShizukuSub.setTextColor(Color.parseColor("#FF5252"));
        }
    }

    private void handleApplySettings() {
        if (isModernAndroidMode) {
            if (!isShizukuRunning()) {
                showAlert("Shizuku Not Running", "Shizuku setup is not active. Please start Shizuku and enable the toggle.");
                return;
            }
            if (!isShizukuGranted()) {
                showAlert("Shizuku Permission Required", "Please enable the Shizuku toggle at the top to grant permission.");
                return;
            }
        } else {
            if (!checkLegacyStoragePermission()) {
                requestLegacyStoragePermission();
                return;
            }
        }

        String selectedRes = resLabels[spResolution.getSelectedItemPosition()];
        int gfx = gfxVals[spGraphics.getSelectedItemPosition()];
        int fps = fpsVals[spFps.getSelectedItemPosition()];
        int style = styleVals[spStyle.getSelectedItemPosition()];

        btnAction.setEnabled(false);
        btnAction.setText("APPLYING LIVE PATCH...");

        new Thread(() -> {
            try {
                ConfigEngine.patchAndApplyLive(this, BGMI_PKG, selectedRes, gfx, fps, style, isShadowEnabled, selectedAaMode, isModernAndroidMode);
                runOnUiThread(() -> {
                    btnAction.setEnabled(true);
                    isAppliedState = true;
                    lastAppliedSignature = getCurrentSelectionSignature();
                    btnAction.setBackgroundResource(R.drawable.bg_btn_launch);
                    btnAction.setText("LAUNCH GAME");
                    String aaText = selectedAaMode == 0 ? "AA Default" : (selectedAaMode == 1 ? "AA 2x" : "AA 4x");
                    String summary = fpsLabels[spFps.getSelectedItemPosition()] + " • "
                            + gfxLabels[spGraphics.getSelectedItemPosition()] + " • "
                            + aaText;
                    showSuccessPopup(summary);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnAction.setEnabled(true);
                    resetActionButton();
                    String msg = e.getMessage() != null ? e.getMessage() : "Shizuku shell execution failed";
                    showAlert("Apply Failed", msg);
                });
            }
        }).start();
    }

    private String getCurrentSelectionSignature() {
        return isModernAndroidMode + "_"
                + spResolution.getSelectedItemPosition() + "_"
                + spGraphics.getSelectedItemPosition() + "_"
                + spFps.getSelectedItemPosition() + "_"
                + spStyle.getSelectedItemPosition() + "_"
                + isShadowEnabled + "_"
                + selectedAaMode;
    }

    private void resetActionButton() {
        isAppliedState = false;
        btnAction.setBackgroundResource(R.drawable.bg_btn_primary);
        btnAction.setText("APPLY SETTINGS TO GAME");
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

    private void setupSpinner(Spinner sp, String[] items) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.item_spinner_selected, items);
        adapter.setDropDownViewResource(R.layout.item_spinner_dropdown);
        sp.setAdapter(adapter);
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
}
