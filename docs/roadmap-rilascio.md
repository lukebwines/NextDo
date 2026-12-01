# NextDo · Roadmap verso il rilascio stabile

Baseline verificata su GitHub il 1 dicembre 2026. `main` è a `fdce73c`, con Web `0.2.24-test`. L’ultima release Android pubblicata è `0.2.18-test` con `versionCode 33`. La PR #79 parte da quel commit e i suoi controlli API, Chromium e Android risultano superati. Il numero di versione Android distribuito e la versione dichiarata dall’add-on sono verificati nel repository. La corrispondenza con i binari installati richiede un controllo sul Raspberry e sul Galaxy.

| Area | Stato | Verifica o lavoro residuo |
| --- | --- | --- |
| Agenda professionale | API provate. Interfaccia Android aggiornata | Creazione individuale, modifica, completamento globale o per CdS, riapertura, eliminazione e storico dei completati. Ricerca e filtri riuniti sopra il calendario apribile. I permessi si rivalutano sul server a ogni operazione. Compilazione e test unitari Android superati. Resta la prova di navigazione sul dispositivo. |
| Area Personale | Ricerca e filtri Web e Android | In Chromium verificati creazione di una scadenza dalla Home, ricerca, completamento e consultazione dei completati. Allegati agli impegni con le API personali condivise, lettore PDF Android, download ed esportazione ZIP. Resta il collaudo sul dispositivo. |
| UX Web e Android | Candidato da collaudare sul dispositivo | Modali Web ridimensionate su smartphone, controlli con etichette associate, navigazione da tastiera e protezione delle modifiche in corso. Home Android con scorciatoie per Calendario e Viaggi. Indietro da una sezione del viaggio riapre la panoramica. Resta la verifica delle schermate secondarie e delle dimensioni carattere su Android. |
| NextDo Connect | Collaudo isolato concluso sul ramo `dev/nextdo-connect-conferme` | Otto letture e tre scritture con conferma verificate con dati sintetici. Il collaudo attraverso il Site privato resta da effettuare. Le API Connect e l'associazione ai dati di produzione restano disattivate. |
| Build Android | Compilazione release, lint e unit test superati in GitHub Actions | APK e firma della versione definitiva da verificare prima della distribuzione. |
| Rilascio | In attesa del completamento | Web 0.2.25 e Android 0.2.19 (versionCode 34) sul ramo candidato. Verificare la versione realmente in uso sul Galaxy. Preparare backup e ripristino, firma e istruzioni. Merge, tag, distribuzione e deploy richiedono approvazione finale. |

## Verifiche eseguite sul ramo Web e Android

