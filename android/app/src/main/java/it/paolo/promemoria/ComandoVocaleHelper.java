package it.paolo.promemoria;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** Notifica visibile finché Gaia è abilitata: l'ascolto non avviene di nascosto. */
final class ComandoVocaleHelper {
    static final int ID_NOTIFICA = 73;
    private static final String CANALE = "promemoria_comandi_vocali";

    private ComandoVocaleHelper() {}

    static void creaCanale(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(CANALE) != null) return;
        NotificationChannel canale = new NotificationChannel(
                CANALE,
                "Gaia, assistente vocale",
                NotificationManager.IMPORTANCE_LOW
        );
        canale.setDescription("Stato del microfono e dei comandi vocali di Gaia");
        canale.setSound(null, null);
        canale.enableVibration(false);
        canale.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        manager.createNotificationChannel(canale);
    }

    static Notification notifica(Context context, String titolo, String testo) {
        creaCanale(context);
        Intent apertura = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                71,
                apertura,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        return new Notification.Builder(context, CANALE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(titolo)
                .setContentText(testo)
                .setStyle(new Notification.BigTextStyle().bigText(testo))
                .setContentIntent(pendingIntent)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setPriority(Notification.PRIORITY_LOW)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .build();
    }

    static void mostra(Context context, String titolo, String testo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(ID_NOTIFICA, notifica(context, titolo, testo));
    }

    static void annulla(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(ID_NOTIFICA);
    }
}
