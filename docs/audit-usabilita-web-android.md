# NextDo · Audit Web e Android

Baseline del 1 dicembre 2026. Web 0.2.24-test nel ramo `main` (`fdce73c`) e APK Android 0.2.18-test verificato nella release GitHub. La versione installata sul Samsung richiede una verifica sul dispositivo.

## Matrice funzionale

| Funzione | Web alla baseline | APK alla baseline | Prima revisione |
| --- | --- | --- | --- |
| Dashboard | Agenda, calendario, avvisi, contatori e azioni rapide nel pannello laterale | Home con contatori professionali e accesso Viaggi | Comandi Web sopra i riepiloghi e comando «+» Android nella barra superiore |
| Creazione professionale | Presenti scadenza/attività e appuntamento. Scadenza e attività condividono il tipo server `task` | Assente | Creazione individuale sullo stesso server, con autorizzazione per dispositivo e controllo dei duplicati |
| Gestione professionale | Modifica, completamento, eliminazione, competenze CdS e archivio | Consultazione, presa visione, conferma o conferma e completamento delle proposte autorizzate | Ricerca per titolo nell’agenda aperta. Modifica generale, completamento ordinario, eliminazione e archivio Android da completare |
| Creazione personale | Disponibile dai singoli elenchi dopo sblocco | Disponibile in Personale → elenco → «+ Nuovo» con sessione attiva | Azioni dirette nella home Personale Web, menu dalla Home e da Personale Android |
| Gestione personale | Modifica, completamento, rimozione, priorità, ricorrenza e rinvio per attività compatibili | Operazioni equivalenti nel modulo agenda. Ricorrenze solo per attività con data e rinvio per attività aperte | Ricerca e filtri aperti/completati Android, moduli compatti Web e Android |
| Calendario | Calendario dedicato, mini calendario e filtri | Vista settimanale professionale, mese nel tema Elegance | Compatibilità da verificare sui due temi e sul dispositivo |
| Viaggi, prenotazioni e spese | Gestione nel modulo Viaggi | Creazione e modifica dei viaggi e delle prenotazioni nei campi supportati, spese con coda offline | Collegamento diretto Web quando è in corso un solo viaggio |
| Documenti | Consultazione nel viaggio | Lettore PDF, zoom e accesso alla copia scaricata | Collaudo dei PDF e aggiornamento della copia offline ancora richiesti sul Samsung |
| Notifiche | Dashboard, configurazione e presa visione | Push professionale e lavoro periodico, promemoria personali e rinvio compatibile | Collaudo dei canali Android e degli stati con app chiusa ancora richiesto |
| Impostazioni | Ricerca, gruppi di impostazioni, accessi e backup | Impostazioni di sicurezza, canali, tema, viaggi e aggiornamenti | Impostazioni aspetto/sicurezza Web spostate dopo le azioni personali |
| Ricerca | Ricerca globale e filtri nell’elenco. Su Web i due campi compaiono contemporaneamente | Filtri professionali, ricerca personale assente nell’agenda | Ricerca Android in agenda professionale e negli elenchi personali |

## Percorsi misurati

Conteggio per aprire il modulo, a partire dalla schermata indicata, dopo autenticazione. La compilazione e il salvataggio sono esclusi.

| Percorso | Prima | Candidato | Metodo |
| --- | ---: | ---: | --- |
| Dashboard Web → nuovo appuntamento professionale | 1 | 1 | Comando inizialmente nel pannello Azioni rapide. Nel candidato precede i riepiloghi |
| Dashboard Web → nuova scadenza professionale | 1 | 1 | L’etichetta passa da «Nuova attività» a «Nuova scadenza / attività» |
| Area Personale Web → nuova scadenza | 2 | 1 | Elenco → creazione alla baseline. Il candidato usa il modulo esistente dalla home personale |
| Home Android → nuova scadenza personale | 3 | 2 | Percorso ricostruito dal codice. Personale → Scadenze → «+ Nuovo», poi «+» → «Nuova scadenza personale» |
| Home Android → nuovo appuntamento professionale | Assente | 2 | Percorso ricostruito dal codice. «+» → appuntamento, dopo autorizzazione del dispositivo |
| Area Personale Web → viaggio in corso | 2 | 1 | Collegamento diretto disponibile in presenza di un solo viaggio in corso |

Sul Web in uso sono state aperte Dashboard, Calendario, Agenda, Attività e scadenze, Appuntamenti, Archivio e Impostazioni. L’Area Personale di produzione ha richiesto il PIN. I percorsi interni e le operazioni di scrittura si collaudano con un database di prova.

## Decisioni di interfaccia

- Azioni principali in cima. Su Android restano accessibili dalla barra superiore mentre si scorre.
- Tipologia nel testo di ciascun comando, con distinzione esplicita fra Personale e Professionale.
- Campi essenziali subito disponibili. Priorità, descrizione e ricorrenza nelle impostazioni avanzate dei nuovi moduli trattati.
- Riutilizzo dei temi, dei componenti dei moduli e dei selettori data/ora già adottati. Il redesign generale e il sistema grafico condiviso sono ancora da completare.

## Salvataggio e ripristino

Il checkpoint `checkpoint/ux-audit-baseline` punta a `fdce73c`. Il candidato usa un ramo separato e tabelle aggiuntive per le autorizzazioni e i tentativi di creazione Android. Il collaudo usa dati sintetici. Prima del rilascio, acquisire e verificare un backup completo Home Assistant che includa l’add-on e i suoi dati e conservare la release Android firmata precedente. Qualunque ripristino di dati deve tenere conto delle modifiche avvenute dopo il backup.
