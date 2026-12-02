# Revisione complessiva NextDo – ramo candidato Web 0.2.28

Baseline: Web 0.2.26, Android 0.2.19, commit 7a9a47b0b9738251c555706fdc80d95ced09e9cb.

## Prima tranche – implementazioni nel ramo
- Mini calendario Dashboard → giorno nel Calendario, con ritorno esplicito dall’Agenda.
- Ricerca professionale per titolo/descrizione di attività, appuntamenti e note, comprese le completate, oltre la finestra Dashboard di 500 voci; paginazione e autorizzazioni server. Ricerca personale separata, dopo PIN, anche dal viaggio.
- Creazione universale con contesto del progetto; nuova voce personale senza abbandonare il viaggio.
- Avvisi operativi dalla campanella (non uno storico push), accesso separato alle impostazioni.
- Conservazione della data senza ora, conferma di annullamento per i moduli principali e blocco chiusura durante il salvataggio professionale.
- Filtri archivio mantenuti durante refresh, accesso al prossimo viaggio.
- Paginazione Web completa, senza il limite silenzioso di 500 voci; test sintetico con 511 voci e controllo visibilità.
- Android candidato 0.2.20, code 35: calendario mensile disponibile anche nel tema Classico, apertura diretta della scheda personale, inserimento per giorno in calendario e settimana professionale, creazione personale anche durante il viaggio.
- Test API, percorsi Chromium e compilazione Android; esiti da verificare prima di qualsiasi rilascio.

## Audit residuo e criteri di accettazione
| Percorso | Criterio | Stato |
|---|---|---|
| Navigazione | ritorno coerente da tutte le sottosezioni; preservare ricerca e filtri | Parziale |
| Agenda | stato, tipologia e periodo coerenti; nessuna voce persa; azioni rapide | Parziale |
| Dashboard | conteggi corrispondenti alle liste anche oltre 500 voci | Paginazione implementata; prestazioni da misurare |
| Email | verifica, completamento e riclassificazione con fonte e allegati conservati | Da collaudare |
| Progetti e CdS | contesto e permessi coerenti in ogni ingresso; operazioni massive | Da completare |
| Moduli | protezione bozze, validazione, riscontro di errori e retry, tutti i moduli | Parziale |
| Archivio | recupero, filtri, riapertura, protezione cancellazioni | Parziale |
| Notifiche | storico reale distinto da riepilogo, presa visione e canali | Da progettare |
| Personale | privacy, ricerca, scadenze, appuntamenti, note autonome | Note autonome implementate su Web e Android; verifiche residue |
| Viaggi | accesso, ritorno al contesto, documenti originali, offline e spese | Da collaudare |
| Android | calendario indipendente dal tema, inserimento per giorno, note, ricerca e riprogrammazione | Calendario, inserimento e riprogrammazione professionale rapida implementati; note e collaudo residui |
| Accessibilità | Chromium 360/390/desktop, font aumentato, tastiera, entrambi i temi | Da collaudare |
| Sicurezza e rilascio | test autorizzazioni, backup, rollback e collaudo fisico | Bloccante |

Non pubblicare aggiornamenti intermedi. NextDo Connect operativo in lettura sul Web stabile 0.2.27; preservare API, credenziali, revoche e conferme; nessun deploy o modifica del database di produzione. Non considerare concluso l’audit o stabile il candidato prima della verifica del percorso completo.

## Riallineamento al rilascio Connect
Il ramo integra main da70e56c3778ff4322e6ae7f2966071a872f27c9 senza rimuovere i cambiamenti UX preesistenti. Versione candidata Web 0.2.28, APK 0.2.20. Connect mantiene API, configurazione add-on, schermata delle credenziali e conferma esplicita. Le otto operazioni di lettura sul Site sono risultate operative; non ripetere il collaudo remoto già rinviato. Le scritture reali non sono state esercitate. Test di regressione del ramo da rieseguire; nessun rilascio intermedio.

## Seconda tranche
- Riprogrammazione rapida professionale Android con endpoint dedicato, controllo permessi e revisione, reset dei promemoria, divieto di spostare le voci completate; annullamento modifiche con conferma e ritorno alla scheda.
- Conservazione della rappresentazione originale di data/ora nelle modifiche Web professionali e personali quando i campi non cambiano. Pulsante Android rinominato Agenda settimanale per riflettere la destinazione effettiva.
- Test automatici da verificare; nessun rilascio.

