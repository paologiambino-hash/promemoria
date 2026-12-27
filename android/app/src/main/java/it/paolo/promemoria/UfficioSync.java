package it.paolo.promemoria;

import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Scarica dal servizio dell'ufficio gli appuntamenti cifrati e programma gli avvisi. */
final class UfficioSync {
    static final String AZIONE_CONTROLLO = "it.paolo.promemoria.UFFICIO";
    private static final String INDIRIZZO = "https://gestionale-app.paolo-giambino.workers.dev/tel/agenda";
    private static final String PREFERENZE = "promemoria_ufficio";
    private static final Object RETE = new Object();
    private static String ultimoParlato = "";
    private static String ultimoRiservato = "";

    private UfficioSync() {}

    private static SharedPreferences preferenze(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENZE, Context.MODE_PRIVATE);
    }

    static boolean collegato(Context context) {
        return !preferenze(context).getString("codice", "").isEmpty();
    }

    private static List<UfficioDati.Voce> voci(Context context) {
        try {
            return UfficioDati.leggi(preferenze(context).getString("elenco", "{\"voci\":[]}"));
        } catch (JSONException eccezione) {
            return new ArrayList<>();
        }
    }

    /** Collega il telefono. Restituisce una stringa vuota se è andato bene, altrimenti il motivo. */
    static String collega(Context context, String codice) {
        String pulito = UfficioDati.normalizzaCodice(codice);
        if (pulito.length() != 20) return "Il codice è di 20 caratteri: controlla di averlo scritto tutto.";
        synchronized (RETE) {
            return scarica(context, pulito, true);
        }
    }

    static void sincronizza(Context context) {
        synchronized (RETE) {
            String codice = preferenze(context).getString("codice", "");
            if (codice.isEmpty()) return;
            scarica(context, codice, false);
            programmaControllo(context);
        }
    }

    private static String scarica(Context context, String codice, boolean primaVolta) {
        HttpURLConnection rete = null;
        String errore;
        try {
            rete = (HttpURLConnection) new URL(INDIRIZZO).openConnection();
            rete.setConnectTimeout(6000);
            rete.setReadTimeout(6000);
            rete.setUseCaches(false);
            rete.setRequestProperty("Authorization", "Bearer " + UfficioDati.token(codice));
            int stato = rete.getResponseCode();
            String corpo = testo(stato < 400 ? rete.getInputStream() : rete.getErrorStream());
            if (stato == 200) {
                JSONObject r = new JSONObject(corpo);
                String elenco = UfficioDati.decifra(codice,
                        Base64.decode(r.getString("iv"), Base64.DEFAULT),
                        Base64.decode(r.getString("dati"), Base64.DEFAULT));
                UfficioDati.leggi(elenco); // controlla che l'elenco sia leggibile prima di salvarlo
                synchronized (UfficioSync.class) {
                    if (!primaVolta && !codice.equals(preferenze(context).getString("codice", ""))) return "";
                    preferenze(context).edit()
                        .putString("codice", codice)
                        .putString("elenco", elenco)
                        .putLong("aggiornato", r.optLong("aggiornato"))
                        .putString("errore", "")
                        .apply();
                    pianifica(context);
                }
                if (primaVolta) programmaControllo(context);
                return "";
            }
            if (stato == 404 && corpo.contains("Nessun elenco")) {
                if (primaVolta) return "Codice non riconosciuto. Controllalo e, nel gestionale, premi «Invia adesso».";
                if (!codice.equals(preferenze(context).getString("codice", ""))) return "";
                preferenze(context).edit().putString("elenco", "{\"voci\":[]}").apply();
                pianifica(context);
                errore = "Il gestionale non sta più inviando: collegamento da rifare.";
            } else {
                errore = "Il servizio ha risposto con errore " + stato + ".";
            }
        } catch (IOException eccezione) {
            errore = "Servizio non raggiungibile: controlla internet.";
        } catch (JSONException | GeneralSecurityException | IllegalArgumentException eccezione) {
            errore = "Risposta del servizio non leggibile.";
        } finally {
            if (rete != null) rete.disconnect();
        }
        if (!primaVolta) preferenze(context).edit().putString("errore", errore).apply();
        return errore;
    }

    private static String testo(InputStream flusso) throws IOException {
        if (flusso == null) return "";
        try (InputStream ingresso = flusso) {
            ByteArrayOutputStream uscita = new ByteArrayOutputStream();
            byte[] blocco = new byte[8192];
            int letti;
            while ((letti = ingresso.read(blocco)) > 0) {
                uscita.write(blocco, 0, letti);
                if (uscita.size() > 2_000_000) throw new IOException("risposta troppo grande");
            }
            return new String(uscita.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static synchronized void scollega(Context context) {
        preferenze(context).edit().putString("codice", "").putString("elenco", "{\"voci\":[]}")
                .putString("errore", "").apply();
        pianifica(context);
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        PendingIntent controllo = intentControllo(context);
        if (manager != null) manager.cancel(controllo);
        preferenze(context).edit().clear().apply();
    }

    /** Allinea le sveglie all'elenco salvato. */
    static synchronized void pianifica(Context context) {
        SharedPreferences p = preferenze(context);
        Set<String> avvisati = new HashSet<>(p.getStringSet("avvisati", Collections.<String>emptySet()));
        Set<String> precedenti = new HashSet<>(p.getStringSet("sveglie", Collections.<String>emptySet()));
        Map<String, Long> nuove = UfficioDati.sveglie(voci(context), System.currentTimeMillis(), avvisati);
        for (String id : precedenti) {
            if (!nuove.containsKey(id)) AlarmScheduler.cancella(context, id);
        }
        for (Map.Entry<String, Long> s : nuove.entrySet()) {
            AlarmScheduler.programma(context, s.getKey(), s.getValue(), false);
        }
        p.edit().putStringSet("sveglie", new HashSet<>(nuove.keySet())).apply();
    }

    /** È arrivata l'ora di un avviso. */
    static synchronized void suona(Context context, String idSveglia) {
        if (idSveglia.length() < 7) return;
        char tipo = idSveglia.charAt(4);
        String id = idSveglia.substring(6);
        long adesso = System.currentTimeMillis();
        for (UfficioDati.Voce v : voci(context)) {
            if (!v.id.equals(id)) continue;
            if (v.inizio <= adesso) return;
            SharedPreferences p = preferenze(context);
            Set<String> avvisati = new HashSet<>(p.getStringSet("avvisati", Collections.<String>emptySet()));
            if (!avvisati.add(UfficioDati.chiaveAvviso(v, tipo))) return;
            if (avvisati.size() > 1000) avvisati.clear();
            p.edit().putStringSet("avvisati", avvisati).apply();
            NotificationHelper.mostra(context, idSveglia, UfficioDati.testoAvviso(v, adesso), false, 0L);
            return;
        }
    }

    private static PendingIntent intentControllo(Context context) {
        return PendingIntent.getBroadcast(context, 8810,
                new Intent(context, PromemoriaReceiver.class).setAction(AZIONE_CONTROLLO),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Ricontrolla circa ogni ora, anche ad app chiusa. */
    static void programmaControllo(Context context) {
        if (!collegato(context)) return;
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager != null) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + 3600000L, intentControllo(context));
        }
    }

    /** Frase per Gaia; a telefono bloccato contiene solo gli orari. */
    static synchronized String riepilogoVocale(Context context) {
        KeyguardManager blocco = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        boolean bloccato = blocco == null || blocco.isKeyguardLocked();
        List<UfficioDati.Voce> voci = voci(context);
        long adesso = System.currentTimeMillis();
        ultimoRiservato = UfficioDati.riepilogo(voci, adesso, true);
        ultimoParlato = bloccato ? ultimoRiservato : UfficioDati.riepilogo(voci, adesso, false);
        return ultimoParlato;
    }

    /** Testo da lasciare in una notifica: senza nomi né motivi. */
    static synchronized String perNotifica(String risposta) {
        return ultimoParlato.isEmpty() ? risposta : risposta.replace(ultimoParlato, ultimoRiservato);
    }

    /** Dati per la schermata dell'app. */
    static String stato(Context context) {
        SharedPreferences p = preferenze(context);
        JSONObject r = new JSONObject();
        try {
            r.put("collegato", collegato(context));
            r.put("aggiornato", p.getLong("aggiornato", 0));
            r.put("errore", p.getString("errore", ""));
            JSONArray elenco = new JSONArray();
            long adesso = System.currentTimeMillis();
            for (UfficioDati.Voce v : voci(context)) {
                if (v.inizio <= adesso - 3600000L) continue;
                elenco.put(new JSONObject().put("quando", v.inizio).put("testo", v.descrizione()));
            }
            r.put("voci", elenco);
        } catch (JSONException ignored) {
            return "{}";
        }
        return r.toString();
    }
}
