# Promemoria per Android

Questa versione usa `AlarmManager` e le notifiche di sistema, quindi gli avvisi non dipendono da una pagina web lasciata aperta.

- All'orario scelto viene emesso un avviso con il testo “Ciao” seguito dal nome scelto nell'app.
- Il menu **⋮ Impostazioni** permette di modificare nome, aspetto, intervallo di ripetizione, suono, vibrazione e avvisi parlati.
- L'avviso si ripete ogni 1, 5, 10 o 15 minuti, secondo la preferenza, finché l'attività viene segnata come fatta o eliminata.
- Suono e vibrazione delle notifiche usano canali Android distinti: il sistema non consente infatti di modificare queste caratteristiche su un canale già creato.
- Il pulsante **Gestisci autorizzazioni Android** apre la pagina delle impostazioni dell'app; all'avvio l'app chiede anche l'accesso a notifiche e allarmi esatti.
- Dopo il riavvio del telefono i promemoria vengono programmati di nuovo.
- Il riconoscimento e la sintesi vocali usano le funzioni di Android.
- Le attività e le impostazioni restano salvate sul dispositivo.

La compilazione automatica usa Java 17, Gradle 8.9 e Android Gradle Plugin 8.7.3. L'APK di prova è firmato con la chiave debug generata durante la compilazione ed è destinato all'installazione diretta, non alla pubblicazione sul Play Store.
