package it.paolo.promemoria;

import android.Manifest;
import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Servizio facoltativo, avviato mentre l'app è visibile, per riconoscere “Gaia ci sei?”.
 * Il microfono resta segnalato da Android e dalla notifica permanente.
 */
public class GaiaService extends Service implements RecognitionListener {
    private static final String AZIONE_PAUSA = "it.paolo.promemoria.GAIA_PAUSA";
    private static final String AZIONE_RIPRENDI = "it.paolo.promemoria.GAIA_RIPRENDI";
    private static final int ATTESA_GAIA = 0;
    private static final int INVITO = 1;
    private static final int ATTESA_COMANDO = 2;
    private static final int RISPOSTA = 3;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer riconoscimento;
    private TextToSpeech sintesi;
    private boolean sintesiPronta;
    private boolean inPausa;
    private int fase = ATTESA_GAIA;
    private int erroriConsecutivi;

    private final Runnable riparti = new Runnable() {
        @Override public void run() { avviaAscolto(); }
    };

    static void aggiorna(Context context) {
        if (!Impostazioni.comandiBlocco(context)) {
            context.stopService(new Intent(context, GaiaService.class));
            ComandoVocaleHelper.annulla(context);
            return;
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            ComandoVocaleHelper.mostra(
                    context,
                    "Gaia: serve il microfono",
                    "Apri Promemoria, apri Impostazioni e consenti il microfono per attivare «Gaia ci sei?»."
            );
            return;
        }
        try {
            // Viene chiamato dall'Activity visibile: il servizio si mette subito in foreground.
            context.startService(new Intent(context, GaiaService.class));
        } catch (RuntimeException eccezione) {
            ComandoVocaleHelper.mostra(
                    context,
                    "Gaia non è ancora attiva",
                    "Apri Promemoria e salva di nuovo le impostazioni per riattivare i comandi vocali."
            );
        }
    }

    static void pausa(Context context) {
        if (Impostazioni.comandiBlocco(context)) {
            context.startService(new Intent(context, GaiaService.class).setAction(AZIONE_PAUSA));
        }
    }

    static void riprendi(Context context) {
        if (Impostazioni.comandiBlocco(context)
                && context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            context.startService(new Intent(context, GaiaService.class).setAction(AZIONE_RIPRENDI));
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            ComandoVocaleHelper.annulla(this);
            stopSelf();
            return;
        }

        Notification notifica = ComandoVocaleHelper.notifica(
                this,
                "Gaia è in ascolto",
                "Di' «Gaia ci sei?» e poi il comando. Il microfono è attivo solo finché questa modalità è abilitata."
        );
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(ID_NOTIFICA(), notifica, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(ID_NOTIFICA(), notifica);
        }
        preparaSintesi();
    }

    private int ID_NOTIFICA() {
        return ComandoVocaleHelper.ID_NOTIFICA;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String azione = intent == null ? null : intent.getAction();
        if (AZIONE_PAUSA.equals(azione)) {
            inPausa = true;
            handler.removeCallbacksAndMessages(null);
            if (riconoscimento != null) riconoscimento.cancel();
            if (sintesi != null) sintesi.stop();
            ComandoVocaleHelper.mostra(this, "Gaia in pausa", "Il microfono del comando manuale è in uso.");
        } else if (AZIONE_RIPRENDI.equals(azione)) {
            inPausa = false;
            erroriConsecutivi = 0;
            vaiInAttesaDiGaia(0);
        } else {
            inPausa = false;
            if (riconoscimento == null) vaiInAttesaDiGaia(0);
        }
        return START_NOT_STICKY;
    }

