package org.delivery.overlaytest;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.widget.Toast;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class AddressSpeech {
    static final String KEY = "speakRegisteredAddressWithDefaultEngine";
    static final String SCAN_COUNT_KEY = "speakScanCount";
    private static final String ENGINE_HELP = "voiceEngineInitializationFailed";
    private static final long SCAN_COUNT_DELAY_MS = 1_500;
    private static final Pattern UNIT = Pattern.compile("(?:[0-9]{1,4}동 +)?[0-9]{1,5}호");
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextToSpeech engine;
    private String pending;
    private String pendingSetting;
    private String delayedScanCount;
    private final Runnable speakDelayedCount = this::speakScanCount;
    private int generation;
    private boolean ready;
    private static boolean deliveryVoiceActive;

    AddressSpeech(Context context) {
        this.context = context;
    }

    static boolean needsEngineHelp(Context context) {
        return AddonState.preferences(context).getBoolean(ENGINE_HELP, false);
    }

    static void setDeliveryVoiceActive(boolean active) {
        deliveryVoiceActive = active;
    }

    void announce(List<Address> addresses) {
        if (deliveryVoiceActive || !AddonState.preferences(context).getBoolean(KEY, false)) return;
        var units = new LinkedHashSet<String>();
        for (Address address : addresses) {
            if (address.registered() && UNIT.matcher(address.unit()).matches()) units.add(address.unit());
        }
        if (units.isEmpty()) return;
        announceText(String.join(", ", units), KEY);
    }

    void announceCount(int count, boolean cashOnDelivery) {
        if (deliveryVoiceActive || !AddonState.preferences(context).getBoolean(SCAN_COUNT_KEY, false)) return;
        cancelScanCount();
        delayedScanCount = koreanCount(count) + (cashOnDelivery ? ", 착불" : "");
        prepare();
        main.postDelayed(speakDelayedCount, SCAN_COUNT_DELAY_MS);
    }

    private void speakScanCount() {
        String text = delayedScanCount;
        delayedScanCount = null;
        if (text != null) announceText(text, SCAN_COUNT_KEY);
    }

    void cancelScanCount() {
        main.removeCallbacks(speakDelayedCount);
        delayedScanCount = null;
        if (SCAN_COUNT_KEY.equals(pendingSetting)) pending = null;
    }

    private static String koreanCount(int count) {
        if (count == 0) return "영";
        String digits = "영일이삼사오육칠팔구";
        String units = "천백십";
        StringBuilder words = new StringBuilder();
        for (int divisor = 1_000, place = 0; divisor > 0; divisor /= 10, place++) {
            int digit = count / divisor % 10;
            if (digit == 0) continue;
            if (digit > 1 || divisor == 1) words.append(digits.charAt(digit));
            if (divisor > 1) words.append(units.charAt(place));
        }
        return words.toString();
    }

    private void announceText(String text, String setting) {
        if (!AddonState.preferences(context).getBoolean(setting, false)) return;
        pending = text;
        pendingSetting = setting;
        if (ready) speakPending();
        else prepare();
    }

    void prepare() {
        var settings = AddonState.preferences(context);
        if (engine != null || (!settings.getBoolean(KEY, false) && !settings.getBoolean(SCAN_COUNT_KEY, false))) return;
        int request = ++generation;
        try {
            engine = new TextToSpeech(context.getApplicationContext(),
                    result -> main.post(() -> initialize(request, result)));
        } catch (RuntimeException unavailable) {
            fail();
        }
    }

    private void initialize(int request, int result) {
        if (generation != request || engine == null) return;
        try {
            if (result == TextToSpeech.ERROR) {
                var settings = AddonState.preferences(context);
                if (!settings.getBoolean(ENGINE_HELP, false)) {
                    settings.edit().putBoolean(ENGINE_HELP, true).apply();
                    Toast.makeText(context, "음성 연결 실패(-1). 촬영 설정의 음성 엔진 안내를 확인하세요.",
                            Toast.LENGTH_LONG).show();
                }
                close();
                return;
            }
            if (result != TextToSpeech.SUCCESS
                    || engine.setLanguage(Locale.KOREA) < TextToSpeech.LANG_AVAILABLE) {
                fail();
                return;
            }
            engine.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            var settings = AddonState.preferences(context);
            if (settings.getBoolean(ENGINE_HELP, false)) settings.edit().remove(ENGINE_HELP).apply();
            ready = true;
            speakPending();
        } catch (RuntimeException unavailable) {
            fail();
        }
    }

    private void speakPending() {
        String text = pending;
        pending = null;
        if (deliveryVoiceActive || text == null || !AddonState.preferences(context).getBoolean(pendingSetting, false)) return;
        try {
            boolean scanCount = SCAN_COUNT_KEY.equals(pendingSetting);
            Bundle parameters = scanCount ? new Bundle() : null;
            if (scanCount) parameters.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
            if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, parameters,
                    scanCount ? "scan-count" : "registered-address")
                    != TextToSpeech.SUCCESS) showFailure();
        } catch (RuntimeException unavailable) {
            showFailure();
            close();
        }
    }

    private void fail() {
        if (pending != null) showFailure();
        close();
    }

    private void showFailure() {
        Toast.makeText(context, "음성을 재생하지 못했습니다. 휴대전화의 글자 읽어주기 설정을 확인하세요.",
                Toast.LENGTH_SHORT).show();
    }

    void stop() {
        cancelScanCount();
        pending = null;
        if (!ready || engine == null) return;
        try {
            engine.stop();
        } catch (RuntimeException unavailable) {
            close();
        }
    }

    void close() {
        cancelScanCount();
        generation++;
        pending = null;
        ready = false;
        TextToSpeech previous = engine;
        engine = null;
        if (previous == null) return;
        try {
            previous.shutdown();
        } catch (RuntimeException ignored) {
            // The speech engine may have disconnected.
        }
    }
}

