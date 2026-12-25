package br.reino.letras;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.*;
import android.speech.tts.*;
import android.webkit.*;
import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
    WebView web;
    TextToSpeech tts;
    SpeechRecognizer rec;
    volatile boolean ready;
    volatile int id;
    Runnable pending;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Voz(), "Voz");
        tts = new TextToSpeech(this, st -> {
            if (st != TextToSpeech.SUCCESS) { js("window.__tts&&__tts('erro')"); return; }
            tts.setLanguage(new Locale("pt", "BR"));
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                public void onStart(String u) { ev(u, "start"); }
                public void onDone(String u) { ev(u, "end"); }
                public void onError(String u) { ev(u, "erro"); }
            });
            ready = true;
            if (pending != null) pending.run();
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    void ev(String u, String e) {
        if (u.equals(String.valueOf(id))) js("window.__tts&&__tts('" + e + "')");
    }

    void js(String code) { runOnUiThread(() -> web.evaluateJavascript(code, null)); }

    void sr(String type, String data) { js("window.__sr&&__sr('" + type + "'," + data + ")"); }

    class Voz {
        @JavascriptInterface public String voices() {
            JSONArray a = new JSONArray();
            try {
                if (ready) for (Voice v : tts.getVoices())
                    if (v.getLocale().getLanguage().startsWith("p") && !v.isNetworkConnectionRequired())
                        a.put(new JSONObject().put("name", v.getName()).put("lang", v.getLocale().toLanguageTag()));
            } catch (Exception e) { }
            return a.toString();
        }

        @JavascriptInterface public void speak(String text, String voice, float rate, float pitch) {
            runOnUiThread(() -> {
                int n = ++id;
                pending = () -> {
                    if (n != id) return;
                    try {
                        for (Voice v : tts.getVoices()) if (v.getName().equals(voice)) tts.setVoice(v);
                    } catch (Exception e) { }
                    tts.setSpeechRate(rate);
                    tts.setPitch(pitch);
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, String.valueOf(n));
                };
                if (ready) pending.run();
            });
        }

        @JavascriptInterface public void stop() {
            runOnUiThread(() -> { id++; tts.stop(); });
        }

        @JavascriptInterface public boolean mic() {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return false;
        }

        @JavascriptInterface public void listen() { runOnUiThread(MainActivity.this::ouvir); }

        @JavascriptInterface public void abort() { runOnUiThread(MainActivity.this::parar); }
    }

    void parar() {
        if (rec != null) { rec.destroy(); rec = null; }
    }

    void ouvir() {
        parar();
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            sr("error", "'service-not-allowed'"); sr("end", "null"); return;
        }
        rec = SpeechRecognizer.createSpeechRecognizer(this);
        rec.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle b) { sr("start", "null"); }
            public void onResults(Bundle b) { enviar("final", b); sr("end", "null"); }
            public void onPartialResults(Bundle b) { enviar("parcial", b); }
            public void onError(int e) {
                String n = e == SpeechRecognizer.ERROR_NETWORK ? "network"
                    : e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ? "not-allowed" : "no-speech";
                sr("error", "'" + n + "'"); sr("end", "null");
            }
            public void onBeginningOfSpeech() { }
            public void onRmsChanged(float v) { }
            public void onBufferReceived(byte[] x) { }
            public void onEndOfSpeech() { }
            public void onEvent(int t, Bundle b) { }
        });
        rec.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 6));
    }

    void enviar(String type, Bundle b) {
        ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (l == null || l.isEmpty() || l.get(0).isEmpty()) return;
        float[] c = b.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES);
        StringBuilder k = new StringBuilder("[");
        if (c != null) for (float f : c) k.append(f).append(',');
        sr(type, new JSONArray(l) + "," + k + "]");
    }

    @Override protected void onPause() {
        super.onPause();
        id++; tts.stop(); parar();
        web.onPause(); web.pauseTimers();
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume(); web.resumeTimers();
    }

    @Override protected void onDestroy() {
        parar(); tts.shutdown(); web.destroy();
        super.onDestroy();
    }
}
