package it.paolo.promemoria;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Calcoli sugli appuntamenti dell'ufficio, senza nulla di specifico di Android. */
final class UfficioDati {
    static final String PREFISSO = "uff_";
    private static final long UN_ORA = 3600000L;
    private static final long TOLLERANZA = 5 * 60000L;

    private UfficioDati() {}

    static final class Voce {
        final String id, giorno, ora, titolo, assistito;
        final long inizio;
        Voce(String id, String giorno, String ora, String titolo, String assistito, long inizio) {
            this.id = id;
            this.giorno = giorno;
            this.ora = ora;
            this.titolo = titolo;
            this.assistito = assistito;
            this.inizio = inizio;
        }
        String descrizione() {
            if (assistito.isEmpty() || titolo.toLowerCase(Locale.ITALIAN).contains(assistito.toLowerCase(Locale.ITALIAN))) return titolo;
            return titolo + " – " + assistito;
        }
    }

    static String normalizzaCodice(String codice) {
        return codice == null ? "" : codice.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    private static byte[] impronta(String testo) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(testo.getBytes(StandardCharsets.UTF_8));
    }

    static String token(String codice) throws GeneralSecurityException {
        StringBuilder s = new StringBuilder();
        for (byte b : impronta("promemoria-lettura:" + normalizzaCodice(codice))) s.append(String.format(Locale.ROOT, "%02x", b & 255));
        return s.toString();
    }

    static String decifra(String codice, byte[] iv, byte[] dati) throws GeneralSecurityException {
        Cipher cifra = Cipher.getInstance("AES/GCM/NoPadding");
        cifra.init(Cipher.DECRYPT_MODE,
                new SecretKeySpec(impronta("promemoria-chiave:" + normalizzaCodice(codice)), "AES"),
                new GCMParameterSpec(128, iv));
        return new String(cifra.doFinal(dati), StandardCharsets.UTF_8);
    }

    static List<Voce> leggi(String json) throws JSONException {
        List<Voce> risultato = new ArrayList<>();
        JSONArray elenco = new JSONObject(json).getJSONArray("voci");
        SimpleDateFormat formato = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ITALY);
        formato.setLenient(false);
        for (int i = 0; i < elenco.length(); i++) {
            JSONObject v = elenco.getJSONObject(i);
            try {
                long inizio = formato.parse(v.getString("d") + " " + v.getString("o")).getTime();
                risultato.add(new Voce(v.getString("id"), v.getString("d"), v.getString("o"),
                        v.optString("t", "Appuntamento"), v.optString("a", ""), inizio));
            } catch (ParseException ignored) {
                // Una voce con data non valida non deve bloccare le altre.
            }
        }
        return risultato;
    }

    /** Chiave che identifica un avviso già dato: cambia se l'appuntamento viene spostato. */
    static String chiaveAvviso(Voce v, char tipo) {
        return v.id + "|" + v.giorno + "|" + v.ora + "|" + tipo;
    }

    static long serataPrima(Voce v) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(v.inizio);
        c.add(Calendar.DAY_OF_MONTH, -1);
        c.set(Calendar.HOUR_OF_DAY, 18);
        c.set(Calendar.MINUTE, 0);
        return c.getTimeInMillis();
    }

    /** Sveglie da tenere programmate: identificativo → orario. */
    static Map<String, Long> sveglie(List<Voce> voci, long adesso, Set<String> avvisati) {
        Map<String, Long> risultato = new LinkedHashMap<>();
        for (Voce v : voci) {
            if (v.inizio <= adesso) continue;
            long sera = serataPrima(v);
            if (sera > adesso - TOLLERANZA && !avvisati.contains(chiaveAvviso(v, 'g'))) {
                risultato.put(PREFISSO + "g_" + v.id, sera);
            }
            if (!avvisati.contains(chiaveAvviso(v, 'o'))) {
                risultato.put(PREFISSO + "o_" + v.id, v.inizio - UN_ORA);
            }
        }
        return risultato;
    }

    static String oraBreve(String ora) {
        String breve = ora.startsWith("0") ? ora.substring(1) : ora;
        return breve.endsWith(":00") ? breve.substring(0, breve.length() - 3) : breve;
    }

    private static boolean stessoGiorno(long a, long b) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        return f.format(a).equals(f.format(b));
    }

    private static long domani(long adesso) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(adesso);
        c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    /** Testo della notifica: mai nomi né motivi. */
    static String testoAvviso(Voce v, long adesso) {
        String quando = stessoGiorno(v.inizio, domani(adesso)) ? "Domani appuntamento" : "Appuntamento";
        return quando + " alle " + oraBreve(v.ora);
    }

    private static String elenco(List<Voce> voci, long giorno, long adesso, boolean riservato) {
        StringBuilder s = new StringBuilder();
        int trovate = 0;
        for (Voce v : voci) {
            if (v.inizio <= adesso || !stessoGiorno(v.inizio, giorno)) continue;
            trovate++;
            if (trovate > 5) continue;
            if (s.length() > 0) s.append("; ");
            s.append("alle ").append(oraBreve(v.ora));
            if (!riservato) s.append(", ").append(v.descrizione());
        }
        if (trovate > 5) s.append("; e altri ").append(trovate - 5);
        return s.toString();
    }

    /** Frase per Gaia: oggi e domani, altrimenti il primo appuntamento successivo. Vuota se non c'è nulla. */
    static String riepilogo(List<Voce> voci, long adesso, boolean riservato) {
        StringBuilder s = new StringBuilder();
        String oggi = elenco(voci, adesso, adesso, riservato);
        String dopo = elenco(voci, domani(adesso), adesso, riservato);
        if (!oggi.isEmpty()) s.append("In ufficio oggi: ").append(oggi).append(". ");
        if (!dopo.isEmpty()) s.append("In ufficio domani: ").append(dopo).append(". ");
        if (s.length() == 0) {
            for (Voce v : voci) {
                if (v.inizio <= adesso) continue;
                s.append("Il prossimo appuntamento in ufficio è ")
                        .append(new SimpleDateFormat("EEEE d MMMM", Locale.ITALIAN).format(v.inizio))
                        .append(" alle ").append(oraBreve(v.ora));
                if (!riservato) s.append(", ").append(v.descrizione());
                s.append(". ");
                break;
            }
        }
        if (s.length() > 0 && riservato) s.append("Sblocca il telefono per sapere di cosa si tratta.");
        return s.toString().trim();
    }
}