## Terza tranche – note personali
Tipo autonomo `note` nella tabella personale già esistente, senza nuova migrazione. Titolo, testo e allegati, nessuna data, stato di completamento, ripetizione o promemoria. Esclusione esplicita da calendario e avvisi. Ricerca e nuova nota da Web e Android. Il trasferimento in Professionale mantiene il tipo nota; restano i controlli preesistenti sugli allegati. Nuovi test API; build e regressioni da verificare. Nessuna modifica alla produzione.

## Quarta tranche
- Riprogrammazione personale rapida Android dalla lista, endpoint con confronto della data precedente, senza modificare titolo o descrizione; conferma di annullamento anche nell'editor personale.
- Filtri professionali preservati dopo refresh della stessa lista, azzerati all'apertura esplicita di una nuova vista.
- Bozze delle note giornaliere di viaggio in memoria mentre l'area è sbloccata: conservazione tra schede, giorni e refresh; avviso prima di uscire, cancellazione a blocco/sospensione, conflitto remoto esplicitamente confermato. Nessuna persistenza locale di testi privati. Verifiche automatiche ancora necessarie.

## Quinta tranche
- Completamento e riapertura massivi per liste, progetti e pagina archivio. Limite 100, selezione esplicita, permessi, revisione e transazione atomica. Escluse voci da verificare, ricorrenze e completamento per singolo CdS. Nessuna eliminazione massiva introdotta.
- Storico dei promemoria professionali effettivamente registrati dal server, con paginazione e lettura; controllo dei permessi correnti. Non è lo storico delle notifiche Android visualizzate, che resta da implementare. Nessuna modifica alla frequenza di elaborazione promemoria.
- Versione dell'API build ricavata da config.yaml, incluso nell'immagine, evitando il numero fisso obsoleto.

## Sesta tranche – note professionali Android
Lettura esplicita compatibile con i client precedenti, ricerca per titolo e descrizione, creazione e modifica con autorizzazione del dispositivo. Le nuove note Android sono senza scadenza; quelle Web preesistenti conservano i dati originari. Separazione dalle metriche operative e dal calendario. Test API aggiuntivo; nessuna modifica alle notifiche push.

## Settima tranche – storico notifiche Android
Registro locale cifrato di invii a NotificationManager, distinto per area e consultabile in Impostazioni dopo sblocco. Solo data e categoria; nessun titolo, descrizione, identificativo o token. Massimo 200 eventi per area negli ultimi 30 giorni; cancellazione quando si disabilita o sostituisce l'associazione avvisi. Nessuna attestazione di consegna o visualizzazione; esclusi gli allarmi di prova. Compilazione e verifiche da eseguire.

## Ottava tranche – prestazioni liste
Paginazione visuale di 50 elementi nelle liste professionali e personali, conteggi e operazioni sulla selezione completa, pagina professionale mantenuta dopo refresh e azzerata al cambio filtri. Richieste indipendenti di refresh in parallelo. Verifica Chromium con 511 righe sintetiche, ricerca dell'ultima e persistenza pagina. Resta il caricamento completo dei metadati professionali per calendario e statistiche: non dichiarare verificata la latenza su Raspberry con archivi di produzione molto grandi.

## Nona tranche – protezione dei moduli e acquisizione testo
- Creazione/modifica CdS e creazione gruppi: conferma di annullamento, campi obbligatori, blocco delle richieste ripetute e della chiusura durante il salvataggio, distinzione tra esito della scrittura e aggiornamento della vista.
- Analisi email e rilevamento locale da testo: protezione durante la richiesta e conservazione della data senza orario nelle proposte. Aggiunto controllo Chromium sintetico per il rilevamento locale e l'annullamento della bozza.
- Creazione/modifica progetti e assegnazioni CdS (colleghi e collaboratori Lists): protezione dell'annullamento e della scrittura; nessun cambiamento ai permessi o agli endpoint.
- Sul commit 6b29ce9284576d0687fd05f7e40ca5eba8a3c507: API e regressioni Python/JavaScript, browser Chromium e compilazione/lint/test Android con assembleRelease riusciti. I commit successivi richiedono nuova verifica CI; gli esiti precedenti non certificano la nuova revisione.
- Restano da verificare i percorsi residui della matrice di audit, la distribuzione dell'APK firmato e l'aggiornamento dell'ambiente effettivo. Non dichiarare pronto il rilascio sulla sola base della compilazione.

