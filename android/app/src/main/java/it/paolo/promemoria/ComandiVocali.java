package it.paolo.promemoria;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Esegue gli stessi comandi sia dall'app sia dalla schermata di blocco. */
final class ComandiVocali {
    private static final String PREFERENZE = "promemoria_comandi";
    private static final String OPERAZIONI = "operazioni";
    private static final String AIUTO = "Puoi dire: cosa devo fare; ho fatto, seguito dal nome dell'attività; elimina, seguito dal nome; oppure aggiungi o ricordami una cosa da fare.";
    private static final Map<String, Integer> NUMERI = new HashMap<>();

    static {
        String[] parole = {"zero", "uno", "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove", "dieci",
                "undici", "dodici", "tredici", "quattordici", "quindici", "sedici", "diciassette", "diciotto",
                "diciannove", "venti", "ventuno", "ventidue", "ventitre", "ventiquattro"};
        for (int i = 0; i < parole.length; i++) NUMERI.put(parole[i], i);
        NUMERI.put("un", 1);
        NUMERI.put("una", 1);
        NUMERI.put("trenta", 30);
        NUMERI.put("quaranta", 40);
        NUMERI.put("cinquanta", 50);
        NUMERI.put("sessanta", 60);
    }

    private ComandiVocali() {}

