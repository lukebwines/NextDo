# NextDo · Roadmap verso il rilascio stabile

Baseline verificata su GitHub il 1 dicembre 2026. `main` è a `fdce73c`, con Web `0.2.24-test`. L’ultima release Android pubblicata è `0.2.18-test` con `versionCode 33`. La PR #79 parte da quel commit e i suoi controlli API, Chromium e Android risultano superati. Il numero di versione Android distribuito e la versione dichiarata dall’add-on sono verificati nel repository. La corrispondenza con i binari installati richiede un controllo sul Raspberry e sul Galaxy.

| Area | Stato | Verifica o lavoro residuo |
| --- | --- | --- |
| Agenda professionale | API provate. Interfaccia Android aggiornata | Creazione individuale, modifica, completamento globale o per CdS, riapertura, eliminazione e storico dei completati. Ricerca e filtri riuniti sopra il calendario apribile. I permessi si rivalutano sul server a ogni operazione. Compilazione e test unitari Android superati. Resta la prova di navigazione sul dispositivo. |
| Area Personale | Ricerca e filtri Web e Android | In Chromium verificati creazione di una scadenza dalla Home, ricerca, completamento e consultazione dei completati. Restano gli allegati agli impegni e il collaudo Android dei flussi personali e di viaggio. |
| UX Web e Android | Revisione in corso | Modali Web ridimensionate su smartphone, controlli con etichette associate, navigazione da tastiera e protezione delle modifiche in corso. Home Android con scorciatoie per Calendario e Viaggi. Indietro da una sezione del viaggio riapre la panoramica. Resta la verifica delle schermate secondarie e delle dimensioni carattere su Android. |
| NextDo Connect | Collaudo isolato concluso sul ramo `dev/nextdo-connect-conferme` | Otto letture e tre scritture con conferma verificate con dati sintetici. Il collaudo attraverso il Site privato resta da effettuare. Le API Connect e l'associazione ai dati di produzione restano disattivate. |
| Build Android | Compilazione release, lint e unit test superati in GitHub Actions | APK e firma della versione definitiva da verificare prima della distribuzione. |
| Rilascio | In attesa del completamento | Riservare i numeri stabili a lavoro completato. Verificare che il nuovo version code superi la release realmente in uso. Preparare backup e ripristino, firma e istruzioni. Merge, tag, distribuzione e deploy richiedono approvazione finale. |

## Verifiche eseguite sul ramo Web e Android

- **Superate.** 167 prove API e di regressione con database temporanei. Copertura delle autorizzazioni per dispositivo, revoca, modifiche dal mobile osservate via Web, email, deduplicazione, archivio, allegati esistenti, viaggi e persistenza.
- **Superate.** Suite reale in Chromium, con i moduli a 360 px nei temi Classico ed Elegance Dynamic. Verifiche sui percorsi della Dashboard, creazione, ricerca e completamento in Area Personale, permessi Kanban, archivio e meteo.
- **Superate.** Smoke test della navigazione e del Worker email in Node.js. Controllo di coerenza delle dipendenze Python con `pip check`.
- **Superate.** Compilazione Kotlin, lint, unit test e compilazione release in [GitHub Actions](https://github.com/lukebwines/NextDo/actions/runs/46674556531). La build locale si è fermata alla risoluzione di Android Gradle Plugin 8.7.3. Per la baseline pubblicata sono stati verificati hash e certificato. La firma della versione definitiva resta da effettuare.
- **Da completare.** Caricamento e gestione degli allegati direttamente negli impegni dell’Area Personale. Verifica delle schermate secondarie, notifiche, PDF e gesti sul Galaxy.
- **Da completare separatamente.** Collaudo end-to-end del Site privato NextDo Connect. Il ramo Web e Android lascia le API sperimentali Connect nel ramo dedicato.

## Collaudo sul Galaxy A37 5G dopo il rilascio definitivo

- Aggiornare la versione installata e verificare accesso, PIN e associazioni Personale e Professionale. Controllare i temi Classico ed Elegance Dynamic, i caratteri ingranditi, la rotazione e il pulsante Indietro da dettaglio, modale, viaggio e lettore PDF.
- Dalla Home creare una voce personale e una professionale di collaudo, verificarle sul Web, riprogrammarle e controllare il riallineamento. Completare e riaprire voci dai due dispositivi, verificare archivio e revoca delle autorizzazioni. Usare elementi sintetici per verificare l’eliminazione.
- Ricevere una notifica a schermo bloccato e una in foreground. Controllare orario, fuso, testo, apertura della voce, rinvio, stato letto e assenza di doppioni dopo riavvio e riconnessione.
- Aprire un PDF di collaudo in Documenti di viaggio. Provare schermo intero, zoom a due dita, doppio tocco, scorrimento, download e apertura esterna. Ripetere in modalità aereo con il PDF scaricato e verificare l’accesso ad assicurazione ed emergenze.
- Verificare viaggio e prenotazioni, allegati, spese e calendario. Controllare l’arrivo di un’email sintetica autorizzata, la deduplicazione e la presenza della scadenza estratta.

## Preparazione della versione definitiva

1. Eseguire i controlli sul commit candidato, ricontrollare il confronto con `main` e verificare la versione installata sul Galaxy. Le prossime versioni ricavate dalla baseline sono Web `0.2.25` e Android `0.2.19` con `versionCode 34`. Ricontrollare branch, tag e metadati prima di impostare i valori.
2. Predisporre il backup e verificare un ripristino isolato secondo la procedura qui sotto. Verificare anche la copia offline di viaggio presente sull'Android e sincronizzare eventuali spese in coda prima dell'aggiornamento.
3. Dopo approvazione, eseguire il rilascio Web sul commit approvato. Verificare accesso, versione dell'add-on e caricamento degli asset, quindi controllare il riallineamento con il mobile.
4. Avviare il workflow Android firmato dopo approvazione. Prima dell'installazione verificare pacchetto, versione, firma e hash con i metadati della release. Sul Galaxy aggiornare sopra la versione esistente e svolgere il collaudo di questo documento.

## Preparazione del backup e ripristino

Dal Raspberry acquisire un backup completo Home Assistant che includa l’add-on NextDo con dati, allegati e configurazione. Conservare separatamente il commit Web, il pacchetto Android precedente e i riferimenti della chiave di firma. Verificare la leggibilità del backup e provarne il ripristino in un ambiente isolato. Se il rilascio richiede un ripristino, valutare prima le modifiche intervenute dopo il backup e l’eventuale esportazione selettiva. L’APK precedente con version code inferiore può richiedere la reinstallazione secondo le regole del sistema Android.