## Decima tranche – protezione delle bozze di viaggio
- Editor generico dei viaggi (inclusi budget, spese, guide, eventi) e prenotazioni: conferma dell'annullamento, blocco dei controlli durante la scrittura, riattivazione dopo l'esito, mantenimento della bozza in caso di errore.
- Modifica strutturale dei campi personalizzati di una prenotazione (aggiunta e rimozione) considerata una bozza non salvata.
- Verifica Chromium aggiunta: annullare la chiusura di una prenotazione modificata conserva il titolo, confermare permette di uscire senza salvare. Test automatici dei nuovi commit da verificare.
- Baseline precedente `64de27c1ad8920afb7f87c81521885b8acde0e1e`: CI API 180 test superati (1145 warning), Chromium e Android superati. Non costituisce prova del nuovo commit o del rilascio firmato. Restano le verifiche di audit e la pubblicazione Android secondo il workflow esistente.

## Undicesima tranche – Roadmap unificata
- Web: Itinerario e Mappa confluiscono in Roadmap; Guide e GPS rinominata Guide. Tappe ordinate, prossima destinazione, stato raggiunta, mappa espandibile con cartografia Geoapify su conferma, documenti contestuali e gestione dei luoghi nello stesso spazio.
- Riferimenti stabili booking_id/location_id per le nuove tappe collegate: coordinate lette dal luogo originale anche dopo modifica, collegamenti non più disponibili segnalati; le vecchie tappe indipendenti sono conservate. Nessuna migrazione o modifica dei viaggi reali.
- Android: accesso Roadmap, prossima destinazione, elenco tappe, navigazione tramite Maps, documenti espandibili e aggiornamento dello stato con revisione autenticata. Lettura dalla copia offline; scritture online. Organizzazione tappe e mappa integrata per ora Web.
- Test API aggiunto per avanzamento condiviso, revisione e risoluzione dei luoghi. Verificare CI del nuovo commit, test visivo Roadmap e rilascio firmato prima di pubblicare.

## Dodicesima tranche – prenotazioni come fonte operativa
- Web e APK: le prenotazioni con date identificabili alimentano automaticamente le giornate (check-in/out, ritiro/riconsegna, ingresso/uscita, partenza delle tratte aeree registrate, prenotazioni puntuali). Le schede sono derivate in lettura, anche offline, senza scrivere copie di eventi o cambiare i viaggi esistenti. Date ambigue o assenti non sono attribuite arbitrariamente.
- Gli eventi già collegati tramite bid non duplicano la scheda automatica. Mostrano titolo, data e stato della prenotazione corrente; testo storico dell'evento conservato. Sul Web è possibile collegare un evento esistente con una selezione esplicita, senza riscrivere il testo.
- Budget: importi non ancora collegati esposti separatamente, mai sommati automaticamente alle spese registrate. Prefill per importi con valuta esplicita e formato non ambiguo; conferma dell'utente prima di salvare. Web: associazione di spesa già registrata senza alterare importi. Le spese effettive restano distinte dal prezzo preventivato; nessun cambio o stato di pagamento inventato.
- Test Chromium sintetico per proiezione della prenotazione e precompilazione importo. Esiti del nuovo ramo da verificare. La riconciliazione delle vecchie voci non collegate, l'ordinamento automatico completo per orario, le date non riconoscibili e la gestione completa delle tappe su Android restano da affinare. Nessuna modifica alla produzione.

