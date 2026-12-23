# Promemoria per Android

Questa versione usa `AlarmManager` e le notifiche di sistema, quindi gli avvisi non dipendono da una pagina web lasciata aperta.

- All'orario scelto viene emesso un avviso sonoro con il testo “Ciao Paolo”.
- L'avviso si ripete ogni minuto finché l'attività viene segnata come fatta o eliminata.
- Dopo il riavvio del telefono i promemoria vengono programmati di nuovo.
- Il riconoscimento e la sintesi vocali usano le funzioni di Android.
- Le attività restano salvate sul dispositivo.

La compilazione automatica usa Java 17, Gradle 8.9 e Android Gradle Plugin 8.7.3. L'APK di prova è firmato con la chiave debug generata durante la compilazione ed è destinato all'installazione diretta, non alla pubblicazione sul Play Store.
