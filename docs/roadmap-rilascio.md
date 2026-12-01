# NextDo · Roadmap verso il rilascio stabile

Baseline verificata su GitHub il 1 dicembre 2026. `main` è a `fdce73c`, con Web `0.2.24-test`. L’ultima release Android pubblicata è `0.2.18-test` con `versionCode 33`. La PR #79 parte da quel commit e i suoi controlli API, Chromium e Android risultano superati. Il numero di versione Android distribuito e la versione dichiarata dall’add-on sono verificati nel repository. Gli asset Web app.js, personal-trips.js e bento.css serviti in produzione coincidono con main. Hash e firma dell’APK distribuito sono stati verificati. La versione installata sul Galaxy richiede un controllo sul dispositivo.

| Area | Stato | Verifica o lavoro residuo |
| --- | --- | --- |
| Agenda professionale | Gestione nel ramo di sviluppo | Creazione individuale, modifica di titolo, descrizione, priorità e data, completamento globale o per CdS, riapertura, eliminazione e storico dei completati. La concessione riferita al dispositivo si può revocare dal Web. Il server applica i permessi esistenti a ogni voce. |
| Area Personale | Flussi principali presenti | Collaudo dei flussi di creazione, modifica, completamento e riapertura. Da integrare gestione degli allegati agli impegni e da verificare la copertura di viaggi e prenotazioni. |
| UX Web e Android | Prima revisione nella PR #79 | Audit delle altre schermate e verifica con entrambi i temi e con larghezze e dimensioni carattere diverse. Calendario, Viaggi e agenda di oggi visibili sulla Home Android in entrambi i temi. Completare la revisione della navigazione e di Indietro. |
| NextDo Connect | Site privato salvato. Lettura con credenziali revocabili nel ramo di sviluppo | Otto strumenti e permessi verificati con dati sintetici. Servono un’istanza NextDo isolata e un accesso HTTPS autorizzato per collaudare il collegamento sul Raspberry. Integrare le operazioni di scrittura e verificare conferme e aggiornamenti. Collaudare ChatGPT Web e mobile dopo autorizzazione alla pubblicazione privata. |
| Build Android | Controlli di sviluppo | Il workflow compila release e verifica lint e unit test. La build locale alla CI non viene caricata come APK da distribuire. Firma, identità del certificato e aggiornamento della versione installata sono verifiche del rilascio definitivo. |
| Rilascio | In attesa del completamento | Riservare i numeri stabili a lavoro completato. Verificare che il nuovo version code superi la release realmente in uso. Preparare backup e ripristino, firma e istruzioni. Merge, tag, distribuzione e deploy richiedono approvazione finale. |

## Collaudo sul Galaxy A37 5G dopo il rilascio definitivo

- Aggiornare la versione installata e verificare accesso, PIN e associazioni Personale e Professionale. Controllare i temi Classico ed Elegance Dynamic, i caratteri ingranditi, la rotazione e il pulsante Indietro da dettaglio, modale, viaggio e lettore PDF.
- Dalla Home creare una voce personale e una professionale di collaudo, verificarle sul Web, riprogrammarle e controllare il riallineamento. Completare e riaprire voci dai due dispositivi, verificare archivio e revoca delle autorizzazioni. Usare elementi sintetici per verificare l’eliminazione.
- Ricevere una notifica a schermo bloccato e una in foreground. Controllare orario, fuso, testo, apertura della voce, rinvio, stato letto e assenza di doppioni dopo riavvio e riconnessione.
- Aprire un PDF di collaudo in Documenti di viaggio. Provare schermo intero, zoom a due dita, doppio tocco, scorrimento, download e apertura esterna. Ripetere in modalità aereo con il PDF scaricato e verificare l’accesso ad assicurazione ed emergenze.
- Verificare viaggio e prenotazioni, allegati, spese e calendario. Controllare l’arrivo di un’email sintetica autorizzata, la deduplicazione e la presenza della scadenza estratta.

## Preparazione del backup e ripristino

Dal Raspberry acquisire un backup completo Home Assistant che includa l’add-on NextDo con dati, allegati e configurazione. Conservare separatamente il commit Web, il pacchetto Android precedente e i riferimenti della chiave di firma. Verificare la leggibilità del backup e provarne il ripristino in un ambiente isolato. Se il rilascio richiede un ripristino, valutare prima le modifiche intervenute dopo il backup e l’eventuale esportazione selettiva. L’APK precedente con version code inferiore può richiedere la reinstallazione secondo le regole del sistema Android.
