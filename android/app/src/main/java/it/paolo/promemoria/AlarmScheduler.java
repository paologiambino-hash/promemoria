package it.paolo.promemoria;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

/** Programma sveglie che Android può consegnare anche in modalità di risparmio energetico. */
final class AlarmScheduler {
    static final String AZIONE_ALLARME = "it.paolo.promemoria.ALLARME";

    private AlarmScheduler() {}

    private static Intent intent(Context context, String id, boolean ripetizione) {
        return new Intent(context, PromemoriaReceiver.class)
                .setAction(AZIONE_ALLARME)
                .setData(Uri.parse("promemoria://sveglia/" + id))
                .putExtra("id", id)
                .putExtra("ripetizione", ripetizione);
    }

    static void programma(Context context, String id, long quando, boolean ripetizione) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                id.hashCode(),
                intent(context, id, ripetizione),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        long orario = Math.max(quando, System.currentTimeMillis() + 1000L);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, orario, pendingIntent);
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, orario, pendingIntent);
            }
        } catch (SecurityException eccezione) {
            // Se il permesso non è ancora stato concesso, Android userà l'orario disponibile più vicino.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, orario, pendingIntent);
        }
    }

    static void cancella(Context context, String id) {
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                id.hashCode(),
                intent(context, id, false),
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE
        );
        if (pendingIntent != null) {
            AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (alarmManager != null) alarmManager.cancel(pendingIntent);
            pendingIntent.cancel();
        }
    }
}
