package it.paolo.promemoria;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Copia delle attività da fare, disponibile anche senza aprire la WebView. */
final class PromemoriaStore {
    private static final String PREFERENZE = "promemoria_android";
    private static final String ELENCO = "elenco";

    private PromemoriaStore() {}

    private static SharedPreferences preferenze(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFERENZE, Context.MODE_PRIVATE);
    }

    private static JSONArray leggi(Context context) {
        try {
            return new JSONArray(preferenze(context).getString(ELENCO, "[]"));
        } catch (JSONException eccezione) {
            return new JSONArray();
        }
    }

    private static void scrivi(Context context, JSONArray elenco) {
        preferenze(context).edit().putString(ELENCO, elenco.toString()).apply();
    }

    private static boolean contieneId(JSONArray elenco, String id) {
        for (int i = 0; i < elenco.length(); i++) {
            JSONObject oggetto = elenco.optJSONObject(i);
            if (oggetto != null && id.equals(oggetto.optString("id"))) return true;
        }
        return false;
    }

    private static JSONArray senzaId(JSONArray origine, String id) {
        JSONArray risultato = new JSONArray();
        for (int i = 0; i < origine.length(); i++) {
            JSONObject oggetto = origine.optJSONObject(i);
            if (oggetto != null && !id.equals(oggetto.optString("id"))) risultato.put(oggetto);
        }
        return risultato;
    }

    static synchronized JSONArray attive(Context context) {
        return leggi(context);
    }

    static synchronized JSONObject trova(Context context, String id) {
        JSONArray elenco = leggi(context);
        for (int i = 0; i < elenco.length(); i++) {
            JSONObject oggetto = elenco.optJSONObject(i);
            if (oggetto != null && id.equals(oggetto.optString("id"))) return oggetto;
        }
        return null;
    }

    static synchronized void programma(Context context, String id, String testo, long quando) {
        JSONArray elenco = senzaId(leggi(context), id);
        JSONObject oggetto = new JSONObject();
        try {
            oggetto.put("id", id);
            oggetto.put("testo", testo);
            oggetto.put("quando", quando);
            elenco.put(oggetto);
        } catch (JSONException eccezione) {
            return;
        }
        scrivi(context, elenco);
        if (quando > 0) {
            AlarmScheduler.programma(context, id, quando, false);
        } else {
            AlarmScheduler.cancella(context, id);
            NotificationHelper.annulla(context, id);
        }
    }

    static synchronized void cancella(Context context, String id) {
        scrivi(context, senzaId(leggi(context), id));
        AlarmScheduler.cancella(context, id);
        NotificationHelper.annulla(context, id);
    }

    /** Allinea la copia Android alle attività presenti nell'interfaccia. */
    static synchronized void sincronizza(Context context, String json) {
        JSONArray precedente = leggi(context);
        JSONArray aggiornato = new JSONArray();
        try {
            JSONArray attivita = new JSONArray(json);
            for (int i = 0; i < attivita.length(); i++) {
                JSONObject item = attivita.optJSONObject(i);
                if (item == null || item.optBoolean("fatta", false)) continue;

                Object valoreId = item.opt("id");
                if (valoreId == null) continue;
                String id = String.valueOf(valoreId);
                String testo = item.optString("testo", "Promemoria");
                String iso = item.isNull("promemoria") ? "" : item.optString("promemoria", "");
                long quando = millisDaDataLocale(iso);

                JSONObject copia = new JSONObject();
                copia.put("id", id);
                copia.put("testo", testo);
                copia.put("quando", quando);
                aggiornato.put(copia);
                if (quando > 0) {
                    AlarmScheduler.programma(context, id, quando, false);
                } else {
                    AlarmScheduler.cancella(context, id);
                    NotificationHelper.annulla(context, id);
                }
            }
        } catch (JSONException eccezione) {
            return;
        }

        for (int i = 0; i < precedente.length(); i++) {
            JSONObject vecchio = precedente.optJSONObject(i);
            if (vecchio == null) continue;
            String id = vecchio.optString("id");
            if (!contieneId(aggiornato, id)) {
                AlarmScheduler.cancella(context, id);
                NotificationHelper.annulla(context, id);
            }
        }
        scrivi(context, aggiornato);
    }

    static synchronized void ripianifica(Context context) {
        JSONArray elenco = leggi(context);
        for (int i = 0; i < elenco.length(); i++) {
            JSONObject oggetto = elenco.optJSONObject(i);
            if (oggetto == null) continue;
            long quando = oggetto.optLong("quando");
            if (quando <= 0) continue;
            AlarmScheduler.programma(context, oggetto.optString("id"), quando, false);
        }
    }

    private static long millisDaDataLocale(String iso) {
        if (iso == null || iso.isEmpty()) return 0;
        SimpleDateFormat formato = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ITALY);
        formato.setLenient(false);
        try {
            Date data = formato.parse(iso);
            return data == null ? 0 : data.getTime();
        } catch (ParseException eccezione) {
            return 0;
        }
    }
}
