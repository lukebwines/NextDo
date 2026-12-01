# NextDo Connect · Prototipo

Il Worker espone otto strumenti MCP di consultazione su dati sintetici personali. `node test.mjs` collauda la scoperta, l'elenco, le chiamate e il rifiuto dei parametri fuori perimetro. Il file `src/worker.mjs` è il sorgente del Worker. Per la versione ospitata usare l'identificativo assegnato da Sites, dichiarare `mcp` nelle `capabilities` di `.openai/hosting.json` e copiare il Worker in `dist/server/index.js` durante la build.

## Verifica su ChatGPT Sites

La documentazione OpenAI include Plus per Sites e descrive la creazione di un plugin personale tramite la prima pubblicazione del Site da parte del proprietario. Il plugin si richiama in chat su una superficie supportata dopo installazione e connessione. I permessi degli strumenti, la scrittura effettiva sul sistema di origine e il supporto su Android/iOS richiedono un test del plugin installato. I limiti di creazione/modifica consumano l'uso Codex. L'hosting ha limiti d'uso e di archiviazione separati, condivisi fra i Sites personali. Nessun servizio a pagamento configurato.

- [Disponibilità e limiti di Sites](https://help.openai.com/it-it/articles/20001339-creating-and-using-chatgpt-sites)
- [Pubblicazione e uso del plugin](https://help.openai.com/it-it/articles/20001547-hosting-a-plugin-with-chatgpt-sites)
- [Fatturazione delle API OpenAI](https://help.openai.com/it-it/articles/9039756-managing-billing-for-chatgpt-and-the-api-platform)

## Collegamento a NextDo

Il Raspberry è la fonte dei dati. Il candidato d'integrazione prevede un endpoint HTTPS del Raspberry dietro il gateway esistente con credenziale server revocabile, identificativo proprietario, solo lettura personale iniziale, log di azione e risposta minima. Sites deve verificare l'identità autenticata e custodire la credenziale in configurazione server. Budget e spese devono mantenere la valuta per voce. Per i documenti bastano identificativo, titolo e tipo. La fase di scrittura richiede un'autorizzazione distinta, revisione o identificativo dell'operazione e verifica del risultato sul Raspberry prima della conferma in chat. L'accesso professionale richiede una valutazione separata sulla riservatezza.

Un futuro NextDo AI può riusare i servizi server per dati e operazioni. L'assistente nell'app richiede un motore invocato dal server, per esempio OpenAI API con fatturazione separata da Plus oppure un modello locale. Per la voce servono acquisizione esplicita e trascrizione. Un limite di spesa e la separazione fra aree vanno configurati prima di abilitare l'uso reale.