- **Superate.** 168 prove API e di regressione con database temporanei. Copertura delle autorizzazioni per dispositivo, revoca, modifiche dal mobile osservate via Web, email, deduplicazione, archivio, allegati esistenti, viaggi e persistenza.
- **Superate.** Suite reale in Chromium, con i moduli a 360 px nei temi Classico ed Elegance Dynamic. Verifiche sui percorsi della Dashboard, creazione, ricerca e completamento in Area Personale, permessi Kanban, archivio e meteo.
- **Superate.** Smoke test della navigazione e del Worker email in Node.js. Controllo di coerenza delle dipendenze Python con `pip check`.
- **Superate.** Compilazione Kotlin, lint, unit test e compilazione release in [GitHub Actions](https://github.com/lukebwines/NextDo/actions/runs/46677822733). La build locale si è fermata alla risoluzione di Android Gradle Plugin 8.7.3. Per la baseline pubblicata sono stati verificati hash e certificato. La firma della versione definitiva resta da effettuare.
- **Collaudo allegati.** Dati sintetici per caricamento e lettura incrociati Web–mobile, autorizzazioni e quote, esportazione ZIP, eliminazione e recupero dei byte originali dal backup. Chromium copre anche il caricamento, download ed eliminazione dalla scheda Web. I comandi della scheda Allegati sono stati verificati a 390 px con testo a 20 px in entrambi i temi.
- **Sul Galaxy.** Emulatore assente nell’ambiente usato. Verificare selettore file di sistema, eventuale sblocco al ritorno, sincronizzazione incrociata, PDF, notifiche, gesti e leggibilità a caratteri ingranditi.
- **Da completare separatamente.** Collaudo end-to-end del Site privato NextDo Connect. Il ramo Web e Android lascia le API sperimentali Connect nel ramo dedicato.

## Allegati agli impegni personali

Aprire un impegno già salvato e scegliere **Allegati**. Il limite è 5 MB per file, 20 file per impegno e 25 MB per account. Gli allegati sono conservati nel database protetto. L’eliminazione dell’impegno rimuove anche i suoi allegati. Prima di spostare un impegno nell’Area Professionale, scaricare gli allegati e rimuoverli esplicitamente. Il download e l’esportazione ZIP creano copie autonome. Una copia già scaricata resta consultabile senza rete. Consultare gli allegati conservati sul server e modificarli richiede una connessione.

Su Android, quando il selettore di sistema causa il blocco dell’app, sbloccarla di nuovo e premere **Carica file selezionato**. Salvare prima eventuali modifiche alla scheda. Il lettore PDF è quello già utilizzato per i viaggi.

## Collaudo sul Galaxy A37 5G dopo il rilascio definitivo

- Aggiornare la versione installata e verificare accesso, PIN e associazioni Personale e Professionale. Controllare i temi Classico ed Elegance Dynamic, i caratteri ingranditi, la rotazione e il pulsante Indietro da dettaglio, modale, viaggio e lettore PDF.
- Dalla Home creare una voce personale e una professionale di collaudo, verificarle sul Web, riprogrammarle e controllare il riallineamento. Completare e riaprire voci dai due dispositivi, verificare archivio e revoca delle autorizzazioni. Usare elementi sintetici per verificare l’eliminazione.
- Ricevere una notifica a schermo bloccato e una in foreground. Controllare orario, fuso, testo, apertura della voce, rinvio, stato letto e assenza di doppioni dopo riavvio e riconnessione.
- Aprire un PDF di collaudo in Documenti di viaggio. Provare schermo intero, zoom a due dita, doppio tocco, scorrimento, download e apertura esterna. Ripetere in modalità aereo con il PDF scaricato e verificare l’accesso ad assicurazione ed emergenze.
- Aggiungere un PDF sintetico da Android, aprirlo e scaricarlo, quindi verificare gli stessi byte sul Web. Eliminare l’allegato dal Web e verificare la lista Android con Aggiorna allegati. Provare anche un file oltre quota e un dispositivo revocato.
- Verificare viaggio e prenotazioni, allegati, spese e calendario. Controllare l’arrivo di un’email sintetica autorizzata, la deduplicazione e la presenza della scadenza estratta.

## Preparazione della versione definitiva

1. Eseguire i controlli sul commit candidato, ricontrollare il confronto con `main` e verificare la versione installata sul Galaxy. I manifest del candidato riportano Web `0.2.25` e Android `0.2.19` con `versionCode 34`. Al momento della preparazione non risultavano tag remoti con quei numeri. Ricontrollare prima del rilascio.
2. Predisporre il backup e verificare un ripristino isolato secondo la procedura qui sotto. Verificare anche la copia offline di viaggio presente sull'Android e sincronizzare eventuali spese in coda prima dell'aggiornamento.
3. Dopo approvazione, eseguire il rilascio Web sul commit approvato. Verificare accesso, versione dell'add-on e caricamento degli asset, quindi controllare il riallineamento con il mobile.
4. Avviare il workflow Android firmato dopo approvazione. La modalità predefinita verifica la firma e il pacchetto senza distribuire. Alla pubblicazione usare esplicitamente l’opzione `publish`. Prima dell'installazione verificare pacchetto, versione, firma e hash con i metadati della release. Sul Galaxy aggiornare sopra la versione esistente e svolgere il collaudo di questo documento.

## Preparazione del backup e ripristino

1. Prima di aggiornare, acquisire dal Supervisor un backup Home Assistant che includa l’add-on e i suoi dati. Conservare in luogo protetto il file del backup, le informazioni necessarie al ripristino, il commit Web, il pacchetto Android precedente e il riferimento alla chiave di firma.
2. Per il solo gestionale, accedere come amministratore proprietario dei dati, sbloccare l’Area Personale e usare **Backup protetto → Esporta backup gestionale**. Lo ZIP contiene il database con gli allegati personali e i file del gestionale. Per viaggi, credenziali locali e configurazioni dell’add-on usare il backup completo Home Assistant.
3. Per verificare lo ZIP, ripristinarlo da **Backup protetto** su un’istanza NextDo isolata compatibile. Digitare `RIPRISTINA`. NextDo salva una copia precedente, sostituisce il database e revoca le sessioni Web. Accedere di nuovo e verificare impegno, PDF, download ed esportazione. In laboratorio è stata verificata la corrispondenza dei byte dell’allegato ripristinato dopo la sua eliminazione.
4. Se serve un rollback dopo l’aggiornamento, conservare prima una copia dello stato corrente e recuperare le modifiche successive al backup. Per l’intero add-on usare il ripristino del Supervisor e verificare accesso, agenda, PDF e sincronizzazione. Una versione Android con codice inferiore può richiedere la disinstallazione, con perdita di associazioni e copie locali. Preferire ripristinare il Web mantenendo l’APK installata se la compatibilità è stata verificata.