## Tredicesima tranche – navigazione e ordinamento
- Le destinazioni ricavate dalle prenotazioni databili e dagli eventi già collegati sono disponibili anche se il percorso non è ancora stato organizzato. Indirizzi originali utilizzabili per la ricerca su Maps; coordinate non presunte. Le località multiple ambigue non vengono assegnate automaticamente a una giornata.
- Android: aggiunta di un luogo già confermato alla sequenza, riordino per spostamenti di una posizione, rimozione con conferma; API autenticata con controllo di revisione, duplicati e limite delle tappe. La rimozione non altera la prenotazione. Consultazione offline in sola lettura.
- Eventi Web e Android: ordinamento delle voci con orario esplicito, conservando le posizioni delle istruzioni relative o prive di orario. Sequenza GPS manuale non alterata; indici originali conservati per le modifiche.
- Test API esteso a inserimento, riordino, rimozione, duplicati, revisioni obsolete e autorizzazione. Esiti CI da verificare. Restano da completare la riconciliazione delle voci pregresse, la mappa interna Android e la verifica visiva e di rilascio; nessuna modifica ai dati reali.

## Quattordicesima tranche – mappa Android, riconciliazione e rifinitura
- Mappa nativa espandibile in Roadmap Android: indicatori numerati delle tappe confermate, zoom, trascinamento, elenco con navigazione e cartografia Geoapify su consenso tramite il servizio già utilizzato dal Diario. Offline: indicatori sulle coordinate salvate, senza promessa di cartografia stradale offline. Nessun tracciato stradale o aereo ricostruito.
- Riconciliazione Android di eventi e spese già esistenti: scelta esplicita, nuova API autenticata, controllo di revisione e divieto di sovrascrivere un collegamento. Conservazione dei testi, importi, PDF e prenotazioni. Avviso prima di creare una spesa potenzialmente duplicata. Il Web dispone già dei selettori. Nessuna riconciliazione automatica dei dati reali effettuata.
- Revisione Roadmap Web: gerarchia destinazione/programma, strumenti percorso espandibili, focus e dimensioni dei comandi mobile. Le prenotazioni annullate non sono risolte come destinazioni collegate dal Web, APK o calcolo server. Test Chromium aggiunto per mappa numerata e larghezze 360/390 px; test API per riconciliazione e conservazione dati.
- Baseline precedente 0825f49: tutti e tre i workflow superati. Verificare esiti dei nuovi commit, layout Android su dispositivo e audit residuo complessivo prima di dichiarare stabile la versione. Nessun merge, rilascio o intervento sulla produzione.


## Chiusura audit codice e preparazione rilascio – 02/12/2026

### Baseline verificata
- Pull request #83, ancora in bozza, base `main` al commit `da70e56c3778ff4322e6ae7f2966071a872f27c9`.
- Candidato esaminato: `4bd520d43b3ba546c130917c98e45ea293bfb390`.
- Versioni candidate: Web 0.2.28; Android 0.2.20, versionCode 35.
- Versioni stabili ancora pubblicate: Web 0.2.27 e Android 0.2.19.
- Nessun merge, deploy, aggiornamento database o modifica dei viaggi reali effettuati.

### Evidenze CI sul candidato prima dell'estensione dei test
- API/regressioni: 182 test superati; 1.161 warning. I log comprendono avvisi di deprecazione, tra cui gli handler FastAPI `on_event`; non sono errori di test.
- Chromium: smoke test superato, inclusi paginazione sintetica a 511 elementi, calendario, note, prenotazioni e Roadmap responsive a 360, 390 e 1365 px.
- Android: `compileDebugKotlin`, `lintRelease`, `testReleaseUnitTest` e `assembleRelease` superati.
- Emulatore: il test strumentale precedente renderizzava il componente `RoadmapMap` isolato con coordinate sintetiche e senza loader cartografico. Non verificava il caricamento delle tessere, la schermata completa dell'app o il Galaxy A37.
- Artifact visivo disponibile nel workflow Android: `android-roadmap-visual`.

