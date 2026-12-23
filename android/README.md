# Promemoria per Android

Questa versione usa `AlarmManager` e le notifiche di sistema, quindi gli avvisi non dipendono da una pagina web lasciata aperta.

- All'orario scelto viene emesso un avviso con il testo “Ciao” seguito dal nome scelto nell'app.
- L'avviso mostra anche la **data e l'ora del promemoria**.
- Se il telefono è in modalità silenziosa o vibrazione, Android può aprire una **finestra a schermo intero** con il promemoria.
- Il menu **⋮ Impostazioni** permette di modificare nome, aspetto, intervallo di ripetizione, suono, vibrazione e avvisi parlati.
- L'avviso si ripete ogni 1, 5, 10 o 15 minuti, secondo la preferenza, finché l'attività viene segnata come fatta o eliminata.
- Suono e vibrazione delle notifiche usano canali Android distinti: il sistema non consente infatti di modificare queste caratteristiche su un canale già creato.
- Il pulsante **Gestisci autorizzazioni Android** apre la pagina delle impostazioni dell'app; all'avvio l'app chiede anche l'accesso a notifiche e allarmi esatti.
- Dopo il riavvio del telefono i promemoria vengono programmati di nuovo.
- Il riconoscimento e la sintesi vocali usano le funzioni di Android.
- Il volume della voce di Gaia si regola dalle Impostazioni, da 0 a 100.
- Quando l'app è aperta, il tasto **volume +** avvia l'ascolto di Gaia. Non funziona con lo schermo bloccato perché Android lo impedisce alle app normali.
- Le attività e le impostazioni restano salvate sul dispositivo.

## Gaia, comandi vocali

L'opzione **Attiva Gaia con “Gaia ci sei?”** avvia un servizio Android in primo piano con tipo microfono. È disattivata per impostazione predefinita e va attivata mentre l'app è aperta e il telefono è sbloccato. Android mostra una notifica permanente e l'indicatore del microfono finché il servizio è attivo.

Dopo la frase **“Gaia, ci sei?”** si può dettare un comando:

- **“Cosa devo fare?”** per ascoltare le attività ancora da fare;
- **“Ho fatto…”** oppure **“Completa…”** per spostare un'attività nello storico;
- **“Elimina…”** per eliminare un'attività;
- **“Aggiungi…”** oppure **“Ricordami…”** per creare un'attività, anche con espressioni come “tra dieci minuti” o “domani alle nove”;
- **“Aiuto”** per ascoltare i comandi disponibili.

Le operazioni eseguite mentre la WebView è chiusa vengono conservate in una coda e applicate all'interfaccia quando l'app torna attiva. La copia Android comprende anche le attività senza orario, così i comandi possono trovarle.

L'ascolto continuo aumenta il consumo energetico e dipende dal servizio di riconoscimento vocale installato. L'indicatore del microfono può lampeggiare: Android lo mostra durante ogni singola sessione di riconoscimento, e l'app riapre subito l'ascolto quando la sessione termina. Alcuni produttori interrompono i servizi a schermo spento: in quel caso è necessario riaprire l'app e riattivare Gaia. Dopo un riavvio Android non viene riavviato automaticamente il microfono, perché le versioni recenti del sistema limitano questo tipo di servizio in background.

La compilazione automatica usa Java 17, Gradle 8.9 e Android Gradle Plugin 8.7.3. Prima della compilazione viene anche controllata la sintassi JavaScript dell'interfaccia. L'APK di prova è firmato con la chiave debug generata durante la compilazione ed è destinato all'installazione diretta, non alla pubblicazione sul Play Store.
