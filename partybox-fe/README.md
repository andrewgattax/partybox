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

## Struttura

```
src/
├── config.ts               API_URL, WS_URL
├── api/
│   ├── types.ts            tipi dei messaggi WS, eventi SSE, ProblemDetail
│   ├── sse.ts              parser text/event-stream su ReadableStream (ignora i commenti :ping)
│   └── signup.ts           POST /api/signup → ProblemError (400/409) oppure eventi SSE
├── hooks/
│   ├── useLiveFeed.ts      WebSocket nativo su /ws, backoff esponenziale 1s→30s, notifiche
│   ├── useSignup.ts        stato del signup, AbortController (Annulla / chiusura pagina)
│   └── useCountdown.ts     countdown verso expires_at, tempo trascorso
└── components/             Leaderboard, StatusPanel, SignupPanel, Notifications, ConnectionBadge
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
