package it.paolo.promemoria;

import android.Manifest;
import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Servizio facoltativo, avviato mentre l'app è visibile, per riconoscere “Gaia ci sei?”.
 * Su Android 13+ il microfono viene aperto in continuo dall'app e passato al riconoscimento,
 * così l'indicatore resta stabile e non viene riaperto a ogni frase.
 */
public class GaiaService extends Service implements RecognitionListener {
    private static final String AZIONE_PAUSA = "it.paolo.promemoria.GAIA_PAUSA";
    private static final String AZIONE_RIPRENDI = "it.paolo.promemoria.GAIA_RIPRENDI";
    private static final int ATTESA_GAIA = 0;
    private static final int INVITO = 1;
    private static final int ATTESA_COMANDO = 2;
    private static final int RISPOSTA = 3;
    private static final int CAMPIONI_AL_SECONDO = 16000;
    // Quanto aspettare dopo che Gaia ha finito di parlare prima di tornare ad ascoltare,
    // così la sua stessa voce (eco compresa) non viene scambiata per il comando dell'utente.
    private static final long RITARDO_DOPO_PARLATO = 2000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer riconoscimento;
    private TextToSpeech sintesi;
    private boolean sintesiPronta;
    private boolean inPausa;
    private int fase = ATTESA_GAIA;
    private int erroriConsecutivi;

