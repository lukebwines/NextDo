# NextDo Connect

Il Worker espone otto strumenti MCP di consultazione e, quando configurato, tre strumenti per preparare modifiche. I primi interrogano le API di lettura NextDo. I secondi generano una proposta da confermare nel Web NextDo. `node test.mjs` collauda scoperta, schema ed errori del Worker. Il [laboratorio](staging/README.md) verifica l’intero percorso fino al database con dati sintetici.

## Verifica su ChatGPT Sites

La documentazione OpenAI include Plus per Sites e descrive la creazione di un plugin personale tramite la prima pubblicazione del Site da parte del proprietario. Il plugin si richiama in chat su una superficie supportata dopo installazione e connessione. I permessi degli strumenti, la scrittura effettiva sul sistema di origine e il supporto su Android/iOS richiedono un test del plugin installato. I limiti di creazione/modifica consumano l'uso Codex. L'hosting ha limiti d'uso e di archiviazione separati, condivisi fra i Sites personali. Nessun servizio a pagamento configurato.

- [Disponibilità e limiti di Sites](https://help.openai.com/it-it/articles/20001339-creating-and-using-chatgpt-sites)
- [Pubblicazione e uso del plugin](https://help.openai.com/it-it/articles/20001547-hosting-a-plugin-with-chatgpt-sites)
- [Fatturazione delle API OpenAI](https://help.openai.com/it-it/articles/9039756-managing-billing-for-chatgpt-and-the-api-platform)

## Collegamento a NextDo

Il ramo di sviluppo espone gli otto strumenti tramite `GET /api/connect/v1/…`. L’account autorizza la lettura da **Area personale → Sicurezza e accesso → Accessi NextDo Connect**. Ogni credenziale è legata all’account e a una singola area, scade dopo 30 giorni e si può revocare dal Web. La lettura professionale riusa i permessi delle singole voci. I documenti restituiscono metadati, le spese restituiscono totali distinti per stato e valuta e l’audit registra gli strumenti usati senza salvare i termini di ricerca.

Il Worker inoltra le richieste al server attraverso HTTPS. Per una verifica isolata, configurare le seguenti variabili server nel Site privato dopo aver verificato l’identità del proprietario e l’accesso dall’hosting allo staging.

| Variabile | Valore |
| --- | --- |
| `CONNECT_UPSTREAM_ORIGIN` | Origine HTTPS dell’istanza NextDo di collaudo |
| `CONNECT_OWNER_ID` | ID utente autenticato fornito dal Site, verificato con l’account proprietario |
| `CONNECT_PERSONAL_READ` | Credenziale personale emessa dal server, come segreto di runtime |
| `CONNECT_PROFESSIONAL_READ` | Credenziale professionale distinta, come segreto di runtime dopo autorizzazione |

Il Worker usa dati di esempio solo con `CONNECT_DEMO_MODE=1` e senza configurazione del backend. Se è impostato un collegamento reale, gli errori vengono restituiti al chiamante senza ripiego sui dati dimostrativi.

## Scritture e conferma

Il server abilita le API di proposta con `NEXTDO_CONNECT_WRITES=1`. I permessi si concedono e revocano da **Area personale → Sicurezza e accesso → Accessi NextDo Connect**. Il Site conserva in runtime `CONNECT_PERSONAL_WRITE` e `CONNECT_PROFESSIONAL_WRITE` come segreti distinti dalle credenziali di lettura. Per i ruoli professionali si applicano i permessi NextDo anche al momento della conferma. La creazione professionale produce un impegno individuale e il completamento globale rispetta la gestione per CdS. Per completare attività ricorrenti personali o voci da verificare si usa il Web NextDo.

1. Un tool MCP prepara l’operazione, restituisce i valori correnti e proposti, e fornisce il link della pagina NextDo. Per le riprogrammazioni l’orario è quello locale configurato su NextDo.
2. La pagina visualizza nuovamente la proposta e abilita il pulsante di conferma solo a un utente autenticato con Area Personale sbloccata. La conferma è una richiesta POST protetta da CSRF. Il token dura 10 minuti, è conservato come hash e viaggia nel frammento del link, che la pagina rimuove dalla barra degli indirizzi.
3. Il server ricontrolla identità, credenziale, permessi e stato dell’impegno. Consuma il token nella stessa transazione in cui applica la modifica e registra l’esito nell’audit. La pagina comunica l’esito, che si può poi verificare con una nuova interrogazione MCP.

Le annotazioni MCP descrivono gli strumenti. La conferma umana è verificata dal server NextDo e avviene nella pagina dedicata, anche se il client MCP offre propri avvisi. Nessuno strumento MCP dispone dell’operazione di conferma.

## Matrice di collaudo

| Funzione | Implementazione | Verifica |
| --- | --- | --- |
| Scadenze, appuntamenti, attività, ricerca | API NextDo e Worker | Laboratorio isolato, area personale e lettura professionale |
| Viaggi, prenotazioni, budget, documenti | API NextDo e Worker | Laboratorio isolato, dati sintetici |
| Creazione di una scadenza | Proposta MCP e conferma Web | Worker e API su entrambe le aree |
| Riprogrammazione di un appuntamento | Proposta MCP e conferma Web | Worker e API su entrambe le aree |
| Completamento di un’attività | Proposta MCP e conferma Web | Worker e API su entrambe le aree |
| Identità, CSRF, revoca, stato cambiato, scadenza e riuso | Controlli server e test | Test sintetici |
| Conversazioni ChatGPT Web e mobile | Site privato da collegare allo staging | Da verificare |

Altre modifiche, creazione di appuntamenti, riaperture ed eliminazioni restano fuori dagli strumenti esposti.

## Collegamento a un Site privato

Lo staging attuale è un namespace privo di rete e comunica tramite ASGI in locale. Serve un’origine HTTPS raggiungibile sia dal Worker ospitato sia dal browser che visualizza le conferme. Il Site rimane in bozza fino a quando è disponibile un’origine di collaudo approvata.

| Opzione | Costi e condizioni | Rischi e limiti |
| --- | --- | --- |
| Origine HTTPS di staging già disponibile | Nessun nuovo servizio se si dispone già dell’host | Va verificato che l’host sia separato e usi dati sintetici. Al momento manca un’origine disponibile. |
| Quick Tunnel temporaneo su una macchina di collaudo separata | Gratuito, senza acquisto di dominio. Richiede autorizzazione e una macchina di sviluppo che possa mantenerlo attivo | L’indirizzo temporaneo è pubblico. Va esposto solo un backend sintetico, con credenziali temporanee e ingressi limitati. L’indirizzo cessa di funzionare allo spegnimento del tunnel. Il Raspberry e Home Assistant restano fuori dal percorso. |

Un assistente futuro nel Web o nell’APK può riusare i servizi server e il flusso di conferma. Questa modifica non configura un motore conversazionale esterno.

## Criteri di accettazione Sites (separati dal rilascio Web e Android)

- Eseguire i test di contratto e HTTPS locale, oltre ai test delle API di lettura e scrittura. Non confondere TLS locale con la raggiungibilità dall'hosting Sites.
- Aprire il Site esistente in Work e verificare i metodi MCP effettivamente richiesti dall'hosting. Confrontare l'identità autenticata ricevuta lato server: mai fidarsi di header controllabili direttamente da visitatori. Inizialmente usare soltanto dati sintetici e condivisione privata.
- Verificare che un'origine HTTPS separata, temporanea e sintetica sia raggiungibile dall'hosting e dal browser. Non usare il Raspberry, il backend istituzionale o credenziali reali per il collaudo. Il tunnel privato OpenAI documentato per workspace Enterprise idonei non costituisce una soluzione verificata per Plus (https://help.openai.com/en/articles/20001606-connecting-chatgpt-sites-to-private-services-with-tunnels).
- Il proprietario deve pubblicare il Site per creare il plugin e poi installarlo/connetterlo (https://help.openai.com/en/articles/20001547-hosting-a-plugin-with-chatgpt-sites). Pubblicazione privata, non pubblica; nessuna integrazione reale senza successiva autorizzazione.
- Collaudare dal plugin installato: otto letture, tre proposte in entrambe le aree, nessuna modifica prima del consenso, conferma nell'interfaccia, nuova lettura, revoca, rifiuto di credenziali e identità errate, indisponibilità senza fallback a demo. Ripetere su mobile se supportato.
- Registrare esiti effettivi e versione del Site, senza token, dati personali o credenziali. Il test HTTPS locale non autorizza il rilascio in produzione.