    private void preparaSintesi() {
        sintesi = new TextToSpeech(getApplicationContext(), stato -> {
            if (stato != TextToSpeech.SUCCESS || sintesi == null) return;
            int risultato = sintesi.setLanguage(Locale.ITALIAN);
            sintesiPronta = risultato != TextToSpeech.LANG_MISSING_DATA
                    && risultato != TextToSpeech.LANG_NOT_SUPPORTED;
            sintesi.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) {}
                @Override public void onDone(String utteranceId) {
                    handler.post(() -> dopoVoce(utteranceId));
                }
                @Override public void onError(String utteranceId) {
                    handler.post(() -> dopoVoce(utteranceId));
                }
            });
        });
    }

    private void dopoVoce(String utteranceId) {
        if (inPausa) return;
        if ("gaia-invito".equals(utteranceId)) vaiInAttesaDiComando(150);
        else if ("gaia-risposta".equals(utteranceId)) vaiInAttesaDiGaia(250);
    }

    private Intent intentRiconoscimento() {
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "it-IT")
                .putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, "it-IT")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
    }

    private void avviaAscolto() {
        if (inPausa || (fase != ATTESA_GAIA && fase != ATTESA_COMANDO)) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            ComandoVocaleHelper.mostra(
                    this,
                    "Gaia: riconoscimento non disponibile",
                    "Installa o attiva un servizio vocale Android, poi riapri Promemoria."
            );
            return;
        }
        try {
            if (riconoscimento == null) {
                riconoscimento = SpeechRecognizer.createSpeechRecognizer(this);
                riconoscimento.setRecognitionListener(this);
            }
            riconoscimento.startListening(intentRiconoscimento());
        } catch (RuntimeException eccezione) {
            programmaRipresa(1500);
        }
    }

    private void programmaRipresa(long ritardo) {
        handler.removeCallbacks(riparti);
        handler.postDelayed(riparti, ritardo);
    }

    private void vaiInAttesaDiGaia(long ritardo) {
        fase = ATTESA_GAIA;
        ComandoVocaleHelper.mostra(
                this,
                "Gaia è in ascolto",
                "Di' «Gaia ci sei?» e poi il comando. Per disattivarla apri Impostazioni."
        );
        handler.removeCallbacks(riparti);
        handler.postDelayed(riparti, ritardo);
    }

    private void vaiInAttesaDiComando(long ritardo) {
        fase = ATTESA_COMANDO;
        ComandoVocaleHelper.mostra(this, "Gaia ti ascolta", "Detta adesso il tuo comando.");
        handler.removeCallbacks(riparti);
        handler.postDelayed(riparti, ritardo);
    }

    private boolean contieneAttivazione(String frase) {
        String testo = frase.toLowerCase(Locale.ITALIAN)
                .replace('’', '\'')
                .replaceAll("[^a-zà-ù0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return testo.matches(".*\\bgaia\\s+ci\\s+sei\\b.*");
    }

    private void attivazioneRiconosciuta() {
        if (fase != ATTESA_GAIA || inPausa) return;
        fase = INVITO;
        erroriConsecutivi = 0;
        handler.removeCallbacks(riparti);
        if (riconoscimento != null) riconoscimento.cancel();
        ComandoVocaleHelper.mostra(this, "Sì, dimmi", "Gaia ha riconosciuto la frase di attivazione.");
        if (Impostazioni.voce(this) && sintesiPronta && sintesi != null) {
            parlaConVolume("Sì, dimmi.", "gaia-invito");
        } else {
            segnaleAcustico();
            vaiInAttesaDiComando(450);
        }
    }

    private void parlaConVolume(String testo, String id) {
        Bundle parametri = new Bundle();
        parametri.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, Impostazioni.voceVolume(this));
        sintesi.speak(testo, TextToSpeech.QUEUE_FLUSH, parametri, id);
    }

    private void segnaleAcustico() {
        try {
            ToneGenerator tono = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75);
            tono.startTone(ToneGenerator.TONE_PROP_ACK, 180);
            handler.postDelayed(tono::release, 350);
        } catch (RuntimeException ignored) {}
    }

    private void eseguiComando(String frase) {
        fase = RISPOSTA;
        erroriConsecutivi = 0;
        String risposta = ComandiVocali.esegui(getApplicationContext(), frase);
        ComandoVocaleHelper.mostra(this, "Comando eseguito", risposta);
        if (Impostazioni.voce(this) && sintesiPronta && sintesi != null) {
            parlaConVolume(risposta, "gaia-risposta");
        } else {
            vaiInAttesaDiGaia(1600);
        }
    }

    @Override public void onReadyForSpeech(Bundle params) {
        erroriConsecutivi = 0;
    }
    @Override public void onBeginningOfSpeech() {}
    @Override public void onRmsChanged(float rmsdB) {}
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onEndOfSpeech() {}

    @Override
    public void onError(int error) {
        if (inPausa || (fase != ATTESA_GAIA && fase != ATTESA_COMANDO)) return;
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            ComandoVocaleHelper.annulla(this);
            stopSelf();
            return;
        }
        if (fase == ATTESA_COMANDO
                && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
            fase = RISPOSTA;
            String risposta = "Non ho capito il comando. Quando vuoi riprovare, di' di nuovo: Gaia ci sei?";
            ComandoVocaleHelper.mostra(this, "Comando non riconosciuto", risposta);
            if (Impostazioni.voce(this) && sintesiPronta && sintesi != null) {
                parlaConVolume(risposta, "gaia-risposta");
            } else vaiInAttesaDiGaia(800);
            return;
        }
        erroriConsecutivi++;
        programmaRipresa(erroriConsecutivi == 1 ? 0 : 250);
    }

    @Override
    public void onResults(Bundle results) {
        ArrayList<String> testi = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String frase = testi == null || testi.isEmpty() ? "" : testi.get(0);
        if (fase == ATTESA_GAIA) {
            if (contieneAttivazione(frase)) attivazioneRiconosciuta();
            else vaiInAttesaDiGaia(0);
        } else if (fase == ATTESA_COMANDO) {
            if (frase.isEmpty()) vaiInAttesaDiGaia(0);
            else eseguiComando(frase);
        }
    }

    @Override
    public void onPartialResults(Bundle partialResults) {
        if (fase != ATTESA_GAIA) return;
        ArrayList<String> testi = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (testi != null) {
            for (String frase : testi) {
                if (contieneAttivazione(frase)) {
                    attivazioneRiconosciuta();
                    return;
                }
            }
        }
    }

    @Override public void onEvent(int eventType, Bundle params) {}
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        inPausa = true;
        handler.removeCallbacksAndMessages(null);
        if (riconoscimento != null) {
            riconoscimento.cancel();
            riconoscimento.destroy();
        }
        if (sintesi != null) {
            sintesi.stop();
            sintesi.shutdown();
        }
        ComandoVocaleHelper.annulla(this);
        super.onDestroy();
    }
}
