# partybox-fe

Frontend dell'etilometro IoT: leaderboard live e registrazione card. React 19 + Vite + TypeScript,
nessuna libreria oltre a React. Contratti in `../PROJECT_SPECS.md` (§3.2, §5b–5d).

## Comandi

```bash
npm install
npm run dev     # http://localhost:5173 (origine ammessa dal CORS del BE)
npm run build   # tsc + vite build in dist/
npm run lint    # oxlint
```

Il backend deve essere avviato (`../partybox-be`, vedi `../CLAUDE.md`).

## Configurazione

`VITE_API_URL`: base per REST/SSE; il WebSocket usa lo stesso host con schema `ws`/`wss`
(`<VITE_API_URL>/ws`). Se vuoto (default) il FE usa lo stesso host da cui è stata caricata la pagina,
porta 8080: funziona anche aprendo il FE da un altro PC della rete. Impostarlo (`.env.local` o build arg)
solo se il backend è su un'altra macchina o porta.

## Pagine

Valori calcolati dal backend: sul TV solo **mg/l**; in dashboard mg/l e **percentuale 0–100** (0 sobrio,
100 coma etilico). I mV grezzi restano solo nel tooltip della dashboard.

- **`/leaderboard`** — TV sopra il DJ. Tabellone viola a celle inclinate: top 10 in due tabelle da 5
  (posizione, giocatore, mg/l), posti liberi con "—", primi tre in oro/argento/bronzo con shimmer.
  La barra 0–100 è pronta in `Meter.tsx` ma per ora non è mostrata.
  Quando cambia il primo in classifica parte l'annuncio a tutto schermo *TOP DESIGNATED DRIVER*
  (suspense, nome che gira come una slot machine, rivelazione con valore e coriandoli, ~11 s).
  L'annuncio suona `public/designateddriver.mp3` dal primo istante. I browser bloccano l'audio finché
  nessuno ha interagito con la pagina: in quel caso compare l'avviso "Clicca o premi un tasto per attivare
  l'audio", e basta un click o un tasto una volta dopo aver aperto la pagina. Per un TV senza tastiera:
  Chrome con `--autoplay-policy=no-user-gesture-required` (o in modalità kiosk) non chiede nulla.
  Premere **`T`** sulla pagina per provare l'annuncio con il primo attuale.
- **`/dashboard/users`** — tab Utenti: elenco con ricerca, modifica del nome, eliminazione, reset di tutte le
  misure o di tutte le registrazioni (pulsanti con conferma a doppio click, disattivi durante misura o signup).
- **`/dashboard`** — portatile dell'operatore, nello stesso stile del tabellone (viola a fasce diagonali,
  Poppins, celle inclinate con il gradino, accenti oro), più contenuto. Pannello "Stato del sistema" colorato come il LED
  (verde pronto, viola riscaldamento del sensore, rosso Arduino offline, blu registrazione, giallo misura,
  grigio se la dashboard non è connessa al BE; in `WARMUP` e con il solo etilometro offline si accettano solo
  nuove registrazioni; con il lettore NFC offline il tasto Registrati è disabilitato; le eliminazioni restano
  attive), registrazione utenti, stato in tempo reale dei due Arduino
  (online/offline, stato comandato dal BE, colore teorico del LED, ultimo evento), log di registrazioni
  e misure, classifica compatta (il tabellone in miniatura, primi tre in oro/argento/bronzo).
- **`/presentation`** — sfondo per presentare il progetto: titolo PARTYBOX in oro nello stile del tabellone,
  statico con poche animazioni in loop. Tasti **`D`** e **`L`** per passare subito a dashboard e classifica, restando a schermo intero.

Su tutte le pagine il tasto **`F`** mette o toglie lo schermo intero (non mentre si scrive in un campo).

## Struttura

```
src/
├── App.tsx                 scelta della pagina in base al percorso
├── router.ts               router minimale su History API
├── config.ts               API_URL, WS_URL
├── api/
│   ├── types.ts            tipi dei messaggi WS, eventi SSE, storico, ProblemDetail
│   ├── sse.ts              parser text/event-stream su ReadableStream (ignora i commenti :ping)
│   ├── signup.ts           POST /api/signup (+ cancel) → ProblemError (400/409) oppure eventi SSE
│   └── activity.ts         GET /api/activity (storico per i log)
├── hooks/
│   ├── useLiveFeed.ts      WebSocket nativo su /ws, backoff 1s→30s, presenza Arduino, subscribe()
│   ├── useActivity.ts      log della dashboard: storico + eventi live
│   ├── useSignup.ts        stato del signup, annullamento esplicito
│   └── useCountdown.ts     countdown verso expires_at, tempo trascorso
├── pages/                  LeaderboardPage, DashboardPage
├── components/
│   ├── leaderboard/        TopTakeover, Confetti, CountUp, useFlip (animazioni FLIP)
│   ├── dashboard/          DeviceMonitor, ActivityLog, MiniLeaderboard
│   ├── SignupPanel.tsx     form di registrazione (usato dalla dashboard)
│   └── ConnectionBadge.tsx
└── styles/                 leaderboard.css (TV), dashboard.css (operatore), presentation.css
```

Note:
- Il signup usa `fetch` + `ReadableStream`, non `EventSource` (solo GET). Annullare (bottone, chiusura
  pagina, smontaggio) chiama `POST /api/signup/{request_id}/cancel` (`sendBeacon` a pagina in chiusura):
  il BE torna subito `IDLE`. Poi chiude lo stream.
- Lo status `MEASURING` contiene solo `user_id`: il nome viene da `measure_started` o dalla leaderboard.

## Test manuale con dispositivi simulati

I simulatori degli Arduino stanno in `../partybox-sim` (vedi il suo README), da lanciare in due terminali:

```bash
npm --prefix ../partybox-sim run reader   # A1: `scan <uid>`, `random` (card sconosciuta)
npm --prefix ../partybox-sim run sensor   # A2: `value <mV>`, `mode noreply|invalid|slow`
```

- Signup: compilare il form nel FE, poi `scan <uid>` nel reader (usa da solo il `request_id` corrente).
- Misura: `scan <uid>` di una card registrata; il sensore risponde dopo ~3 s.
- `measure_failed`: `mode noreply` (timeout) o `mode invalid` (`invalid_value`).

In alternativa, a mano con `mosquitto_pub` nel container `partybox-mosquitto` (topic in `PROJECT_SPECS.md` §5).
