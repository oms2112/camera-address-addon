package org.delivery.overlaytest;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** A foreground-only trial for one local voice question and a read-only count. */
public final class DeliveryCountVoiceActivity extends Activity {
    private static final int MICROPHONE = 1;
    private static final String QUESTION = "“몇 건 남았어?” 또는 “남은 택배 알려줘”라고 말해 보세요.";
    private static final String NOT_HEARD = "음성을 알아듣지 못했어요. 다시 누른 뒤 ‘듣는 중’에 말해 주세요.";
    private static final String NO_RECOGNIZER = "이 휴대전화에서 기기 내 음성 인식을 사용할 수 없습니다.";
    private static final String NO_KOREAN_MODEL = "기기 내 한국어 음성 인식을 준비한 뒤 다시 시도해 주세요.";
    private final Handler main = new Handler(Looper.getMainLooper());
    private Button ask;
    private TextView status;
    private final Runnable listenTimeout = () -> {
        endAttempt();
        status.setText("음성 입력 시간이 지났습니다. 다시 눌러 주세요.");
    };
    private final Runnable playbackTimeout = this::endAttempt;
    private SpeechRecognizer recognizer;
    private TextToSpeech speaker;
    private int speechRequest;
    private boolean resumed, listenAfterPermission, ownsAudio;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var ui = new DashboardUi(this);
        var scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.background);
        var page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(16));
        scroll.addView(page);
        setContentView(scroll);
        ui.subpageHeader(page, "남은 배송 음성 조회");

        var card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ui.shape(ui.surface, 16, true));
        card.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(12));
        var size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = ui.dp(12);
        page.addView(card, size);

        status = new TextView(this);
        status.setText(QUESTION);
        status.setTextColor(ui.ink);
        status.setTextSize(17);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(status, new LinearLayout.LayoutParams(-1, -2));
        ask = ui.pageAction(card, "음성으로 묻기", 0, ui.surface, ui.accent, this::toggleListening);
        var privacy = new TextView(this);
        privacy.setText("음성은 이 휴대전화 안에서만 처리해요.");
        privacy.setTextColor(ui.muted);
        privacy.setTextSize(13);
        card.addView(privacy, new LinearLayout.LayoutParams(-1, -2));
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (listenAfterPermission) {
            listenAfterPermission = false;
            startListening();
        }
    }

    @Override protected void onPause() {
        resumed = false;
        if (recognizer != null) status.setText(QUESTION);
        endAttempt();
        super.onPause();
    }

    private void toggleListening() {
        if (recognizer != null) {
            endAttempt();
            status.setText(QUESTION);
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            status.setText(NO_RECOGNIZER);
        } else {
            endAttempt();
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                startListening();
            else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != MICROPHONE || isFinishing()) return;
        if (results.length == 0 || results[0] != PackageManager.PERMISSION_GRANTED) {
            status.setText("음성으로 물으려면 마이크 권한을 허용해 주세요.");
        } else if (resumed) startListening();
        else listenAfterPermission = true;
    }

    private void startListening() {
        if (!resumed || isFinishing() || recognizer != null) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            ownsAudio = true;
            DeliveryService.setDeliveryVoiceActive(true);
            var current = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            recognizer = current;
            current.setRecognitionListener(new RecognitionListener() {
                @Override public void onResults(Bundle results) {
                    if (recognizer != current || !resumed) return;
                    var phrases = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    stopListening();
                    if (!DeliveryProgressText.matchesRemainingVoiceQuestion(phrases)) {
                        endAttempt();
                        status.setText(phrases == null || phrases.isEmpty() ? NOT_HEARD
                                : "남은 배송 건수를 묻는 질문을 알아듣지 못했어요.\n" + QUESTION);
                        return;
                    }
                    long now = System.currentTimeMillis();
                    var store = DeliveryProgressStore.get(DeliveryCountVoiceActivity.this);
                    var day = store.today(now);
                    speak(store.saveError() ? "배송 기록을 확인하지 못했습니다."
                            : DeliveryProgressText.remainingVoiceAnswer(day, now));
                }

                @Override public void onError(int error) {
                    if (recognizer != current) return;
                    endAttempt();
                    status.setText(switch (error) {
                        case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                             SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> NO_KOREAN_MODEL;
                        case SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> NOT_HEARD;
                        case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "마이크 권한을 확인해 주세요.";
                        default -> "음성을 듣지 못했습니다. 다시 눌러 주세요.";
                    });
                }

                @Override public void onEndOfSpeech() {
                    if (recognizer == current) status.setText("질문을 확인하는 중…");
                }
                @Override public void onReadyForSpeech(Bundle params) {
                    if (recognizer == current) status.setText("듣는 중… " + QUESTION);
                }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rms) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onPartialResults(Bundle results) {}
                @Override public void onEvent(int event, Bundle params) {}
            });
            status.setText("마이크를 준비하는 중…");
            ask.setText("듣기 중지");
            main.postDelayed(listenTimeout, 10_000);
            var request = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                request.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, new ArrayList<>(List.of(
                        "남은 배송 몇 건이야", "몇 건 남았어", "택배 몇 개 남았어",
                        "배송 얼마나 남았어요", "남은 택배 알려줘")));
            }
            current.startListening(request);
        } catch (RuntimeException unavailable) {
            endAttempt();
            status.setText(NO_RECOGNIZER);
        }
    }

    private void stopListening() {
        main.removeCallbacks(listenTimeout);
        var previous = recognizer;
        recognizer = null;
        ask.setText("음성으로 묻기");
        if (previous != null) {
            previous.cancel();
            previous.destroy();
        }
    }

    private void speak(String answer) {
        status.setText(answer);
        stopSpeaking();
        int request = speechRequest;
        main.postDelayed(playbackTimeout, 25_000);
        try {
            speaker = new TextToSpeech(getApplicationContext(),
                    result -> main.post(() -> readAnswer(request, result, answer)));
        } catch (RuntimeException unavailable) {
            showSpeechFailure(answer);
        }
    }

    private void readAnswer(int request, int result, String answer) {
        if (request != speechRequest || !resumed || speaker == null) return;
        try {
            var voices = result == TextToSpeech.SUCCESS ? speaker.getVoices() : null;
            var localKorean = voices == null ? null : voices.stream()
                    .filter(voice -> "ko".equals(voice.getLocale().getLanguage())
                            && !voice.isNetworkConnectionRequired()
                            && !voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                    .findFirst().orElse(null);
            if (localKorean == null || speaker.setVoice(localKorean) != TextToSpeech.SUCCESS) {
                showSpeechFailure(answer);
                return;
            }
            speaker.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            speaker.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) {
                    main.post(() -> { if (request == speechRequest) endAttempt(); });
                }
                @Override public void onError(String id) {
                    main.post(() -> { if (request == speechRequest && resumed) showSpeechFailure(answer); });
                }
            });
            if (speaker.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "remaining-delivery") != TextToSpeech.SUCCESS)
                showSpeechFailure(answer);
        } catch (RuntimeException unavailable) {
            showSpeechFailure(answer);
        }
    }

    private void showSpeechFailure(String answer) {
        status.setText(answer + "\n휴대전화의 기기 내 한국어 읽기 음성을 확인해 주세요.");
        endAttempt();
    }

    private void stopSpeaking() {
        main.removeCallbacks(playbackTimeout);
        speechRequest++;
        var previous = speaker;
        speaker = null;
        if (previous != null) previous.shutdown();
    }

    private void endAttempt() {
        stopListening();
        stopSpeaking();
        if (ownsAudio) {
            ownsAudio = false;
            DeliveryService.setDeliveryVoiceActive(false);
        }
    }
}
