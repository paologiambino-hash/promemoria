package it.paolo.promemoria;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlarmManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.KeyEvent;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int RICHIESTA_VOCE = 41;
    private static final int PERMESSO_MICROFONO = 42;
    private static final int PERMESSO_NOTIFICHE = 43;
    private static final int PERMESSO_GAIA = 44;

    private WebView webView;
    private TextToSpeech sintesi;
    private boolean sintesiPronta;
    private boolean richiestaAllarmeMostrata;
    private boolean gaiaDaRiprendere;

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        GaiaService.aggiorna(this);

        webView = new WebView(this);
        WebSettings impostazioni = webView.getSettings();
        impostazioni.setJavaScriptEnabled(true);
        impostazioni.setDomStorageEnabled(true);
        impostazioni.setAllowFileAccess(true);
        impostazioni.setAllowContentAccess(false);
        impostazioni.setMediaPlaybackRequiresUserGesture(false);
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new PonteAndroid(), "AndroidPromemoria");
        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");

        sintesi = new TextToSpeech(getApplicationContext(), stato -> {
            if (stato == TextToSpeech.SUCCESS && sintesi != null) {
                int risultato = sintesi.setLanguage(Locale.ITALIAN);
                sintesiPronta = risultato != TextToSpeech.LANG_MISSING_DATA
                        && risultato != TextToSpeech.LANG_NOT_SUPPORTED;
                sintesi.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String utteranceId) {}
                    @Override public void onDone(String utteranceId) {
                        runOnUiThread(MainActivity.this::riprendiGaiaDopoVoce);
                    }
                    @Override public void onError(String utteranceId) {
                        runOnUiThread(MainActivity.this::riprendiGaiaDopoVoce);
                    }
                });
            }
        });
    }

    private void eseguiJavascript(String codice) {
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(codice, null);
        });
    }

    private void richiediAllarmiPrecisi() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || richiestaAllarmeMostrata) return;
        AlarmManager manager = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (manager != null && !manager.canScheduleExactAlarms()) {
            richiestaAllarmeMostrata = true;
            try {
                startActivity(new Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:" + getPackageName())
                ));
            } catch (ActivityNotFoundException ignored) {}
        }
    }

    private void preparaPermessiNotifiche() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    PERMESSO_NOTIFICHE
            );
            return;
        }
        richiediAllarmiPrecisi();
    }

    private void apriImpostazioniSistema() {
        try {
            startActivity(new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())
            ));
        } catch (ActivityNotFoundException eccezione) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private void preparaGaia() {
        if (!Impostazioni.comandiBlocco(this)) {
            GaiaService.aggiorna(this);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, PERMESSO_GAIA);
            return;
        }
        GaiaService.aggiorna(this);
    }

    private void avviaRiconoscimentoVocale() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO},
                    PERMESSO_MICROFONO
            );
            return;
        }

        gaiaDaRiprendere = Impostazioni.comandiBlocco(this);
        GaiaService.pausa(this);
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "it-IT")
                .putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, "it-IT")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Cosa devo ricordarti?");
        try {
            startActivityForResult(intent, RICHIESTA_VOCE);
        } catch (ActivityNotFoundException eccezione) {
            eseguiJavascript("annullaVoceAndroid()");
            pronuncia("Il riconoscimento vocale non è disponibile su questo telefono.");
        }
    }

    private void pronuncia(String testo) {
        if (!Impostazioni.voce(this)) {
            riprendiGaiaDopoVoce();
            return;
        }
        runOnUiThread(() -> {
            if (sintesiPronta && sintesi != null) {
                Bundle parametri = new Bundle();
                parametri.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, Impostazioni.voceVolume(this));
                sintesi.speak(testo, TextToSpeech.QUEUE_FLUSH, parametri, "promemoria-voce");
            } else riprendiGaiaDopoVoce();
        });
    }

    private void riprendiGaiaDopoVoce() {
        if (!gaiaDaRiprendere) return;
        gaiaDaRiprendere = false;
        GaiaService.riprendi(this);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != RICHIESTA_VOCE) return;

        if (resultCode == RESULT_OK && data != null) {
            ArrayList<String> risultati = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (risultati != null && !risultati.isEmpty()) {
                String risposta = ComandiVocali.esegui(getApplicationContext(), risultati.get(0));
                eseguiJavascript("annullaVoceAndroid();sincronizzaComandiAndroid()");
                pronuncia(risposta);
                return;
            }
        }
        eseguiJavascript("annullaVoceAndroid()");
        riprendiGaiaDopoVoce();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean concesso = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;

        if (requestCode == PERMESSO_NOTIFICHE) {
            richiediAllarmiPrecisi();
            GaiaService.aggiorna(this);
        } else if (requestCode == PERMESSO_MICROFONO) {
            if (concesso) avviaRiconoscimentoVocale();
            else eseguiJavascript("annullaVoceAndroid()");
        } else if (requestCode == PERMESSO_GAIA) {
            if (concesso) GaiaService.aggiorna(this);
            else pronuncia("Per attivare Gaia devi consentire l'uso del microfono.");
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent evento) {
        // Dentro l'app, il tasto volume + avvia l'ascolto di Gaia.
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP && evento.getRepeatCount() == 0) {
            avviaRiconoscimentoVocale();
            return true;
        }
        return super.onKeyDown(keyCode, evento);
    }

    @Override
    protected void onResume() {
        super.onResume();
        eseguiJavascript("if (typeof sincronizzaComandiAndroid === 'function') sincronizzaComandiAndroid()");
        aggiornaUfficio();
    }

    private void aggiornaUfficio() {
        new Thread(() -> {
            UfficioSync.sincronizza(getApplicationContext());
            eseguiJavascript("if (typeof mostraUfficio === 'function') mostraUfficio()");
        }).start();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (sintesi != null) {
            sintesi.stop();
            sintesi.shutdown();
        }
        if (webView != null) webView.destroy();
        super.onDestroy();
    }

    public class PonteAndroid {
        @JavascriptInterface
        public String statoUfficio() {
            return UfficioSync.stato(getApplicationContext());
        }

        @JavascriptInterface
        public void collegaUfficio(String codice) {
            new Thread(() -> {
                String errore = UfficioSync.collega(getApplicationContext(), codice);
                eseguiJavascript("ufficioCollegato(" + JSONObject.quote(errore) + ")");
            }).start();
        }

        @JavascriptInterface
        public void scollegaUfficio() {
            UfficioSync.scollega(getApplicationContext());
        }

        @JavascriptInterface
        public void aggiornaUfficio() {
            runOnUiThread(MainActivity.this::aggiornaUfficio);
        }

        @JavascriptInterface
        public void programma(String id, String testo, long quando) {
            PromemoriaStore.programma(getApplicationContext(), id, testo, quando);
        }

        @JavascriptInterface
        public void cancella(String id) {
            PromemoriaStore.cancella(getApplicationContext(), id);
        }

        @JavascriptInterface
        public void sincronizza(String attivitaJson) {
            PromemoriaStore.sincronizza(getApplicationContext(), attivitaJson);
        }

        @JavascriptInterface
        public void aggiornaImpostazioni(String json) {
            Impostazioni.aggiorna(getApplicationContext(), json);
            runOnUiThread(() -> GaiaService.aggiorna(getApplicationContext()));
        }

        @JavascriptInterface
        public void preparaGaia() {
            runOnUiThread(MainActivity.this::preparaGaia);
        }

        @JavascriptInterface
        public String prelevaComandi() {
            return ComandiVocali.prelevaOperazioni(getApplicationContext());
        }

        @JavascriptInterface
        public void apriImpostazioniSistema() {
            runOnUiThread(MainActivity.this::apriImpostazioniSistema);
        }

        @JavascriptInterface
        public void preparaNotifiche() {
            runOnUiThread(MainActivity.this::preparaPermessiNotifiche);
        }

        @JavascriptInterface
        public void avviaVoce() {
            runOnUiThread(MainActivity.this::avviaRiconoscimentoVocale);
        }

        @JavascriptInterface
        public void parla(String testo) {
            pronuncia(testo);
        }

        @JavascriptInterface
        public void provaAvviso() {
            NotificationHelper.mostra(
                    getApplicationContext(),
                    "prova",
                    "Prova di notifica: funziona!",
                    false
            );
        }
    }
}
