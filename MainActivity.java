package com.fruitadventure.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;

/**
 * 摘水果 · 儿童控制器
 * 原生壳：首次配置服务器地址；WebView 承载已验证的 H5 控制器；
 * 通过 SpeechBridge 向网页暴露 Android 系统语音识别，绕开浏览器安全上下文限制。
 */
public class MainActivity extends Activity {

    private static final String TAG = "FruitAdventure";
    private static final String PREF = "fa_prefs";
    private static final String KEY_SERVER = "server_base";
    private static final int REQ_AUDIO = 1001;

    private WebView web;
    private SpeechRecognizer recognizer;
    private AudioManager audioManager;
    private int originalVolume = -1;
    private boolean listening = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

        SharedPreferences prefs = getSharedPreferences(PREF, MODE_PRIVATE);
        String server = prefs.getString(KEY_SERVER, "");
        if (server.isEmpty()) {
            showSetupScreen();
        } else {
            launchWebView(server);
        }
    }

    // ---------- 首次配置服务器地址 ----------
    private void showSetupScreen() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(28);
        box.setPadding(pad, pad, pad, pad);

        EditText input = new EditText(this);
        input.setHint(R.string.hint_server);
        input.setSingleLine(true);
        input.setTextSize(18);
        input.setPadding(dp(14), dp(12), dp(14), dp(12));

        Button ok = new Button(this);
        ok.setText(R.string.btn_connect);
        ok.setTextSize(18);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        ok.setLayoutParams(lp);

        ok.setOnClickListener(v -> {
            String raw = input.getText().toString().trim().replaceAll("/+$", "");
            if (raw.isEmpty()) {
                Toast.makeText(this, "请输入电脑地址", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!raw.startsWith("http://") && !raw.startsWith("https://")) raw = "http://" + raw;
            getSharedPreferences(PREF, MODE_PRIVATE).edit().putString(KEY_SERVER, raw).apply();
            launchWebView(raw);
        });

        box.addView(input);
        box.addView(ok);
        setContentView(box);
    }

    private void launchWebView(String server) {
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setAllowFileAccess(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        }
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new SpeechBridge(), "AndroidSpeech");
        setContentView(web);
        web.loadUrl(server + "/phone");
    }

    // ---------- 供网页调用的原生语音桥 ----------
    public class SpeechBridge {
        @JavascriptInterface
        public boolean isAvailable() {
            return SpeechRecognizer.isRecognitionAvailable(MainActivity.this);
        }

        @JavascriptInterface
        public void startListening() {
            runOnUiThread(() -> {
                if (listening) return;
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
                    return;
                }
                doStartListening();
            });
        }

        @JavascriptInterface
        public void stopListening() {
            runOnUiThread(() -> {
                if (recognizer != null) {
                    try { recognizer.stopListening(); } catch (Exception ignored) {}
                }
                listening = false;
                restoreVolume();
            });
        }
    }

    private void doStartListening() {
        try {
            if (recognizer != null) {
                try { recognizer.destroy(); } catch (Exception ignored) {}
                recognizer = null;
            }
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) {
                    listening = true;
                    duckTvVolume();
                    callJs("window.onSpeechState && window.onSpeechState('ready')");
                }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float r) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {
                    listening = false;
                    restoreVolume();
                    callJs("window.onSpeechState && window.onSpeechState('end')");
                }
                @Override public void onError(int code) {
                    listening = false;
                    restoreVolume();
                    callJs("window.onSpeechError && window.onSpeechError(" + code + ")");
                }
                @Override public void onResults(Bundle r) {
                    listening = false;
                    restoreVolume();
                    ArrayList<String> res = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (res == null || res.isEmpty()) {
                        callJs("window.onSpeechError && window.onSpeechError(8)");
                        return;
                    }
                    StringBuilder arr = new StringBuilder("[");
                    for (int i = 0; i < res.size(); i++) {
                        if (i > 0) arr.append(",");
                        arr.append("\"").append(jsEscape(res.get(i))).append("\"");
                    }
                    arr.append("]");
                    callJs("window.onSpeechResult && window.onSpeechResult(" + arr + ")");
                }
                @Override public void onPartialResults(Bundle b) {}
                @Override public void onEvent(int e, Bundle b) {}
            });

            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.CHINA.toString());
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            recognizer.startListening(intent);
            callJs("window.onSpeechState && window.onSpeechState('starting')");
        } catch (Exception e) {
            Log.e(TAG, "startListening failed", e);
            callJs("window.onSpeechError && window.onSpeechError(-1)");
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if (req == REQ_AUDIO) {
            if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
                doStartListening();
            } else {
                callJs("window.onSpeechError && window.onSpeechError(4)");
            }
        }
    }

    // 说话时压低电视端串音：本地无法直接调电视音量，此处仅降低设备媒体音量作为兜底
    private void duckTvVolume() {
        try {
            originalVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
            int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(1, max / 5), 0);
        } catch (Exception ignored) {}
    }

    private void restoreVolume() {
        try {
            if (originalVolume >= 0) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, originalVolume, 0);
                originalVolume = -1;
            }
        } catch (Exception ignored) {}
    }

    private void callJs(String expr) {
        if (web == null) return;
        web.evaluateJavascript(expr, null);
    }

    private static String jsEscape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onBackPressed() {
        // 儿童场景下禁用返回键，避免误退出；退出请用家长长按（网页端）或最近任务切换
        Toast.makeText(this, "请用页面内的退出按钮", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignored) {}
        }
        restoreVolume();
        super.onDestroy();
    }
}