### Estensione dell'audit introdotta in questo commit
- API: aggiunto un test con tessera PNG sintetica per verificare risposta Web e Android, MIME type e autenticazione della mappa. Nessuna chiamata a Geoapify nei test.
- Chromium: aggiunta la verifica del consenso esplicito alla cartografia; il test usa una tessera PNG sintetica e verifica che la richiesta non parta se l'utente rifiuta.
- Android: aggiunto un test del componente per verificare che il caricamento non parta prima della conferma e che il callback restituisca una bitmap. Il test resta di componente, non sostituisce la prova sull'app installata.
- Verifiche automatiche finali sul commit `9c8a0d64`: 185 test API superati (1.169 warning); Chromium superato; Android compile/lint/unit test/assembleRelease superati; due test strumentali Roadmap superati a 360 dp e 390 dp. [API](https://github.com/lukebwines/NextDo/actions/runs/46858363824) · [Chromium](https://github.com/lukebwines/NextDo/actions/runs/46858363858) · [Android](https://github.com/lukebwines/NextDo/actions/runs/46858363812). Artifact `android-roadmap-visual` disponibile. I test usano dati e tessere sintetiche: non certificano la cartografia Geoapify reale né il Galaxy A37.

### Esito dell'audit funzionale e limiti residui
- La Roadmap Web ricava le giornate dalle prenotazioni, distingue importi preventivati e spese effettive e non duplica gli eventi già collegati. Le date ambigue non sono attribuite automaticamente.
- Le tappe collegate risolvono le coordinate dal luogo salvato nella prenotazione; una prenotazione annullata o un luogo non più disponibile non deve generare una destinazione navigabile.
- Il servizio cartografico usa la chiave Geoapify configurata nell'Area personale e il proxy server; l'interfaccia chiede conferma prima della richiesta. I test sintetici non dimostrano che la chiave reale sia configurata né che il servizio esterno risponda dal dispositivo.
- La riconciliazione di eventi e spese è esplicita e protetta da revisione; nessuna riconciliazione automatica dei dati reali è stata eseguita.
- Il test browser non equivale a una verifica completa di tutte le schermate, di entrambi i temi e dell'accessibilità. Le prestazioni su Raspberry con archivi reali molto grandi non sono state misurate.

### Gate operativi prima del rilascio
1. Acquisire gli esiti CI sul commit di audit aggiornato e correggere eventuali regressioni.
2. Effettuare un backup Home Assistant/Supervisor e verificare che comprenda database, allegati, configurazione e segreti necessari; predisporre il rollback. La prova di ripristino reale è ancora da eseguire.
3. Dopo l'integrazione in `main`, aggiornare l'add-on Web a 0.2.28 e verificare la versione installata e la compatibilità con l'APK stabile 0.2.19. Il Web va aggiornato prima dell'APK candidato perché quest'ultimo utilizza le nuove API Roadmap.
4. Eseguire il workflow manuale Android con versione 0.2.20 e `publish=false`. Il workflow verifica la presenza dei secrets `ANDROID_KEYSTORE_B64` e `ANDROID_KEYSTORE_PASSWORD`, firma l'APK, verifica il certificato già distribuito e conserva APK e JSON SHA-256 come artifact scaricabile.
5. Installare sul Galaxy A37 l'artifact preflight e verificare viaggio, Roadmap, tappe, navigazione, consenso e caricamento cartografico reale con la chiave Geoapify configurata, comportamento offline e documenti. Il servizio cartografico deve ricevere soltanto le richieste di tessere, non il programma del viaggio.
6. Solo dopo il superamento del collaudo fisico, eseguire nuovamente il workflow con `publish=true`, note di rilascio ed `expected_sha256` copiato dal JSON dell'artifact verificato. La pubblicazione `android-v0.2.20` avviene soltanto se il nuovo APK firmato ha lo stesso SHA-256 di quello provato sul dispositivo.
7. Verificare la release e la corrispondenza dell'APK pubblicato con quello preflight. Se sul Galaxy è già installato l'artifact con lo stesso SHA-256, non occorre una seconda installazione.
8. Dopo il rilascio, riconciliare le voci pregresse del viaggio con le prenotazioni tramite selezione esplicita, senza abbinamenti automatici ambigui e senza alterare importi, testi, documenti o prenotazioni.
9. Mantenere NextDo Connect in sola lettura; le scritture reali restano fuori da questo rilascio.

### Decisione di rilascio
Il controllo del codice e la CI automatizzata costituiscono la base per il rilascio, ma non sostituiscono i gate operativi sopra elencati. La PR #83 resta in bozza fino al loro completamento. Nessuna versione intermedia deve essere distribuita.
