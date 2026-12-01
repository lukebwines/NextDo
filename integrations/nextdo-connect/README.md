# NextDo Connect · Prototipo

Il Worker espone otto strumenti MCP di consultazione su dati sintetici personali. `node test.mjs` collauda la scoperta, l'elenco, le chiamate e il rifiuto dei parametri fuori perimetro. Il file `src/worker.mjs` è il sorgente del Worker. Per la versione ospitata usare l'identificativo assegnato da Sites, dichiarare `mcp` nelle `capabilities` di `.openai/hosting.json` e copiare il Worker in `dist/server/index.js` durante la build.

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

Il Worker usa i dati di esempio quando tutte le variabili sono assenti. Quando rileva una configurazione, verifica l’identità autenticata, richiede la credenziale dell’area selezionata e segnala eventuali errori di collegamento. Il dato professionale si abilita dopo la verifica della riservatezza. La versione privata già salvata su Sites contiene ancora i dati sintetici. Il codice con il collegamento è nel repository e richiede un collaudo end-to-end con il Raspberry prima del rilascio.

Per le operazioni di scrittura servono una credenziale distinta, la conferma esplicita, il controllo della revisione o della deduplicazione e la verifica del risultato sul Raspberry prima della risposta in chat.

Un futuro NextDo AI può riusare i servizi server per dati e operazioni. L'assistente nell'app richiede un motore invocato dal server, per esempio OpenAI API con fatturazione separata da Plus oppure un modello locale. Per la voce servono acquisizione esplicita e trascrizione. Un limite di spesa e la separazione fra aree vanno configurati prima di abilitare l'uso reale.
