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
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

final class NotificationHelper {
    private static final String CANALE = "promemoria_allarmi";

    private NotificationHelper() {}

    static void creaCanale(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(CANALE) != null) return;

        NotificationChannel canale = new NotificationChannel(
                CANALE,
                "Promemoria e sveglie",
                NotificationManager.IMPORTANCE_HIGH
        );
        canale.setDescription("Avvisi sonori delle cose da fare");
        canale.enableVibration(true);
        canale.setVibrationPattern(new long[]{0, 400, 150, 400, 150, 400});
        canale.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);

        Uri suono = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (suono == null) suono = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        AudioAttributes attributi = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        canale.setSound(suono, attributi);
        manager.createNotificationChannel(canale);
    }

    static void mostra(Context context, String id, String testo, boolean ripetizione) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        creaCanale(context);
        Intent apertura = new Intent(context, MainActivity.class)
                .setData(Uri.parse("promemoria://apri/" + id))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contenuto = PendingIntent.getActivity(
                context,
                id.hashCode(),
                apertura,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String corpo = ripetizione ? testo + "\nTe lo ricordo ancora." : testo;
        Notification notifica = new Notification.Builder(context, CANALE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Ciao Paolo")
                .setContentText(corpo)
                .setStyle(new Notification.BigTextStyle().bigText(corpo))
                .setContentIntent(contenuto)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setPriority(Notification.PRIORITY_HIGH)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setOnlyAlertOnce(false)
                .setAutoCancel(true)
                .build();

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(id, id.hashCode(), notifica);
    }

    static void annulla(Context context, String id) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(id, id.hashCode());
    }
}
