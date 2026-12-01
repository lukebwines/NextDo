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

Il laboratorio esercita il Worker distribuibile e le API NextDo. Il trasporto avviene senza socket tramite ASGI.

- Gli otto strumenti di lettura interrogano il database di collaudo. Sono verificate la lettura professionale e la negazione per un’identità del Site diversa da quella attesa.
- Le tre operazioni sono verificate in entrambe le aree: creazione di una scadenza, riprogrammazione di un appuntamento e completamento di un’attività.
- Le proposte espongono i dati correnti e la modifica prevista. L’anteprima lascia intatto il database. Il laboratorio simula il clic dell’utente chiamando la stessa API di conferma della pagina Web NextDo, con sessione sbloccata e CSRF.
- Una credenziale di lettura o dell’area sbagliata non può proporre la scrittura. Il token di conferma è monouso. Le successive consultazioni vedono la modifica appena confermata.

Il namespace di rete senza egress non è raggiungibile da ChatGPT Sites. Per un collaudo remoto vedere le opzioni nel [README dell’integrazione](../README.md).

## Test con HTTPS reale

Su una macchina di sviluppo, dopo l'installazione delle dipendenze, eseguire `python integrations/nextdo-connect/staging/https_lab.py`. Il server è vincolato a 127.0.0.1 su una porta temporanea. Un certificato di collaudo con SAN loopback viene generato in una directory temporanea e aggiunto alla catena di fiducia del solo processo Node tramite NODE_EXTRA_CA_CERTS. Nessuna disattivazione della verifica TLS, nessun servizio esterno, nessuna configurazione di produzione. Il Worker usa fetch reale; anche le richieste di conferma viaggiano su HTTPS. Il test termina il server ed elimina database, chiavi e certificati. La verifica su hosting Sites e il clic nella pagina effettiva restano separati.
