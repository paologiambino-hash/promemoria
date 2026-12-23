package it.paolo.promemoria;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/** Preferenze condivise tra l'interfaccia WebView e gli avvisi Android. */
final class Impostazioni {
    private static final String PREFERENZE = "promemoria_impostazioni";
    private static final String NOME = "nome";
    private static final String RIPETIZIONE = "ripetizione";
    private static final String SUONO = "suono";
    private static final String VIBRAZIONE = "vibrazione";
    private static final String VOCE = "voce";
    private static final String VOLUME_VOCE = "volumeVoce";
    private static final String COMANDI_BLOCCO = "comandiBlocco";

    private Impostazioni() {}

    private static SharedPreferences preferenze(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFERENZE, Context.MODE_PRIVATE);
    }

    static synchronized void aggiorna(Context context, String json) {
        try {
            JSONObject valori = new JSONObject(json);
            String nome = valori.optString(NOME, "Paolo").trim();
            if (nome.isEmpty()) nome = "Paolo";
            if (nome.length() > 30) nome = nome.substring(0, 30);

            int ripetizione = valori.optInt(RIPETIZIONE, 1);
            if (ripetizione != 1 && ripetizione != 5
                    && ripetizione != 10 && ripetizione != 15) {
                ripetizione = 1;
            }

            int volumeVoce = valori.optInt(VOLUME_VOCE, 100);
            if (volumeVoce < 0) volumeVoce = 0;
            if (volumeVoce > 100) volumeVoce = 100;

            preferenze(context).edit()
                    .putString(NOME, nome)
                    .putInt(RIPETIZIONE, ripetizione)
                    .putBoolean(SUONO, valori.optBoolean(SUONO, true))
                    .putBoolean(VIBRAZIONE, valori.optBoolean(VIBRAZIONE, true))
                    .putBoolean(VOCE, valori.optBoolean(VOCE, true))
                    .putInt(VOLUME_VOCE, volumeVoce)
                    .putBoolean(COMANDI_BLOCCO, valori.optBoolean(COMANDI_BLOCCO, false))
                    .apply();
        } catch (JSONException ignored) {
            // Un valore non valido non deve impedire l'apertura dell'app.
        }
    }

    static String nome(Context context) {
        return preferenze(context).getString(NOME, "Paolo");
    }

    static int ripetizioneMinuti(Context context) {
        return preferenze(context).getInt(RIPETIZIONE, 1);
    }

    static boolean suono(Context context) {
        return preferenze(context).getBoolean(SUONO, true);
    }

    static boolean vibrazione(Context context) {
        return preferenze(context).getBoolean(VIBRAZIONE, true);
    }

    static boolean voce(Context context) {
        return preferenze(context).getBoolean(VOCE, true);
    }

    static float voceVolume(Context context) {
        int valore = preferenze(context).getInt(VOLUME_VOCE, 100);
        if (valore < 0) valore = 0;
        if (valore > 100) valore = 100;
        return valore / 100f;
    }

    static boolean comandiBlocco(Context context) {
        return preferenze(context).getBoolean(COMANDI_BLOCCO, false);
    }
}
