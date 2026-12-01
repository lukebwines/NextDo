# Collaudo isolato di NextDo Connect

Il laboratorio avvia NextDo nello stesso processo del client di test ASGI e il Worker MCP in Node. Ogni esecuzione crea un database SQLite temporaneo con dati sintetici e credenziali valide soltanto in quella sessione. Il database viene eliminato alla chiusura del collaudo.

Il lanciatore Linux richiede `unshare` e un kernel con namespace utente e rete disponibili. Verifica che il proprio namespace di rete sia distinto e contenga soltanto il loopback, senza rotte IPv4. Il Worker raggiunge NextDo tramite un canale locale su stdin/stdout con origine e percorsi consentiti. Il laboratorio non apre porte, non monta volumi di Home Assistant e non acquisisce configurazione dal Raspberry. Se l'isolamento non è disponibile, l'avvio si interrompe.

## Avvio dal repository

Con Node.js 22 o successivo e Python 3.12 disponibili:

```bash
python -m venv .venv
. .venv/bin/activate
python -m pip install -r nextdo/requirements.txt httpx pytest
bash integrations/nextdo-connect/staging/run.sh
```

L'installazione delle dipendenze precede l'avvio della rete isolata. Eseguire i comandi su una macchina di sviluppo.

## Copertura verificata

- Gli otto strumenti di lettura del Worker interrogano il database di collaudo. Sono verificate la lettura professionale e la negazione per un'identità del Site diversa da quella attesa.
- Tre operazioni personali passano da MCP a una proposta separata: creazione di una scadenza, riprogrammazione di un appuntamento e completamento di un'attività.
- La credenziale di lettura non permette di proporre scritture. Le scritture modificano l'agenda soltanto dopo una conferma con sessione personale sbloccata e protezione CSRF. Una proposta già applicata non si può usare di nuovo.

Il simulatore di scrittura e la conferma automatizzata esistono soltanto nel laboratorio. Per la versione distribuibile restano da realizzare gli strumenti di scrittura nel Worker, l'interfaccia di conferma e il collaudo da un Site privato su un ambiente separato. Il trasporto di questo laboratorio verifica il flusso MCP e API senza una connessione HTTPS esterna.
