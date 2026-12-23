package it.paolo.promemoria;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class NotificationHelper {
    private NotificationHelper() {}

    private static String idCanale(boolean suono, boolean vibrazione) {
        return "promemoria_allarmi_" + (suono ? "suono" : "silenzioso")
                + "_" + (vibrazione ? "vibrazione" : "senza_vibrazione");
    }

    /** Android non permette di cambiare suono e vibrazione di un canale già creato. */
    private static String creaCanale(Context context, boolean suono, boolean vibrazione) {
        String id = idCanale(suono, vibrazione);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(id) != null) return id;

        NotificationChannel canale = new NotificationChannel(
                id,
                "Promemoria e sveglie",
                NotificationManager.IMPORTANCE_HIGH
        );
        canale.setDescription("Avvisi delle cose da fare");
        canale.enableVibration(vibrazione);
        if (vibrazione) {
            canale.setVibrationPattern(new long[]{0, 400, 150, 400, 150, 400});
        }
        canale.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);

        if (suono) {
            Uri suonoAllarme = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (suonoAllarme == null) {
                suonoAllarme = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            }
            AudioAttributes attributi = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            canale.setSound(suonoAllarme, attributi);
        } else {
            canale.setSound(null, null);
        }
        manager.createNotificationChannel(canale);
        return id;
    }

    static void mostra(Context context, String id, String testo, boolean ripetizione) {
        mostra(context, id, testo, ripetizione, 0L);
    }

    static void mostra(Context context, String id, String testo, boolean ripetizione, long quando) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        String canale = creaCanale(
                context,
                Impostazioni.suono(context),
                Impostazioni.vibrazione(context)
        );
        Intent apertura = new Intent(context, MainActivity.class)
                .setData(Uri.parse("promemoria://apri/" + id))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contenuto = PendingIntent.getActivity(
                context,
                id.hashCode(),
                apertura,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        AudioManager audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        boolean silenzioso = audioManager != null
                && (audioManager.getRingerMode() == AudioManager.RINGER_MODE_SILENT
                        || audioManager.getRingerMode() == AudioManager.RINGER_MODE_VIBRATE);

        PendingIntent pienoSchermo = null;
        if (silenzioso) {
            Intent schermo = new Intent(context, PromemoriaActivity.class)
                    .putExtra("id", id)
                    .putExtra("testo", testo)
                    .putExtra("quando", quando)
                    .putExtra("ripetizione", ripetizione)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            pienoSchermo = PendingIntent.getActivity(
                    context,
                    id.hashCode() + 1,
                    schermo,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
        }

        StringBuilder corpo = new StringBuilder(testo);
        if (quando > 0) {
            SimpleDateFormat formato = new SimpleDateFormat("EEEE d MMMM yyyy 'alle' HH:mm", Locale.ITALIAN);
            corpo.append("\nScadenza: ").append(formato.format(new Date(quando)));
        }
        if (ripetizione) corpo.append("\nTe lo ricordo ancora.");

        Notification.Builder costruttore = new Notification.Builder(context, canale)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Ciao " + Impostazioni.nome(context))
                .setContentText(corpo)
                .setStyle(new Notification.BigTextStyle().bigText(corpo))
                .setContentIntent(contenuto)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setPriority(Notification.PRIORITY_HIGH)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setOnlyAlertOnce(false)
                .setAutoCancel(true);
        if (pienoSchermo != null) costruttore.setFullScreenIntent(pienoSchermo, true);

        Notification notifica = costruttore.build();

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(id, id.hashCode(), notifica);
    }

    static void annulla(Context context, String id) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(id, id.hashCode());
    }
}
