package it.paolo.promemoria;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

/** Riceve la sveglia anche quando l'app è chiusa e prepara la ripetizione successiva. */
public class PromemoriaReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String azione = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(azione)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(azione)) {
            PromemoriaStore.ripianifica(context);
            UfficioSync.pianifica(context);
            UfficioSync.programmaControllo(context);
            return;
        }
        if (UfficioSync.AZIONE_CONTROLLO.equals(azione)) {
            PendingResult attesa = goAsync();
            Context applicazione = context.getApplicationContext();
            new Thread(() -> {
                try {
                    UfficioSync.sincronizza(applicazione);
                } finally {
                    attesa.finish();
                }
            }).start();
            return;
        }
        if (!AlarmScheduler.AZIONE_ALLARME.equals(azione)) return;

        String id = intent.getStringExtra("id");
        if (id == null) return;
        if (id.startsWith(UfficioDati.PREFISSO)) {
            UfficioSync.suona(context, id);
            return;
        }
        JSONObject promemoria = PromemoriaStore.trova(context, id);
        if (promemoria == null) {
            AlarmScheduler.cancella(context, id);
            return;
        }

        NotificationHelper.mostra(
                context,
                id,
                promemoria.optString("testo", "Promemoria"),
                intent.getBooleanExtra("ripetizione", false),
                promemoria.optLong("quando")
        );
        AlarmScheduler.programma(
                context,
                id,
                System.currentTimeMillis() + Impostazioni.ripetizioneMinuti(context) * 60000L,
                true
        );
    }
}