    private static SharedPreferences preferenze(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENZE, Context.MODE_PRIVATE);
    }

    static synchronized String prelevaOperazioni(Context context) {
        String risultato = preferenze(context).getString(OPERAZIONI, "[]");
        preferenze(context).edit().remove(OPERAZIONI).commit();
        return risultato;
    }

    private static void accoda(Context context, JSONObject operazione) {
        try {
            JSONArray elenco = new JSONArray(preferenze(context).getString(OPERAZIONI, "[]"));
            elenco.put(operazione);
            preferenze(context).edit().putString(OPERAZIONI, elenco.toString()).apply();
        } catch (JSONException ignored) {}
    }

    static synchronized String esegui(Context context, String frase) {
        String originale = frase == null ? "" : frase.trim();
        if (originale.isEmpty()) return "Non ho sentito nulla. Tocca Riprova e detta un comando.";
        String normale = normalizza(originale, true);

        if (normale.equals("aiuto") || normale.equals("comandi") || normale.contains("cosa puoi fare")) {
            return AIUTO;
        }
        if (normale.equals("annulla") || normale.equals("esci") || normale.equals("chiudi")) {
            return "Va bene, chiudo il comando vocale.";
        }
        if (normale.contains("cosa devo fare") || normale.contains("che cosa devo fare")
                || normale.startsWith("leggi") || normale.startsWith("elenca")
                || normale.contains("quali promemoria") || normale.contains("quali attivita")) {
            return elenco(context);
        }
        if (iniziaCon(normale, "ho fatto", "completa", "completato", "segna come fatto",
                "segna come fatta", "fatto")) {
            String bersaglio = dopoPrefisso(originale,
                    "ho fatto|completa|completato|segna come fatto|segna come fatta|fatto");
            return completa(context, bersaglio);
        }
        if (iniziaCon(normale, "elimina", "cancella", "rimuovi")) {
            String bersaglio = dopoPrefisso(originale, "elimina|cancella|rimuovi");
            return elimina(context, bersaglio);
        }
        return aggiungi(context, originale);
    }

    private static boolean iniziaCon(String testo, String... prefissi) {
        for (String prefisso : prefissi) {
            if (testo.equals(prefisso) || testo.startsWith(prefisso + " ")) return true;
        }
        return false;
    }

    private static String dopoPrefisso(String originale, String prefissi) {
        Pattern pattern = Pattern.compile(
                "^\\s*(?:" + prefissi + ")(?:\\s+(?:il promemoria|l'attivita|l'attività|la cosa))?\\s*",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
        return pattern.matcher(originale).replaceFirst("").trim();
    }

    private static String elenco(Context context) {
        JSONArray attive = PromemoriaStore.attive(context);
        String ufficio = UfficioSync.riepilogoVocale(context);
        if (attive.length() == 0) return ufficio.isEmpty() ? "Non hai nulla da fare. Goditi il tuo tempo!" : ufficio;
        StringBuilder risposta = new StringBuilder();
        risposta.append(attive.length() == 1 ? "Hai una cosa da fare: " : "Hai ")
                .append(attive.length() == 1 ? "" : attive.length() + " cose da fare: ");
        int massimo = Math.min(attive.length(), 5);
        for (int i = 0; i < massimo; i++) {
            JSONObject item = attive.optJSONObject(i);
            if (item == null) continue;
            if (i > 0) risposta.append("; ");
            risposta.append(item.optString("testo", "Promemoria"));
        }
        if (attive.length() > massimo) risposta.append("; e altre ").append(attive.length() - massimo).append(".");
        else risposta.append(".");
        if (!ufficio.isEmpty()) risposta.append(" ").append(ufficio);
        return risposta.toString();
    }

    private static JSONObject trovaAttivita(Context context, String bersaglio) {
        String ricerca = normalizza(pulisciBersaglio(bersaglio), true);
        if (ricerca.isEmpty()) return null;
        JSONArray attive = PromemoriaStore.attive(context);
        JSONObject parziale = null;
        for (int i = 0; i < attive.length(); i++) {
            JSONObject item = attive.optJSONObject(i);
            if (item == null) continue;
            String testo = normalizza(item.optString("testo"), true);
            if (testo.equals(ricerca)) return item;
            if (parziale == null && (testo.contains(ricerca) || ricerca.contains(testo))) parziale = item;
        }
        return parziale;
    }

    private static String pulisciBersaglio(String testo) {
        if (testo == null) return "";
        return testo.trim()
                .replaceFirst("(?iu)^(?:di|del|della|dei|delle|che|a|da|per)\\s+", "")
                .replaceAll("[.,;!?]+$", "")
                .trim();
    }

    private static String completa(Context context, String bersaglio) {
        if (pulisciBersaglio(bersaglio).isEmpty()) return "Dimmi quale attività hai completato.";
        JSONObject item = trovaAttivita(context, bersaglio);
        if (item == null) return "Non trovo questa attività tra le cose da fare: " + bersaglio + ".";
        String id = item.optString("id");
        String testo = item.optString("testo", "Promemoria");
        PromemoriaStore.cancella(context, id);
        try {
            JSONObject operazione = new JSONObject();
            operazione.put("tipo", "completa");
            operazione.put("id", id);
            operazione.put("completataIl", dataLocale(new Date()));
            accoda(context, operazione);
        } catch (JSONException ignored) {}
        return "Perfetto! Ho segnato come fatta: " + testo + ".";
    }

    private static String elimina(Context context, String bersaglio) {
        if (pulisciBersaglio(bersaglio).isEmpty()) return "Dimmi quale attività devo eliminare.";
        JSONObject item = trovaAttivita(context, bersaglio);
        if (item == null) return "Non trovo questa attività tra le cose da fare: " + bersaglio + ".";
        String id = item.optString("id");
        String testo = item.optString("testo", "Promemoria");
        PromemoriaStore.cancella(context, id);
        try {
            JSONObject operazione = new JSONObject();
            operazione.put("tipo", "elimina");
            operazione.put("id", id);
            accoda(context, operazione);
        } catch (JSONException ignored) {}
        return "Ho eliminato: " + testo + ".";
    }

    private static String aggiungi(Context context, String originale) {
        String contenuto = originale.replaceFirst(
                "(?iu)^\\s*(aggiungi|aggiungimi|ricordami|ricordamelo|ricordati|promemoria)\\s*[,:]?\\s*",
                ""
        );
        NuovoPromemoria nuovo = interpretaPromemoria(contenuto);
        if (nuovo.testo.isEmpty()) return "Dimmi anche che cosa devo ricordarti.";

        String id = String.valueOf(System.currentTimeMillis());
        PromemoriaStore.programma(context, id, nuovo.testo, nuovo.quando);
        try {
            JSONObject operazione = new JSONObject();
            operazione.put("tipo", "aggiungi");
            operazione.put("id", id);
            operazione.put("testo", nuovo.testo);
            operazione.put("promemoria", nuovo.quando > 0 ? dataLocale(new Date(nuovo.quando)) : JSONObject.NULL);
            accoda(context, operazione);
        } catch (JSONException ignored) {}
        if (nuovo.quando > 0) {
            String quando = new SimpleDateFormat("EEEE 'alle' HH:mm", Locale.ITALIAN).format(new Date(nuovo.quando));
            return "Perfetto! Ti ricorderò: " + nuovo.testo + ", " + quando + ".";
        }
        return "Ho aggiunto: " + nuovo.testo + ".";
    }

    private static final class NuovoPromemoria {
        String testo;
        long quando;
        NuovoPromemoria(String testo, long quando) {
            this.testo = testo;
            this.quando = quando;
        }
    }

    private static Integer numero(String parola) {
        if (NUMERI.containsKey(parola)) return NUMERI.get(parola);
        try {
            int valore = Integer.parseInt(parola);
            return valore > 0 ? valore : null;
        } catch (NumberFormatException eccezione) {
            return null;
        }
    }

    private static NuovoPromemoria interpretaPromemoria(String originale) {
        String testo = originale.trim();
        String normale = normalizza(testo, false);
        List<int[]> rimuovere = new ArrayList<>();
        Calendar data = Calendar.getInstance();
        data.set(Calendar.SECOND, 0);
        data.set(Calendar.MILLISECOND, 0);
        boolean trovata = false;

        Matcher mezzora = Pattern.compile("\\btra\\s+mezz'ora\\b").matcher(normale);
        if (mezzora.find()) {
            data.add(Calendar.MINUTE, 30);
            rimuovere.add(new int[]{mezzora.start(), mezzora.end()});
            trovata = true;
        } else {
            Matcher unOra = Pattern.compile("\\btra\\s+un'ora\\b").matcher(normale);
            if (unOra.find()) {
                data.add(Calendar.HOUR_OF_DAY, 1);
                rimuovere.add(new int[]{unOra.start(), unOra.end()});
                trovata = true;
            } else {
                Matcher relativo = Pattern.compile("\\btra\\s+([\\w']+)\\s+(minut[oi]|or[ae])\\b").matcher(normale);
                if (relativo.find()) {
                    Integer quantita = numero(relativo.group(1));
                    if (quantita != null) {
                        data.add(relativo.group(2).startsWith("or") ? Calendar.HOUR_OF_DAY : Calendar.MINUTE, quantita);
                        rimuovere.add(new int[]{relativo.start(), relativo.end()});
                        trovata = true;
                    }
                }
            }
        }

        if (!trovata) {
            Integer ora = null;
            int minuti = 0;
            int inizioOra = -1;
            int fineOra = -1;
            Matcher numerica = Pattern.compile("\\balle\\s+(\\d{1,2})(?:[:.](\\d{2}))?(\\s+e\\s+mezza)?\\b").matcher(normale);
            if (numerica.find()) {
                int h = Integer.parseInt(numerica.group(1));
                int m = numerica.group(2) == null ? 0 : Integer.parseInt(numerica.group(2));
                if (numerica.group(3) != null) m = 30;
                if (h <= 23 && m <= 59) {
                    ora = h;
                    minuti = m;
                    inizioOra = numerica.start();
                    fineOra = numerica.end();
                }
            } else {
                Matcher parlata = Pattern.compile("\\balle\\s+([\\w']+)\\b").matcher(normale);
                if (parlata.find()) {
                    String parola = parlata.group(1);
                    if (parola.equals("mezzanotte")) ora = 0;
                    else if (parola.equals("mezzogiorno")) ora = 12;
                    else ora = NUMERI.get(parola);
                    if (ora != null && ora <= 23) {
                        inizioOra = parlata.start();
                        fineOra = parlata.end();
                    } else ora = null;
                }
            }
            if (inizioOra >= 0) rimuovere.add(new int[]{inizioOra, fineOra});

            String giorno = null;
            Matcher mGiorno = Pattern.compile("dopodomani|domani|oggi|stasera|domenica|lunedi|martedi|mercoledi|giovedi|venerdi|sabato").matcher(normale);
            if (mGiorno.find()) {
                giorno = mGiorno.group();
                rimuovere.add(new int[]{mGiorno.start(), mGiorno.end()});
            }

            boolean sera = Pattern.compile("di\\s+sera|di\\s+notte|del\\s+pomeriggio").matcher(normale).find();
            Matcher periodo = Pattern.compile("di\\s+mattina|del\\s+mattino|di\\s+sera|di\\s+notte|del\\s+pomeriggio|di\\s+pomeriggio").matcher(normale);
            while (periodo.find()) rimuovere.add(new int[]{periodo.start(), periodo.end()});

            if (ora != null || giorno != null) {
                if (giorno == null) {
                    // Nessuna variazione di giorno.
                } else if (giorno.equals("domani")) data.add(Calendar.DAY_OF_YEAR, 1);
                else if (giorno.equals("dopodomani")) data.add(Calendar.DAY_OF_YEAR, 2);
                else if (!giorno.equals("oggi") && !giorno.equals("stasera")) {
                    Map<String, Integer> giorni = new HashMap<>();
                    giorni.put("domenica", Calendar.SUNDAY);
                    giorni.put("lunedi", Calendar.MONDAY);
                    giorni.put("martedi", Calendar.TUESDAY);
                    giorni.put("mercoledi", Calendar.WEDNESDAY);
                    giorni.put("giovedi", Calendar.THURSDAY);
                    giorni.put("venerdi", Calendar.FRIDAY);
                    giorni.put("sabato", Calendar.SATURDAY);
                    int destinazione = giorni.get(giorno);
                    int differenza = (destinazione - data.get(Calendar.DAY_OF_WEEK) + 7) % 7;
                    if (differenza == 0 && (ora == null || ora <= data.get(Calendar.HOUR_OF_DAY))) differenza = 7;
                    data.add(Calendar.DAY_OF_YEAR, differenza);
                }

                if (ora == null) {
                    data.set(Calendar.HOUR_OF_DAY, giorno != null && giorno.equals("stasera") ? 20 : 9);
                    data.set(Calendar.MINUTE, 0);
                } else {
                    int h = ora;
                    if ((sera || (giorno != null && giorno.equals("stasera"))) && h < 12) h += 12;
                    data.set(Calendar.HOUR_OF_DAY, h);
                    data.set(Calendar.MINUTE, minuti);
                }
                if (data.getTimeInMillis() <= System.currentTimeMillis()) data.add(Calendar.DAY_OF_YEAR, 1);
                trovata = true;
            }
        }

        Collections.sort(rimuovere, (a, b) -> Integer.compare(b[0], a[0]));
        for (int[] intervallo : rimuovere) {
            if (intervallo[0] < 0 || intervallo[1] > testo.length() || intervallo[0] >= intervallo[1]) continue;
            testo = testo.substring(0, intervallo[0]) + testo.substring(intervallo[1]);
        }
        testo = testo.replaceFirst("(?iu)^\\s*(di|del|della|dei|delle|che|a|da|per)\\s+", "");
        testo = testo.replaceAll("[.,;!?]+$", "").replaceAll("\\s+", " ").trim();
        return new NuovoPromemoria(testo, trovata ? data.getTimeInMillis() : 0);
    }

    private static String dataLocale(Date data) {
        return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ITALY).format(data);
    }

    /** Mantiene la stessa lunghezza del testo quando serve per gli indici delle espressioni regolari. */
    private static String normalizza(String testo, boolean compattaSpazi) {
        String minuscolo = testo.toLowerCase(Locale.ITALIAN).replace('’', '\'');
        StringBuilder risultato = new StringBuilder(minuscolo.length());
        for (int i = 0; i < minuscolo.length(); i++) {
            char c = minuscolo.charAt(i);
            switch (c) {
                case 'à': risultato.append('a'); break;
                case 'è': case 'é': risultato.append('e'); break;
                case 'ì': risultato.append('i'); break;
                case 'ò': risultato.append('o'); break;
                case 'ù': risultato.append('u'); break;
                default: risultato.append(c);
            }
        }
        String valore = risultato.toString();
        return compattaSpazi ? valore.replaceAll("\\s+", " ").trim() : valore;
    }
}