    private boolean usaFlussoAudio;
    private AudioRecord microfono;
    private ParcelFileDescriptor lettoreAudio;
    private OutputStream scrittoreAudio;
    private Thread threadAudio;
    private volatile boolean audioAttivo;
    // Vero mentre Gaia sta parlando e per i RITARDO_DOPO_PARLATO ms successivi:
    // in questo periodo il microfono in flusso continuo viene azzerato (vedi leggiAudio).
    private volatile boolean silenziatoPerParlato;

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
            fermaFlussoAudio();
            handler.removeCallbacksAndMessages(null);
            if (riconoscimento != null) riconoscimento.cancel();
            if (sintesi != null) sintesi.stop();
            ComandoVocaleHelper.mostra(this, "Gaia in pausa", "Il microfono del comando manuale è in uso.");
        } else if (AZIONE_RIPRENDI.equals(azione)) {
            inPausa = false;
            erroriConsecutivi = 0;
            avviaAscolto();
        } else {
            inPausa = false;
            if (riconoscimento == null) avviaAscolto();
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
        // Il microfono resta silenziato ancora per RITARDO_DOPO_PARLATO ms dopo la fine del parlato,
        // per lasciare che l'eco si esaurisca prima di riascoltare.
        handler.postDelayed(() -> silenziatoPerParlato = false, RITARDO_DOPO_PARLATO);
        if (inPausa) return;
        if ("gaia-invito".equals(utteranceId)) vaiInAttesaDiComando(RITARDO_DOPO_PARLATO);
        else if ("gaia-risposta".equals(utteranceId)) vaiInAttesaDiGaia(RITARDO_DOPO_PARLATO);
    }

    private Intent intentRiconoscimento() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "it-IT")
                .putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, "it-IT")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);

        if (usaFlussoAudio && lettoreAudio != null) {
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, lettoreAudio)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, CAMPIONI_AL_SECONDO)
                    .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE);
        }
        return intent;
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
        if (usaFlussoAudio && audioAttivo && riconoscimento != null) return;

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !audioAttivo) {
                usaFlussoAudio = apriFlussoAudio();
            }
            if (riconoscimento == null) {
                riconoscimento = SpeechRecognizer.createSpeechRecognizer(this);
                riconoscimento.setRecognitionListener(this);
            }
            riconoscimento.startListening(intentRiconoscimento());
        } catch (RuntimeException eccezione) {
            usaFlussoAudio = false;
            fermaFlussoAudio();
            programmaRipresa(1500);
        }
    }

    private boolean apriFlussoAudio() {
        try {
            int minimo = AudioRecord.getMinBufferSize(
                    CAMPIONI_AL_SECONDO,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
            );
            int buffer = Math.max(minimo, 4096);

            microfono = new AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(CAMPIONI_AL_SECONDO)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build())
                    .setBufferSizeInBytes(buffer)
                    .build();

            if (microfono == null || microfono.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("Microfono non pronto");
            }

            ParcelFileDescriptor[] tubi = ParcelFileDescriptor.createPipe();
            lettoreAudio = tubi[0];
            scrittoreAudio = new ParcelFileDescriptor.AutoCloseOutputStream(tubi[1]);
            microfono.startRecording();
            audioAttivo = true;
            threadAudio = new Thread(this::leggiAudio, "Gaia microfono");
            threadAudio.start();
            return true;
        } catch (IOException | IllegalStateException | UnsupportedOperationException
                | SecurityException eccezione) {
            fermaFlussoAudio();
            return false;
        }
    }

    private void leggiAudio() {
        byte[] blocco = new byte[2048];
        while (audioAttivo && microfono != null && scrittoreAudio != null) {
            try {
                int letti = microfono.read(blocco, 0, blocco.length);
                if (letti <= 0) break;
                // Mentre Gaia parla (e per un breve periodo dopo) si azzera l'audio invece di
                // inviarlo al riconoscimento, così non registra la propria voce.
                if (silenziatoPerParlato) java.util.Arrays.fill(blocco, 0, letti, (byte) 0);
                scrittoreAudio.write(blocco, 0, letti);
            } catch (IOException | IllegalStateException eccezione) {
                break;
            }
        }
    }

    private void fermaFlussoAudio() {
        audioAttivo = false;
        try {
            if (threadAudio != null) threadAudio.join(500);
        } catch (InterruptedException ignored) {}
        try {
            if (scrittoreAudio != null) scrittoreAudio.close();
        } catch (IOException ignored) {}
        try {
            if (microfono != null) microfono.stop();
        } catch (IllegalStateException ignored) {}
        try {
            if (microfono != null) microfono.release();
        } catch (RuntimeException ignored) {}
        try {
            if (lettoreAudio != null) lettoreAudio.close();
        } catch (IOException ignored) {}
        microfono = null;
        lettoreAudio = null;
        scrittoreAudio = null;
        threadAudio = null;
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
        if (!usaFlussoAudio) {
            handler.removeCallbacks(riparti);
            handler.postDelayed(riparti, ritardo);
        }
    }

    private void vaiInAttesaDiComando(long ritardo) {
        fase = ATTESA_COMANDO;
        ComandoVocaleHelper.mostra(this, "Gaia ti ascolta", "Detta adesso il tuo comando.");
        if (!usaFlussoAudio) {
            handler.removeCallbacks(riparti);
            handler.postDelayed(riparti, ritardo);
        }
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
        if (!usaFlussoAudio) {
            handler.removeCallbacks(riparti);
            if (riconoscimento != null) riconoscimento.cancel();
        }
        ComandoVocaleHelper.mostra(this, "Sì, dimmi", "Gaia ha riconosciuto la frase di attivazione.");
        if (Impostazioni.voce(this) && sintesiPronta && sintesi != null) {
            parlaConVolume("Sì, dimmi.", "gaia-invito");
        } else {
            segnaleAcustico();
            vaiInAttesaDiComando(450);
        }
    }

    private void parlaConVolume(String testo, String id) {
        silenziatoPerParlato = true;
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
        ComandoVocaleHelper.mostra(this, "Comando eseguito", UfficioSync.perNotifica(risposta));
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
        if (inPausa) return;
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            ComandoVocaleHelper.annulla(this);
            stopSelf();
            return;
        }
        if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
            programmaRipresa(1000);
            return;
        }
        programmaRipresa(usaFlussoAudio ? 500 : 250);
    }

    @Override
    public void onResults(Bundle results) {
        gestisciRisultati(results, true);
    }

    @Override
    public void onPartialResults(Bundle partialResults) {
        gestisciRisultati(partialResults, false);
    }

    @Override
    public void onSegmentResults(Bundle segmentResults) {
        gestisciRisultati(segmentResults, true);
    }

    @Override
    public void onEndOfSegmentedSession() {
        if (!inPausa && audioAttivo) programmaRipresa(500);
    }

    private void gestisciRisultati(Bundle risultati, boolean finale) {
        if (risultati == null) return;
        ArrayList<String> testi = risultati.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (testi == null || testi.isEmpty()) return;
        String frase = testi.get(0);

        if (fase == ATTESA_GAIA) {
            if (contieneAttivazione(frase)) {
                attivazioneRiconosciuta();
                return;
            }
            if (!finale || usaFlussoAudio) return;
            vaiInAttesaDiGaia(0);
        } else if (fase == ATTESA_COMANDO && finale) {
            if (frase.trim().isEmpty()) {
                vaiInAttesaDiGaia(0);
                return;
            }
            eseguiComando(frase);
        }
    }

    @Override public void onEvent(int eventType, Bundle params) {}
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        inPausa = true;
        fermaFlussoAudio();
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
