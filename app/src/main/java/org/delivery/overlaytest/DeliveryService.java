package org.delivery.overlaytest;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.annotation.TargetApi;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.TextView;
import android.widget.Button;
import android.widget.LinearLayout;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class DeliveryService extends AccessibilityService {
    static final String MALPS = "com.ldcc.lemp.smapp";
    private static final String SAMSUNG_CAMERA = "com.sec.android.app.camera";
    private static final long TRANSITION_MS = 1200;
    private static final long SYSTEM_WINDOW_GRACE_MS = 5000;
    private static final long CAMERA_HANDOFF_MS = 5000;
    private static final long DISPLAY_MS = 120_000;
    private static final int MAX_ATTEMPTS = 2;

    static DeliveryService current;
    private PickupTallyController pickupTally;

    private CodTrackController codTrack;
    private CodTrackController codTrack() {
        if (codTrack == null) codTrack = new CodTrackController(this);
        return codTrack;
    }

    private CardRowLog cardRowLog;
    private QuickMoveController quickMove;
    private QuickMoveController quickMove() {
        if (quickMove == null) quickMove = new QuickMoveController(this);
        return quickMove;
    }

    private PickupTallyController pickupTally() {
        if (pickupTally == null) pickupTally = new PickupTallyController(this);
        return pickupTally;
    }
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::scan;
    private final Runnable retryOverlayRemoval = this::hideOverlay;
    private final Runnable resumeScreen = this::resumeAfterWake;
    private int wakeRetries;
    private boolean recoveringScreen;
    private boolean watchingScreen;
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            handler.removeCallbacks(resumeScreen);
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                pauseForScreenLock();
            } else {
                wakeRetries = 0;
                handler.post(resumeScreen);
            }
        }
    };
    private final Runnable contentRefresh = this::scan;
    private final Runnable onlineLicenseTick = new Runnable() {
        @Override public void run() {
            if (settings == null || !hasOnlineAuthorization()) return;
            boolean active = Activation.active(DeliveryService.this);
            if (enabled != (active && settings.getBoolean(AddonState.ENABLED,false))) syncEnabled();
            handler.postDelayed(this,5_000);
        }
    };
    private boolean hasOnlineAuthorization() { return TrialAccess.selected(this) || OnlineLicense.selected(this); }
    private void scheduleOnlineLicenseTick() {
        handler.removeCallbacks(onlineLicenseTick);
        if (hasOnlineAuthorization()) handler.post(onlineLicenseTick);
    }
    private long lastMalpsActiveAt = -1;
    private int incomingCameraId = -1;
    private boolean dismissedUntilDeliveryList;
    private long autoCameraStartedAt = -1;
    private boolean autoCameraFinished;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (preferences, key) -> {
                if (AddressSpeech.KEY.equals(key) || AddressSpeech.SCAN_COUNT_KEY.equals(key)) {
                    if (AddressSpeech.SCAN_COUNT_KEY.equals(key)
                            && !preferences.getBoolean(AddressSpeech.SCAN_COUNT_KEY, false)) {
                        this.addressSpeech.cancelScanCount();
                    }
                    if (this.enabled && (preferences.getBoolean(AddressSpeech.KEY, false)
                            || preferences.getBoolean(AddressSpeech.SCAN_COUNT_KEY, false))) {
                        handler.post(this::prepareAddressSpeech);
                    } else this.addressSpeech.close();
                }
                if (OnlineLicense.CODE.equals(key) || TrialAccess.GRANT.equals(key)) scheduleOnlineLicenseTick();
                if (AddonState.ENABLED.equals(key) || Activation.CODE.equals(key) || OnlineLicense.CODE.equals(key)
                        || OnlineLicense.REVISION.equals(key) || TrialAccess.GRANT.equals(key)) syncEnabled();
                if (DeliveryProgressStore.ENABLED.equals(key)) {
                    syncEventSubscriptions();
                    if (!preferences.getBoolean(key, false)) leaveDeliveryProgress();
                    else if (this.enabled) handler.post(refresh);
                }
                if ((DeliveryProgressStore.BACKGROUND_TRANSPARENCY.equals(key)
                        || DeliveryProgressStore.HIDE_COMPLETED_BANNER.equals(key)
                        || DeliveryProgressStore.DELIVERY_SCREEN_ONLY.equals(key)) && this.deliveryProgress != null)
                    handler.post(() -> {
                        if (this.deliveryProgress != null) this.deliveryProgress.updateBannerAppearance();
                    });
                if ((DeliveryMemoStore.KEY.equals(key) || PhoneMemoStore.KEY.equals(key)) && this.externalCamera && this.overlay != null) showOverlay();
                if (AddressAliasStore.KEY.equals(key)) aliases = new AddressAliases(AddressAliasStore.read(preferences));
            };

    private SharedPreferences settings;
    private DeliveryProgressController deliveryProgress;
    private AddressAliases aliases = AddressAliases.EMPTY;
    private boolean enabled;
    private CaptureIssue lastIssue;
    private CaptureIssue readerIssue;
    private long lastPhotoScreenAt = -1;
    private String savedPhotoSignKey = "";
    private long photoSignAt = -1;
    private long missingRootAt = -1;
    private long lastAttemptAt;
    private int attempts;
    private int generation;
    private boolean reading;
    private List<Address> selected = Collections.emptyList();
    // Last four digits only, for the notes taken by phone number.
    private java.util.Set<String> selectedPhones = Collections.emptySet(), cameraPhones = Collections.emptySet();
    private List<Address> lastTreeSelection = Collections.emptyList();
    private int previousShownDong = -1;
    private int currentDong = -1;
    static final String DONG_WARNING_DIALOG = "dongWarningDialog";
    private String pendingDongWarning;
    private String bannerDongWarning;
    private ScanList.Snapshot scanBaseline;
    private boolean scanAwaitingAddress;
    private int scanListWindowId = -1;
    private boolean scanListScrolled;
    private int hiddenScanCount = -1;
    private final java.util.concurrent.ThreadPoolExecutor addressSearch =
            new java.util.concurrent.ThreadPoolExecutor(0, 1, 10, java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(1),
                    new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
    private TextView scanAddressBanner;
    private TextView scanCountLabel;
    private LinearLayout scanSearchButtons;
    private ScanList.Snapshot voiceScan;
    private LinearLayout scanBannerWindow;
    private List<Address> cameraAddresses = Collections.emptyList();
    private Map<Address, PostalAddressDisplay.CameraLine> cameraPostalLines = Collections.emptyMap();
    private long displayedAt;
    private int cameraWindowId = -1;
    private long deferScreenQueryUntil;
    private boolean externalCamera;
    private boolean overlayFailed;
    private final AddressPhoto addressPhoto = new AddressPhoto(this);
    private final AddressSpeech addressSpeech = new AddressSpeech(this);
    private boolean addressAnnounced;
    private TextView overlay;
    private android.widget.FrameLayout standbyBanner;
    private android.widget.FrameLayout bannerWindow;
    private Runnable expireStandby;
    private int overlayRemovalRetries;

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        current = this;
        settings = AddonState.preferences(this);
        AddressAliasStore.removeOldSeed(settings);
        aliases = new AddressAliases(AddressAliasStore.read(settings));
        settings.registerOnSharedPreferenceChangeListener(preferenceListener);
        savedPhotoSignKey = settings.getString("cameraStructure", "");
        if (!watchingScreen) {
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screenReceiver, filter);
            watchingScreen = true;
        }
        syncEnabled();
        scheduleOnlineLicenseTick();
        ServiceRecovery.connected(this);
    }

    boolean recoverConnection() {
        if (settings == null || current != this) return false;
        foregroundRejected = false;
        syncEnabled();
        return enabled;
    }

    boolean isRunning() {
        return enabled;
    }

    boolean requestDeliveryRefreshFromApp() {
        if (!enabled || settings == null || !DeliveryProgressStore.bannerEnabled(settings)
                || PickupBatchFlow.active() || PickupFlow.active()) return false;
        if (deliveryProgress == null) deliveryProgress = new DeliveryProgressController(this);
        deliveryProgress.requestRefresh();
        return true;
    }

    void requestDeliveryRead() { handler.post(refresh); }
    void cancelExternalDeliveryRefresh() {
        if (deliveryProgress != null) deliveryProgress.cancelRequestedRefresh();
    }
    void postDeliveryTimeout(Runnable action, long delay) { handler.postDelayed(action,delay); }
    void cancelDeliveryTimeout(Runnable action) { handler.removeCallbacks(action); }

    CaptureIssue lastIssue() {
        return lastIssue;
    }

    private boolean foreground;
    private boolean foregroundRejected;

    private void syncForeground(boolean active) {
        if (!active) {
            foregroundRejected = false;
            if (foreground) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                foreground = false;
            }
        } else if (!foreground && !foregroundRejected) {
            try {
                startForeground(AddonState.NOTIFICATION, AddonState.foregroundNotification(this));
                foreground = true;
            } catch (IllegalStateException | SecurityException unavailable) {
                foregroundRejected = true;
                android.util.Log.w("DeliveryService", "Unable to enter foreground", unavailable);
            }
        }
        if (!foreground) AddonState.updateNotification(this, active);
    }

    private void prepareAddressSpeech() {
        if (enabled && current == this) addressSpeech.prepare();
    }

    void syncEnabled() {
        if (settings == null) return;
        boolean desired = settings.getBoolean(AddonState.ENABLED, false) && Activation.active(this);
        syncForeground(desired);
        if (desired == enabled) {
            syncStandbyBanner();
            return;
        }
        enabled = desired;
        dismissedUntilDeliveryList = false;
        lastIssue = null;
        lastPhotoScreenAt = -1;
        handler.removeCallbacks(refresh);
        endSession("서비스 사용 상태 변경");
        syncEventSubscriptions();
        syncStandbyBanner();
        if (enabled) {
            handler.post(this::prepareAddressSpeech);
            handler.post(refresh);
        } else {
            addressSpeech.close();
        }
    }

    private void syncEventSubscriptions() {
        if (settings == null) return;
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        // The platform filters all event types by this list. Window-transition metadata
        // must reach the delivery watcher even during a brief launcher or system window visit.
        info.packageNames = enabled && DeliveryProgressStore.bannerEnabled(settings)
                ? null : new String[]{MALPS, SAMSUNG_CAMERA};
        info.eventTypes = enabled ? AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                | AccessibilityEvent.TYPE_WINDOWS_CHANGED | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                | AccessibilityEvent.TYPE_VIEW_CLICKED | AccessibilityEvent.TYPE_VIEW_SCROLLED
                | (DeliveryProgressStore.bannerEnabled(settings)
                        ? AccessibilityEvent.TYPE_VIEW_SELECTED | AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED : 0)
                // Smile Master's success toasts confirm a pickup send.
                | AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED : 0;
        setServiceInfo(info);
    }

    private boolean screenUsable() {
        return getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    private void pauseForScreenLock() {
        handler.removeCallbacks(refresh);
        endSession("화면 잠금");
        lastPhotoScreenAt = -1;
        recoveringScreen = true;
        removeStandbyBanner();
    }

    private void resumeAfterWake() {
        if (!watchingScreen || settings == null) return;
        if (!screenUsable()) {
            if (++wakeRetries <= 12) handler.postDelayed(resumeScreen, 400);
            return;
        }
        syncEnabled();
        recoveringScreen = false;
        handler.removeCallbacks(refresh);
        if (enabled) handler.post(refresh);
    }

@Override public void onAccessibilityEvent(AccessibilityEvent event) {
        CharSequence owner = event.getPackageName();
        int type = event.getEventType();
        boolean malpsEvent = owner != null && MALPS.contentEquals(owner);
        boolean cameraEvent = owner != null && SAMSUNG_CAMERA.contentEquals(owner);
        if (malpsEvent && PickupCompletionProbe.ENABLED) PickupCompletionProbe.onEvent(this, event);
        if (malpsEvent) MenuTapGuard.onEvent(this, event,
                enabled && settings != null && settings.getBoolean(MenuTapGuard.ENABLED, true));
        if (malpsEvent && enabled && !PickupFlow.active() && !PickupBatchFlow.active()) pickupTally().onEvent(event);
        if (malpsEvent && enabled && !PickupFlow.active() && !PickupBatchFlow.active()) codTrack().onEvent(event);
        if (malpsEvent && enabled && !PickupFlow.active() && !PickupBatchFlow.active()) quickMove().onEvent(event);
        if (enabled && type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && owner != null && "org.delivery.licenseadmin".contentEquals(owner)) {
            var progress = enabledDeliveryProgress();
            if (progress != null) progress.setAdministratorForeground(true);
        }
        if (type == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            if (enabled && malpsEvent && deliveryProgress != null && DeliveryProgressStore.bannerEnabled(settings)
                    && !PickupFlow.active() && !PickupBatchFlow.active()) deliveryProgress.onServerToast(event);
            return;
        }
        if (enabled && deliveryProgress != null && type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            checkDeliveryWindowCoverage();
        }
        if (!malpsEvent && !cameraEvent) {
            if (enabled && deliveryProgress != null && DeliveryProgressStore.bannerEnabled(settings)) {
                // Ignore foreign app content, clicks and scrolls. Only use window metadata.
                if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && owner != null
                        && !getPackageName().contentEquals(owner) && !isTemporarySystemWindow(owner)
                        && event.getWindowId() >= 0 && event.getContentChangeTypes() == 0) {
                    deliveryProgress.cancelRequestedRefresh();
                    leaveDeliveryProgress(event.getWindowId());
                } else if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                    checkDeliveryWindowCoverage();
                }
            }
            return;
        }
        if (malpsEvent && deliveryProgress != null && type == AccessibilityEvent.TYPE_VIEW_CLICKED)
            deliveryProgress.onDeliveryClick(event);
        if (malpsEvent && deliveryProgress != null && type == AccessibilityEvent.TYPE_VIEW_SELECTED)
            deliveryProgress.onDeliverySelection(event);
        if (malpsEvent && deliveryProgress != null && type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            try { deliveryProgress.onStripScroll(event); }
            catch (RuntimeException unavailable) { /* Continue without claiming a scroll edge. */ }
        }
        if (PickupFlow.active()) {
            if (deliveryProgress != null) deliveryProgress.stopResultTracking("택배 접수로 이동");
            leaveDeliveryProgress();
            PickupFlow.onEvent(event);
            return;
        }
        if (PickupBatchFlow.active()) {
            if (deliveryProgress != null) deliveryProgress.stopResultTracking("다건 접수로 이동");
            leaveDeliveryProgress();
            PickupBatchFlow.onEvent(event);
            return;
        }
        PickupSingleReceipt.onEvent(event);
        if (cameraEvent && enabled) leaveDeliveryProgress(event.getWindowId());
        if (cameraEvent && enabled && showPreparedCameraBanner(event)) return;
        handleAccessibilityEvent(event);
    }

    private boolean showPreparedCameraBanner(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getWindowId() < 0 || externalCamera || overlay != null
                || dismissedUntilDeliveryList || selected.isEmpty() || photoSignAt < 0
                || !screenUsable()) return false;
        long now = SystemClock.elapsedRealtime();
        if (now - photoSignAt > CAMERA_HANDOFF_MS || !Activation.active(this)) return false;

        resetScanList();
        scanCamera(now, event.getWindowId());
        if (overlay == null) return false;

        // Let the newly attached banner draw before querying Samsung Camera for capture review.
        handler.removeCallbacks(contentRefresh);
        handler.removeCallbacks(refresh);
        deferScreenQueryUntil = SystemClock.uptimeMillis() + 250;
        handler.postAtTime(refresh, deferScreenQueryUntil);
        return true;
    }

    private void handleAccessibilityEvent(AccessibilityEvent event) {
        if (recoveringScreen && screenUsable()) {
            handler.removeCallbacks(resumeScreen);
            wakeRetries = 0;
            resumeAfterWake();
        }
        if (!enabled) return;
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED
                && scanListWindowId >= 0 && event.getWindowId() == scanListWindowId
                && event.getPackageName() != null && MALPS.contentEquals(event.getPackageName())) {
            boolean hasIndex = event.getItemCount() > 0 && event.getFromIndex() >= 0;
            boolean hasOffset = event.getMaxScrollY() > 0 && event.getScrollY() >= 0;
            if (hasIndex || hasOffset) {
                scanListScrolled = (hasIndex && event.getFromIndex() > 0)
                        || (hasOffset && event.getScrollY() > 0);
            }
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            scan();
        } else if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                && event.getPackageName() != null && (MALPS.contentEquals(event.getPackageName())
                || (externalCamera && SAMSUNG_CAMERA.contentEquals(event.getPackageName())
                && settings.getBoolean(AddressPhoto.KEY, false)))) {
            handler.removeCallbacks(contentRefresh);
            handler.postDelayed(contentRefresh, MALPS.contentEquals(event.getPackageName()) ? 35 : 0);
        }
    }

    private void scan() {
        if (!enabled) return;
        if (voiceScan != null) return;
        if (SystemClock.uptimeMillis() < deferScreenQueryUntil) {
            handler.removeCallbacks(refresh);
            handler.postAtTime(refresh, deferScreenQueryUntil);
            return;
        }
        if (!Activation.active(this)) {
            syncEnabled();
            return;
        }
        handler.removeCallbacks(refresh);
        handler.removeCallbacks(contentRefresh);
        if (!screenUsable()) {
            pauseForScreenLock();
            return;
        }
        handler.postDelayed(refresh, 250);
        long now = SystemClock.elapsedRealtime();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            var progress = enabledDeliveryProgress();
            if (progress != null) progress.rootUnavailable();
            else if (deliveryProgress != null) deliveryProgress.disable();
            if (externalCamera) handleTemporaryWindow(now);
            else if (selectionWindowMissingTooLong(now)) {
                resetSelection();
                resetScanList();
            }
            return;
        }
        try {
            CharSequence owner = root.getPackageName();
            if (deliveryProgress != null && owner != null) {
                if ("org.delivery.licenseadmin".contentEquals(owner)) deliveryProgress.setAdministratorForeground(true);
                else if (deliveryProgress.isAdministratorForeground()
                        && (MALPS.contentEquals(owner) || isApplicationWindow(root))) deliveryProgress.setAdministratorForeground(false);
            }
            if (owner == null || !MALPS.contentEquals(owner)) leaveDeliveryProgress(root.getWindowId());
            if (owner != null && SAMSUNG_CAMERA.contentEquals(owner)) {
                resetScanList();
                missingRootAt = -1;
                int windowId = root.getWindowId();
                if (incomingCameraId != windowId) {
                    incomingCameraId = windowId;
                    if (!externalCamera && selected.isEmpty() && !reading && lastMalpsActiveAt >= 0
                            && now - lastMalpsActiveAt <= TRANSITION_MS) {
                        readPhotoScreenBehindCamera(now);
                    }
                }
                scanCamera(now, windowId);
                if (Build.VERSION.SDK_INT >= 34 && externalCamera && overlay != null && pendingDongWarning == null
                        && settings.getBoolean(AddressPhoto.KEY, false)) {
                    addressPhoto.update(root, BannerAddresses.unique(cameraAddresses), overlay);
                } else addressPhoto.hide();
            } else if (owner != null && MALPS.contentEquals(owner)) {
                lastMalpsActiveAt = now;
                incomingCameraId = -1;
                if (externalCamera) {
                    endCamera();
                    resetSelection();
                    attempts = MAX_ATTEMPTS;
                }
                missingRootAt = -1;
                hideOverlay();
                readMalps(root, now);
                if (!PickupFlow.active() && !PickupBatchFlow.active()) {
                    pickupTally().ensureRead();
                    codTrack().ensureRead();
                    quickMove().ensureRead();
                    if (cardRowLog == null) cardRowLog = new CardRowLog(this);
                    cardRowLog.ensureRead();
                } else if (quickMove != null) quickMove.hide();
            } else if (externalCamera && isTemporarySystemWindow(owner)) {
                handleTemporaryWindow(now);
            } else if (isTemporarySystemWindow(owner) && photoSignAt >= 0
                    && now - photoSignAt <= TRANSITION_MS) {
                // Android can briefly put a system window between the two apps.
            } else {
                if (deliveryProgress != null && owner != null && !isTemporarySystemWindow(owner)
                        && isApplicationWindow(root)) {
                    deliveryProgress.otherAppForeground();
                }
                clearSession();
            }
        } catch (RuntimeException readError) {
            clearSession();
        } finally {
            root.recycle();
        }
    }

    private boolean selectionWindowMissingTooLong(long now) {
        if (missingRootAt < 0) missingRootAt = now;
        return now - missingRootAt > TRANSITION_MS;
    }

    private static boolean isApplicationWindow(AccessibilityNodeInfo root) {
        var window = root.getWindow();
        if (window == null) return false;
        try { return window.getType() == AccessibilityWindowInfo.TYPE_APPLICATION; }
        finally { window.recycle(); }
    }

    private static boolean isTemporarySystemWindow(CharSequence owner) {
        return owner != null && ("com.android.systemui".contentEquals(owner)
                || "com.samsung.android.app.smartcapture".contentEquals(owner)
                || "com.samsung.android.app.screenrecorder".contentEquals(owner));
    }

    private void handleTemporaryWindow(long now) {
        if (now - displayedAt >= DISPLAY_MS) {
            endCamera();
            return;
        }
        if (cameraWindowStillPresent()) {
            missingRootAt = -1;
            if (overlay == null && !overlayFailed) showOverlay();
            return;
        }
        hideOverlay();
        if (missingRootAt < 0) missingRootAt = now;
        if (now - missingRootAt > SYSTEM_WINDOW_GRACE_MS) endCamera();
    }

    private boolean cameraWindowStillPresent() {
        if (cameraWindowId < 0) return false;
        List<AccessibilityWindowInfo> windows = getWindows();
        try {
            for (AccessibilityWindowInfo window : windows) {
                if (window.getId() != cameraWindowId || window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION)
                    continue;
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null) continue;
                try {
                    CharSequence owner = root.getPackageName();
                    if (owner != null && SAMSUNG_CAMERA.contentEquals(owner)) return true;
                } finally {
                    root.recycle();
                }
            }
            return false;
        } finally {
            for (AccessibilityWindowInfo window : windows) window.recycle();
        }
    }

    private void readPhotoScreenBehindCamera(long now) {
        if (dismissedUntilDeliveryList) return;
        List<AccessibilityWindowInfo> windows = getWindows();
        try {
            for (AccessibilityWindowInfo window : windows) {
                if (window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null) continue;
                try {
                    CharSequence owner = root.getPackageName();
                    if (owner != null && MALPS.contentEquals(owner)) {
                        Screen screen = new Screen(root, MALPS, savedPhotoSignKey, aliases);
                        if (!screen.incomplete && screen.photoSignTitle) {
                            var progress = enabledDeliveryProgress();
                            if (progress != null) progress.onPhotoSignScreen();
                            readPhotoScreen(screen, root.getWindowId(), now);
                            return;
                        }
                    }
                } finally {
                    root.recycle();
                }
            }
        } finally {
            for (AccessibilityWindowInfo window : windows) window.recycle();
        }
    }

    private void readMalps(AccessibilityNodeInfo root, long now) {
        boolean scanBannerEnabled = settings.getBoolean(ScanList.ENABLED, false);
        Screen screen = new Screen(root, MALPS, savedPhotoSignKey, aliases, scanBannerEnabled);
        if (settings.getBoolean(DeliveryProgressStore.ENABLED, false) && !PickupBatchFlow.active() && !PickupFlow.active()) {
            try {
                if (deliveryProgress == null) deliveryProgress = new DeliveryProgressController(this);
                if (screen.photoSignTitle) deliveryProgress.onPhotoSignScreen();
                else if (screen.scanListTitle && !screen.incomplete)
                    deliveryProgress.stopResultTracking("집배달예정 화면 확인");
                deliveryProgress.observe(root,screen.photoSignTitle || !screen.deliveryListTitle && !screen.incomplete);
            } catch (RuntimeException unavailable) { leaveDeliveryProgress(); }
        } else leaveDeliveryProgress();
        if (screen.scanListTitle && !screen.photoSignTitle && !screen.incomplete) {
            resetSelection();
            lastPhotoScreenAt = -1;
            dismissedUntilDeliveryList = false;
            autoCameraFinished = false;
            if (scanBannerEnabled) {
                scanListWindowId = root.getWindowId();
                readScanList(screen.scanSnapshot());
            } else resetScanList();
            return;
        }
        if (!screen.incomplete || screen.photoSignTitle) resetScanList();
        if (screen.deliveryListTitle && !screen.photoSignTitle && !screen.incomplete) {
            autoCameraFinished = false;
            dismissedUntilDeliveryList = false;
            resetSelection();
            lastPhotoScreenAt = -1;
            return;
        }
        if (screen.incomplete || !screen.photoSignTitle) {
            if (photoSignAt >= 0 && now - photoSignAt > TRANSITION_MS) resetSelection();
            return;
        }
        if (dismissedUntilDeliveryList) return;
        readPhotoScreen(screen, root.getWindowId(), now);
        maybeOpenCamera(root, now);
    }

    private void readScanList(ScanList.Snapshot snapshot) {
        if (snapshot == null) return;
        if (scanListScrolled) {
            if (scanBaseline != null && snapshot.departureCount() > scanBaseline.departureCount()
                    && hiddenScanCount != snapshot.departureCount()) {
                hiddenScanCount = snapshot.departureCount();
                hideScanAddressBanner();
                android.widget.Toast.makeText(this, "새로 스캔한 배송지를 확인하려면 목록 맨 위로 이동해 주세요.",
                        android.widget.Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (scanBaseline == null || snapshot.departureCount() < scanBaseline.departureCount()) {
            scanBaseline = snapshot;
            scanAwaitingAddress = false;
            hiddenScanCount = -1;
            return;
        }
        boolean sameWaybill = snapshot.waybill().equals(scanBaseline.waybill());
        boolean newScan = !sameWaybill && snapshot.departureCount() > scanBaseline.departureCount();
        boolean addressBecameAvailable = sameWaybill && scanAwaitingAddress && !snapshot.address().isEmpty();
        if (!newScan && !addressBecameAvailable) return;
        scanBaseline = snapshot;
        hiddenScanCount = -1;
        if (newScan) addressSpeech.announceCount(snapshot.departureCount(), snapshot.cashOnDelivery());
        scanAwaitingAddress = snapshot.address().isEmpty();
        addressSearch.getQueue().clear();
        if (scanAwaitingAddress) {
            showScanAddressBanner(snapshot, "목록에서 배송지 주소 확인 필요", true);
            return;
        }
        int region = settings.getInt(OfflineAddressDb.REGION, -1);
        if (!OfflineAddressDb.ready(this, region)) {
            showScanAddressBanner(snapshot, scanFallback(snapshot, "기능 설정에서 주소 DB 지역을 선택해 주세요."));
            return;
        }
        showScanAddressBanner(snapshot, "주소 조회 중");
        addressSearch.execute(() -> {
            OfflineAddressDb.AddressPair address = OfflineAddressDb.lookup(this, region, snapshot.address());
            handler.post(() -> {
                if (scanBaseline == snapshot && enabled && screenUsable()
                        && hiddenScanCount <= snapshot.departureCount()
                        && settings.getBoolean(ScanList.ENABLED, false)) {
                    showScanSearchResult(snapshot, address, snapshot.address(), "도로명·지번 주소 확인 필요");
                }
            });
        });
    }

    private void showScanAddressBanner(ScanList.Snapshot snapshot, String addressText) {
        showScanAddressBanner(snapshot, addressText, false);
    }

    private void showScanSearchResult(ScanList.Snapshot snapshot, OfflineAddressDb.AddressPair address,
                                      String source, String noMatch) {
        if (address == null) {
            showScanAddressBanner(snapshot, scanFallback(snapshot, noMatch), true);
            return;
        }
        String name = aliases.nameFor(address.road() + "\n" + address.parcel());
        var mode = PostalAddressDisplay.read(settings.getString(PostalAddressDisplay.SCAN, ""), PostalAddressDisplay.BOTH);
        String text = mode.scanText(address.road(), address.parcel());
        if (name != null) {
            String details = aliases.scanUnit(name, source);
            if (details.isEmpty() && !source.equals(snapshot.address())
                    && name.equals(aliases.nameFor(snapshot.address()))) {
                details = aliases.scanUnit(name, snapshot.address());
            }
            text = name + (details.isEmpty() ? "" : "  " + details) + "\n" + text;
        }
        showScanAddressBanner(snapshot, text);
    }

    private static String scanFallback(ScanList.Snapshot snapshot, String message) {
        return snapshot.address().isEmpty() ? message : snapshot.address() + "\n" + message;
    }

    private void showScanAddressBanner(ScanList.Snapshot snapshot, String addressText, boolean allowVoice) {
        String message = "송장번호  " + snapshot.waybill() + "\n" + addressText;
        String countText = "스캔 수량 (" + snapshot.departureCount() + ")";
        if (scanAddressBanner != null) {
            scanAddressBanner.setText(message);
            scanCountLabel.setText(countText);
            scanSearchButtons.setVisibility(allowVoice ? LinearLayout.VISIBLE : LinearLayout.GONE);
            return;
        }

        TextView banner = new TextView(this);
        banner.setText(message);
        banner.setTextColor(Color.WHITE);
        banner.setTextSize(20);
        banner.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(16), dp(4), dp(16), dp(12));
        TextView count = new TextView(this);
        count.setText(countText);
        count.setTextColor(Color.WHITE);
        count.setTextSize(16);
        count.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        count.setPadding(dp(16), dp(8), dp(8), 0);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(count, new LinearLayout.LayoutParams(-1, -2));
        content.addView(banner, new LinearLayout.LayoutParams(-1, -2));
        Button close = new Button(this);
        close.setText("×");
        close.setTextSize(24);
        close.setTextColor(Color.WHITE);
        close.setContentDescription("스캔 주소 배너 닫기");
        close.setPadding(0, 0, 0, 0);
        close.setBackgroundColor(Color.TRANSPARENT);
        close.setOnClickListener(view -> hideScanAddressBanner());
        Button mic = new Button(this);
        mic.setText("🎙");
        mic.setTextSize(20);
        mic.setTextColor(Color.WHITE);
        mic.setContentDescription("주소 음성 검색");
        mic.setPadding(0, 0, 0, 0);
        mic.setBackgroundColor(Color.TRANSPARENT);
        mic.setOnClickListener(view -> startScanSearch(false));
        Button input = new Button(this);
        input.setText("입력");
        input.setTextColor(Color.WHITE);
        input.setPadding(0, 0, 0, 0);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setContentDescription("주소 직접 입력");
        input.setOnClickListener(view -> startScanSearch(true));
        LinearLayout searchButtons = new LinearLayout(this);
        searchButtons.addView(mic, new LinearLayout.LayoutParams(dp(48), dp(48)));
        searchButtons.addView(input, new LinearLayout.LayoutParams(dp(48), dp(48)));
        searchButtons.setVisibility(allowVoice ? LinearLayout.VISIBLE : LinearLayout.GONE);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(0xE6152430);
        row.addView(content, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(searchButtons, new LinearLayout.LayoutParams(-2, -2));
        row.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        var params = new WindowManager.LayoutParams(-1, -2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP;
        try {
            getSystemService(WindowManager.class).addView(row, params);
            scanBannerWindow = row;
            scanAddressBanner = banner;
            scanCountLabel = count;
            scanSearchButtons = searchButtons;
        } catch (RuntimeException unavailable) {
            scanBannerWindow = OverlayRemoval.hideAndRemove(getSystemService(WindowManager.class), row);
        }
    }

    private void startScanSearch(boolean textInput) {
        if (scanBaseline == null || voiceScan != null) return;
        if (!OfflineAddressDb.ready(this, settings.getInt(OfflineAddressDb.REGION, -1))) {
            showScanAddressBanner(scanBaseline, scanFallback(scanBaseline, "기능 설정에서 주소 DB 지역을 선택해 주세요."));
            return;
        }
        voiceScan = scanBaseline;
        scanBannerWindow.setVisibility(LinearLayout.INVISIBLE);
        try {
            startActivity(new android.content.Intent(this, ScanVoiceActivity.class)
                    .putExtra(ScanVoiceActivity.TEXT_INPUT, textInput)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException unavailable) {
            finishScanVoice(null);
        }
    }

    void finishScanVoice(java.util.List<String> results) {
        ScanList.Snapshot snapshot = voiceScan;
        if (snapshot == null) return;
        voiceScan = null;
        deferScreenQueryUntil = android.os.SystemClock.uptimeMillis() + 500;
        handler.removeCallbacks(refresh);
        handler.postAtTime(refresh, deferScreenQueryUntil);
        if (scanBaseline != snapshot || scanBannerWindow == null || !enabled) return;
        scanBannerWindow.setVisibility(LinearLayout.VISIBLE);
        if (results == null || results.isEmpty()) return;
        int region = settings.getInt(OfflineAddressDb.REGION, -1);
        showScanAddressBanner(snapshot, "주소 조회 중");
        addressSearch.execute(() -> {
            OfflineAddressDb.AddressPair match = null;
            String matchedInput = "";
            for (String result : results) {
                if (result == null || result.length() > 350) continue;
                OfflineAddressDb.AddressPair found = OfflineAddressDb.lookup(this, region, result);
                if (found == null) continue;
                if (match != null && !match.equals(found)) {
                    match = null;
                    break;
                }
                match = found;
                if (matchedInput.isEmpty()) matchedInput = result;
            }
            OfflineAddressDb.AddressPair address = match;
            String source = matchedInput;
            handler.post(() -> {
                if (scanBaseline == snapshot && enabled && scanBannerWindow != null) {
                    showScanSearchResult(snapshot, address, source, "주소 검색 결과 확인 필요");
                }
            });
        });
    }

    private void hideScanAddressBanner() {
        if (scanBannerWindow != null) {
            scanBannerWindow = OverlayRemoval.hideAndRemove(getSystemService(WindowManager.class), scanBannerWindow);
            scanAddressBanner = null;
            scanCountLabel = null;
            scanSearchButtons = null;
        }
    }

    private void resetScanList() {
        if (scanBaseline != null || voiceScan != null) addressSearch.getQueue().clear();
        addressSpeech.cancelScanCount();
        scanListWindowId = -1;
        scanListScrolled = false;
        hiddenScanCount = -1;
        scanBaseline = null;
        voiceScan = null;
        scanAwaitingAddress = false;
        hideScanAddressBanner();
    }

    private void maybeOpenCamera(AccessibilityNodeInfo root, long now) {
        if (autoCameraFinished || !settings.getBoolean(AddonState.AUTO_CAMERA, false)) return;
        if (autoCameraStartedAt < 0) autoCameraStartedAt = now;
        String reason;
        if (reading || selected.isEmpty() || selected.stream().anyMatch(Address::needsCheck)) {
            reason = "배송지 주소를 확인하지 못했습니다.";
        } else {
            syncStandbyBanner();
            if (standbyBanner == null || !standbyBanner.isAttachedToWindow()
                    || standbyBanner.getVisibility() != TextView.VISIBLE) {
                reason = "주소 배너 대기 창을 준비하지 못했습니다.";
            } else {
                CameraButton.Result result = CameraButton.clickUnique(root, MALPS);
                if (result == CameraButton.Result.CLICKED) {
                    autoCameraFinished = true;
                    return;
                }
                reason = result == CameraButton.Result.UNAVAILABLE
                        ? "카메라 버튼을 확인하지 못했습니다." : "카메라 버튼을 열지 못했습니다.";
                if (result == CameraButton.Result.FAILED) {
                    finishAutoCameraManually(reason);
                    return;
                }
            }
        }
        if (now - autoCameraStartedAt >= 3_000) finishAutoCameraManually(reason);
    }

    private void finishAutoCameraManually(String reason) {
        autoCameraFinished = true;
        android.widget.Toast.makeText(this, reason + " 카메라 버튼을 직접 눌러 주세요.",
                android.widget.Toast.LENGTH_SHORT).show();
    }


    private void readPhotoScreen(Screen screen, int windowId, long now) {
        photoSignAt = now;
        lastPhotoScreenAt = now;
        if (!screen.phoneTails.isEmpty()) selectedPhones = screen.phoneTails;
        if (!screen.selectedAddresses.isEmpty()) {
            if (reading && !uncertain(screen.selectedAddresses)) {
                generation++;
                reading = false;
            }
            if (!screen.selectedAddresses.equals(lastTreeSelection)) {
                lastTreeSelection = screen.selectedAddresses;
                selected = lastTreeSelection;
                syncStandbyBanner();
            }
            if (!uncertain(selected)) return;
        }
        if (Build.VERSION.SDK_INT >= 34 && !reading && (selected.isEmpty() || uncertain(selected))
                && attempts < MAX_ATTEMPTS && now - lastAttemptAt >= 550) {
            attempts++;
            lastAttemptAt = now;
            reading = true;
            readWindowImage(windowId, generation);
        }
    }

    private boolean uncertain(List<Address> addresses) {
        return addresses.stream().anyMatch(address -> address.source() != Address.Source.ADDRESS);
    }

    private int confidence(List<Address> addresses) {
        return addresses.stream().mapToInt(address -> switch (address.source()) {
            case ADDRESS -> 3;
            case FULL_ADDRESS -> 2;
            case RECIPIENT -> 1;
            case CHECK -> 0;
        }).sum();
    }

    @TargetApi(34)
    private void readWindowImage(int windowId, int request) {
        try {
            takeScreenshotOfWindow(windowId, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult screenshot) {
                    Bitmap image;
                    try (HardwareBuffer buffer = screenshot.getHardwareBuffer()) {
                        if (request != generation) return;
                        Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.getColorSpace());
                        if (hardware == null) {
                            reading = false;
                            readerIssue = CaptureIssue.WINDOW_CAPTURE;
                            return;
                        }
                        try {
                            image = hardware.copy(Bitmap.Config.ARGB_8888, false);
                        } finally {
                            hardware.recycle();
                        }
                    } catch (RuntimeException readError) {
                        onCaptureFailure(request);
                        return;
                    }
                    if (image == null) {
                        onCaptureFailure(request);
                        return;
                    }
                    LocalOcr.recognize(image, aliases, (addresses, phoneTails) -> {
                        if (request != generation) return;
                        reading = false;
                        if (selectedPhones.isEmpty()) selectedPhones = phoneTails;
                        if (addresses == null) readerIssue = CaptureIssue.OCR;
                        else if (addresses.isEmpty()) readerIssue = CaptureIssue.ADDRESS;
                        else if (addresses.size() >= selected.size() && confidence(addresses) >= confidence(selected)) {
                            selected = addresses;
                syncStandbyBanner();
                        }
                        scan();
                    });
                }

                @Override public void onFailure(int errorCode) {
                    onCaptureFailure(request);
                }
            });
        } catch (RuntimeException captureError) {
            onCaptureFailure(request);
        }
    }

    private void onCaptureFailure(int request) {
        if (request == generation) {
            reading = false;
            readerIssue = CaptureIssue.WINDOW_CAPTURE;
        }
    }

    private void scanCamera(long now, int windowId) {
        if (externalCamera && cameraWindowId != windowId) endCamera();
        boolean linked = photoSignAt >= 0 && now - photoSignAt <= CAMERA_HANDOFF_MS;
        if (!externalCamera && linked && !selected.isEmpty()) {
            cameraAddresses = selected;
            cameraPhones = selectedPhones;
            currentDong = BannerAddresses.singleKnownDong(cameraAddresses);
            String dongWarning = null;
            if (BannerAddresses.hasMixedDongs(cameraAddresses)) {
                dongWarning = "같이 선택된 주소지 동이 틀립니다.";
            } else if (previousShownDong >= 0 && currentDong >= 0 && previousShownDong != currentDong) {
                dongWarning = "앞에 배송한 물건과 동이 틀립니다.";
            }
            boolean showWarningDialog = settings.getBoolean(DONG_WARNING_DIALOG, true);
            pendingDongWarning = showWarningDialog ? dongWarning : null;
            bannerDongWarning = showWarningDialog ? null : dongWarning;
            for (Address address : selected) {
                if (address.source() == Address.Source.FULL_ADDRESS && aliases.nameFor(address.unit()) != null) {
                    AddressErrors.record(settings, address.unit(), "동·호수 형식을 확인할 수 없어 전체 주소를 표시했습니다.");
                }
            }
            externalCamera = true;
            cameraWindowId = windowId;
            displayedAt = now;
            lastIssue = null;
            lastPhotoScreenAt = -1;
            resetSelection();
        }
        if (!externalCamera) {
            if (lastPhotoScreenAt >= 0 && now - lastPhotoScreenAt <= CAMERA_HANDOFF_MS * 2) {
                CaptureIssue issue = CaptureIssue.forCamera(linked, reading, readerIssue);
                if (issue != null) {
                    lastIssue = issue;
                    lastPhotoScreenAt = -1;
                }
            }
            return;
        }
        if (overlayFailed) return;
        if (now - displayedAt >= DISPLAY_MS) {
            endCamera();
            return;
        }
        if (overlay == null) {
            showOverlay();
            if (overlay != null) resolveCameraPostalLines();
        }
    }

    private void resolveCameraPostalLines() {
        String preference = settings.getString(PostalAddressDisplay.CAMERA, "");
        var mode = PostalAddressDisplay.read(preference, PostalAddressDisplay.ORIGINAL);
        int region = settings.getInt(OfflineAddressDb.REGION, -1);
        if (!OfflineAddressDb.ready(this, region)) return;
        boolean postal = mode == PostalAddressDisplay.PARCEL || mode == PostalAddressDisplay.ROAD;

        List<Address> session = cameraAddresses;
        List<Address> addresses = BannerAddresses.unique(session);
        if (!postal && addresses.stream().noneMatch(this::mayBeJoined)) return;
        addressSearch.execute(() -> {
            Map<Address, PostalAddressDisplay.CameraLine> lines = new HashMap<>();
            for (Address address : addresses) {
                if (address.lookupAddress().isEmpty()) continue;
                var line = mayBeJoined(address) ? joinedAddressLine(region, mode, postal, address.lookupAddress()) : null;
                if (line == null && postal) {
                    var match = OfflineAddressDb.lookup(this, region, address.lookupAddress());
                    if (match != null) line = mode.cameraLine(address, match.road(), match.parcel());
                }
                if (line != null) lines.put(address, line);
            }
            handler.post(() -> {
                if (lines.isEmpty() || cameraAddresses != session || !externalCamera || overlay == null
                        || settings == null || settings.getInt(OfflineAddressDb.REGION, -1) != region
                        || !settings.getString(PostalAddressDisplay.CAMERA, "").equals(preference)) return;
                cameraPostalLines = lines;
                fitCameraBanner(overlay, addresses);
            });
        });
    }

    /** An unregistered address shown as written, whose 동 number may be glued to the lot or building number. */
    private boolean mayBeJoined(Address address) {
        return !address.registered() && address.businessName().isEmpty()
                && (address.source() == Address.Source.FULL_ADDRESS || !address.displayAddress().isEmpty())
                && !PostalAddressDisplay.joinedAddresses(address.lookupAddress()).isEmpty();
    }

    /**
     * Rewrites an address whose glued digits the address DB splits one way only: the 동·호 large with the
     * chosen lot or road address beneath when that display is set, else the whole line as written but spaced.
     */
    private PostalAddressDisplay.CameraLine joinedAddressLine(int region, PostalAddressDisplay mode,
                                                             boolean postal, String raw) {
        var joined = OfflineAddressDb.joinedAddress(this, region, raw);
        if (joined == null) return null;
        if (postal) {
            var match = OfflineAddressDb.lookup(this, region, joined.text());
            var line = match == null ? null : mode.cameraLine(
                    new Address("", joined.text(), Address.Source.FULL_ADDRESS), match.road(), match.parcel());
            if (line != null && !line.detail().isEmpty()) {
                return new PostalAddressDisplay.CameraLine(line.detail(), line.postal(), true);
            }
        }
        return new PostalAddressDisplay.CameraLine(joined.text(), "", false);
    }

    private boolean standbyWanted() {
        return enabled && overlay == null && screenUsable() && !externalCamera
                && !selected.isEmpty() && photoSignAt >= 0
                && SystemClock.elapsedRealtime() - photoSignAt <= CAMERA_HANDOFF_MS;
    }

    private void removeStandbyBanner() {
        cancelStandbyExpiry();
        standbyBanner = OverlayRemoval.hideAndRemove(getSystemService(WindowManager.class), standbyBanner);
    }

    private void cancelStandbyExpiry() {
        if (expireStandby == null) return;
        handler.removeCallbacks(expireStandby);
        expireStandby = null;
    }

    private void syncStandbyBanner() {
        if (!standbyWanted()) {
            if (standbyBanner != null) removeStandbyBanner();
            return;
        }
        if (standbyBanner != null) return;
        var view = new android.widget.FrameLayout(this);
        view.setBackgroundColor(0xFFC4262D);
        view.setImportantForAccessibility(TextView.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        try {
            getSystemService(WindowManager.class).addView(view, standbyParams());
            standbyBanner = view;
            cancelStandbyExpiry();
            expireStandby = () -> {
                if (standbyBanner == view) removeStandbyBanner();
            };
            handler.postDelayed(expireStandby, CAMERA_HANDOFF_MS);
        } catch (RuntimeException unavailable) {
            // The camera path can still add the banner directly.
        }
    }

    private WindowManager.LayoutParams standbyParams() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                dp(24), dp(4), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        return params;
    }

    private void showOverlay() {
        List<Address> addresses = BannerAddresses.unique(cameraAddresses);
        if (addresses.isEmpty()) return;
        if (bannerWindow != null) {
            hideOverlay();
            if (bannerWindow != null) return;
        }
        boolean reuse = standbyBanner != null && standbyBanner.isAttachedToWindow()
                && standbyBanner.getVisibility() == TextView.VISIBLE;
        var window = reuse ? standbyBanner : new android.widget.FrameLayout(this);
        window.setBackgroundColor(Color.TRANSPARENT);
        window.setImportantForAccessibility(TextView.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        TextView banner = new TextView(this);
        banner.setTextColor(Color.WHITE);
        banner.setBackgroundColor(0xBF152430);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(52), dp(9), dp(52), dp(9));
        banner.setMinHeight(dp(52));
        banner.setImportantForAccessibility(TextView.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        fitCameraBanner(banner, addresses);
        window.addView(banner, new android.widget.FrameLayout.LayoutParams(-1, -2));
        addCloseButton(window);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                pendingDongWarning != null ? WindowManager.LayoutParams.MATCH_PARENT : WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        WindowManager manager = getSystemService(WindowManager.class);
        if (pendingDongWarning != null) addDongWarning(window, params, manager);
        try {
            if (reuse) {
                manager.updateViewLayout(window, params);
                cancelStandbyExpiry();
                standbyBanner = null;
            } else manager.addView(window, params);
            bannerWindow = window;
            overlay = banner;
            previousShownDong = currentDong;
            if (!addressAnnounced) {
                addressAnnounced = true;
                addressSpeech.announce(addresses);
            }
        } catch (RuntimeException overlayError) {
            if (reuse && standbyBanner == window) removeStandbyBanner();
            hideOverlay();
            cameraAddresses = Collections.emptyList();
            overlayFailed = true;
            lastIssue = CaptureIssue.OVERLAY;
        }
    }

    private void fitCameraBanner(TextView banner, List<Address> addresses) {
        banner.setText(bannerText(addresses));
        int width = getResources().getDisplayMetrics().widthPixels;
        int maxHeight = getResources().getDisplayMetrics().heightPixels / 3;
        for (int size = addresses.size() == 1 ? 32 : 27; size >= 18; size--) {
            banner.setTextSize(size);
            banner.measure(TextView.MeasureSpec.makeMeasureSpec(width, TextView.MeasureSpec.EXACTLY),
                    TextView.MeasureSpec.makeMeasureSpec(0, TextView.MeasureSpec.UNSPECIFIED));
            if (banner.getMeasuredHeight() <= maxHeight) return;
        }
        lastIssue = CaptureIssue.SCREEN_SPACE;
        banner.setTextSize(16);
        banner.setText("선택 주소가 화면에 다 들어가지 않습니다.\n선택 건수를 줄여 다시 열어 주세요.");
    }

    private void addDongWarning(android.widget.FrameLayout window, WindowManager.LayoutParams params,
                                WindowManager manager) {
        var shade = new android.widget.FrameLayout(this);
        shade.setBackgroundColor(0x99000000);
        shade.setClickable(true);

        var card = new android.widget.LinearLayout(this);
        card.setOrientation(android.widget.LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(20), dp(20), dp(12));
        var background = new GradientDrawable();
        background.setColor(0xFF152430);
        background.setCornerRadius(dp(16));
        card.setBackground(background);

        TextView message = new TextView(this);
        message.setText(pendingDongWarning);
        message.setTextColor(0xFFFF7777);
        message.setTextSize(20);
        message.setGravity(Gravity.CENTER);
        message.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_ASSERTIVE);
        card.addView(message, -1, -2);

        var confirm = new android.widget.Button(this);
        confirm.setText("확인");
        confirm.setOnClickListener(view -> {
            if (bannerWindow != window || pendingDongWarning == null) return;
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            try {
                manager.updateViewLayout(window, params);
            } catch (RuntimeException unavailable) {
                params.height = WindowManager.LayoutParams.MATCH_PARENT;
                return;
            }
            pendingDongWarning = null;
            window.removeView(shade);
        });
        var confirmParams = new android.widget.LinearLayout.LayoutParams(-1, -2);
        confirmParams.topMargin = dp(12);
        card.addView(confirm, confirmParams);
        var cardParams = new android.widget.FrameLayout.LayoutParams(
                Math.min(dp(360), getResources().getDisplayMetrics().widthPixels - dp(32)),
                -2, Gravity.CENTER);
        shade.addView(card, cardParams);
        window.addView(shade, new android.widget.FrameLayout.LayoutParams(-1, -1));
    }

    private void addCloseButton(android.widget.FrameLayout window) {
        TextView button = new TextView(this);
        button.setText("×");
        button.setTextSize(25);
        button.setTextColor(Color.WHITE);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription("주소 배너 닫기");
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(0xFF344958);
        button.setBackground(background);
        button.setOnClickListener(view -> {
            overlayFailed = true;
            hideOverlay();
        });
        int size = dp(44);
        var params = new android.widget.FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.END);
        params.topMargin = dp(4);
        params.setMarginEnd(dp(4));
        window.addView(button, params);
    }

    private CharSequence bannerText(List<Address> addresses) {
        SpannableStringBuilder text = new SpannableStringBuilder();
        if (bannerDongWarning != null) {
            text.append(bannerDongWarning);
            text.setSpan(new RelativeSizeSpan(0.60f), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new ForegroundColorSpan(0xFFFF7777), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        List<DeliveryMemo> memos = DeliveryMemoStore.read(settings);
        boolean checkDelivery = addresses.size() > 1;
        for (Address address : addresses) {
            if (text.length() > 0) text.append('\n');
            boolean fullAddress = !address.displayAddress().isEmpty();
            if (!fullAddress && !address.building().isEmpty()) {
                int nameStart = text.length();
                text.append(address.building());
                text.setSpan(new RelativeSizeSpan(0.50f), nameStart, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new ForegroundColorSpan(0xFFD5E2E8), nameStart, text.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.append('\n');
            }
            var postalLine = cameraPostalLines.get(address);
            int unitStart = text.length();
            boolean postalOnly = postalLine != null && postalLine.detail().isEmpty();
            String unitText = fullAddress || address.source() == Address.Source.FULL_ADDRESS
                    ? PostalAddressDisplay.readable(address.bannerUnit()) : address.bannerUnit();
            text.append(postalLine == null ? unitText : postalOnly ? postalLine.postal() : postalLine.detail());
            text.setSpan(new StyleSpan(Typeface.BOLD), unitStart, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if ((fullAddress || address.source() == Address.Source.FULL_ADDRESS)
                    && (postalLine == null || !postalLine.unit())) {
                text.setSpan(new RelativeSizeSpan(0.74f), unitStart, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (cameraAddresses.size() > 1) {
                int countStart = text.length();
                text.append("  (").append(Integer.toString(BannerAddresses.count(cameraAddresses, address))).append("건)");
                text.setSpan(new RelativeSizeSpan(0.55f), countStart, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (checkDelivery) {
                text.append("  ");
                int noticeStart = text.length();
                text.append("배송상품확인");
                text.setSpan(new RelativeSizeSpan(0.55f), noticeStart, text.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new ForegroundColorSpan(0xFFFFD66E), noticeStart, text.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new StyleSpan(Typeface.BOLD), noticeStart, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (postalLine != null && !postalOnly && !postalLine.postal().isEmpty()) {
                text.append('\n');
                int postalStart = text.length();
                text.append(postalLine.postal());
                text.setSpan(new RelativeSizeSpan(0.62f), postalStart, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new ForegroundColorSpan(0xFFD5E2E8), postalStart, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            String memo = DeliveryMemo.find(memos, address);
            if (!memo.isEmpty()) {
                text.append('\n');
                appendMemo(text, "메모: " + memo);
            }
            if (address.source() == Address.Source.RECIPIENT) {
                text.append('\n');
                int sourceStart = text.length();
                text.append("수하인란 기준");
                text.setSpan(new RelativeSizeSpan(0.50f), sourceStart, text.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new ForegroundColorSpan(0xFFD5E2E8), sourceStart, text.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        for (String line : PhoneMemo.bannerLines(PhoneMemoStore.read(settings), cameraPhones, checkDelivery)) {
            text.append('\n');
            appendMemo(text, line);
        }
        return text;
    }

    private static void appendMemo(SpannableStringBuilder text, String memo) {
        int start = text.length();
        text.append(memo);
        text.setSpan(new RelativeSizeSpan(0.72f), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(0xFFFFD66E), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new StyleSpan(Typeface.BOLD), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    void dismissAllBanners() {
        dismissedUntilDeliveryList = true;
        lastPhotoScreenAt = -1;
        endSession("배너 닫기 또는 접수 시작");
    }

    private void hideOverlay() {
        addressPhoto.hide();
        handler.removeCallbacks(retryOverlayRemoval);
        overlay = null;
        if (bannerWindow == null) return;
        WindowManager manager = getSystemService(WindowManager.class);
        bannerWindow = OverlayRemoval.hideAndRemove(manager, bannerWindow);
        if (bannerWindow == null) {
            overlayRemovalRetries = 0;
        } else if (overlayRemovalRetries < 3) {
            overlayRemovalRetries++;
            handler.postDelayed(retryOverlayRemoval, 250);
        }
    }

    private void resetSelection() {
        autoCameraStartedAt = -1;
        if (!externalCamera && standbyBanner != null) removeStandbyBanner();
        if (photoSignAt >= 0 || reading) generation++;
        photoSignAt = -1;
        lastAttemptAt = 0;
        attempts = 0;
        reading = false;
        readerIssue = null;
        selected = Collections.emptyList();
        lastTreeSelection = Collections.emptyList();
        selectedPhones = Collections.emptySet();
    }

    private void endCamera() {
        pendingDongWarning = null;
        bannerDongWarning = null;
        addressAnnounced = false;
        addressSpeech.stop();
        externalCamera = false;
        cameraWindowId = -1;
        overlayFailed = false;
        cameraAddresses = Collections.emptyList();
        cameraPostalLines = Collections.emptyMap();
        cameraPhones = Collections.emptySet();
        hideOverlay();
    }

    private void endSession(String reason) {
        if (deliveryProgress != null) deliveryProgress.stopResultTracking(reason);
        clearSession();
    }

    private void clearSession() {
        if (pickupTally != null) pickupTally.hide();
        if (codTrack != null) codTrack.hide();
        if (quickMove != null) quickMove.hide();
        leaveDeliveryProgress();
        resetScanList();
        handler.removeCallbacks(contentRefresh);
        lastMalpsActiveAt = -1;
        incomingCameraId = -1;
        missingRootAt = -1;
        resetSelection();
        endCamera();
    }

    private void leaveDeliveryProgress() {
        leaveDeliveryProgress(-1);
    }

    private void leaveDeliveryProgress(int windowId) {
        var progress = enabledDeliveryProgress();
        if (progress != null) progress.leave(windowId);
        else if (deliveryProgress != null) deliveryProgress.disable();
    }

    private DeliveryProgressController enabledDeliveryProgress() {
        if (!enabled || settings == null || !DeliveryProgressStore.bannerEnabled(settings) || !screenUsable()) return null;
        if (deliveryProgress == null) deliveryProgress = new DeliveryProgressController(this);
        return deliveryProgress;
    }

    static void deliveryHistoryDeleted() {
        var service = current;
        if (service != null && service.deliveryProgress != null) service.deliveryProgress.historyDeleted();
    }

    private void checkDeliveryWindowCoverage() {
        try { deliveryProgress.checkWindowCoverage(); }
        catch (RuntimeException unavailable) { leaveDeliveryProgress(); }
    }

    @Override public void onInterrupt() {
        clearSession();
    }

    private void disconnect() {
        boolean wasConnected = current == this;
        if (watchingScreen) {
            unregisterReceiver(screenReceiver);
            watchingScreen = false;
        }
        handler.removeCallbacks(resumeScreen);
        handler.removeCallbacks(refresh);
        handler.removeCallbacks(onlineLicenseTick);
        if (settings != null) settings.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        settings = null;
        enabled = false;
        endSession("접근성 서비스 연결 종료");
        removeStandbyBanner();
        syncForeground(false);
        if (current == this) current = null;
        if (wasConnected) ServiceRecovery.disconnected(this);
    }

    @Override public boolean onUnbind(Intent intent) {
        disconnect();
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        if (PickupBatchFlow.active()) PickupBatchFlow.stop();
        else if (PickupFlow.active()) PickupFlow.stop();
        disconnect();
        addressSpeech.close();
        super.onDestroy();
    }
}



