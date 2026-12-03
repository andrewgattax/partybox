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

`VITE_API_URL` (default `http://localhost:8080`): base per REST/SSE; il WebSocket usa lo stesso host
con schema `ws`/`wss` (`<VITE_API_URL>/ws`). Per sovrascriverlo creare `.env.local` (vedi `.env.example`).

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
  pagina, smontaggio) chiude la connessione; il BE se ne accorge al primo heartbeat fallito (~5–10 s)
  e torna `IDLE`.
- Lo status `MEASURING` contiene solo `user_id`: il nome viene da `measure_started` o dalla leaderboard.

## Test manuale con dispositivi simulati

```bash
# login + misura
docker exec partybox-mosquitto mosquitto_pub -t alcolbox/nfc/scan -m '{"uid":"04A1B2C3"}'
docker exec partybox-mosquitto mosquitto_pub -t alcolbox/measure/result \
  -m '{"user_id":1,"request_id":"<da alcolbox/measure/request>","value_mv":1234}'
# signup: request_id dallo status retained di A1
docker exec partybox-mosquitto mosquitto_sub -t alcolbox/nfc/status -C 1
docker exec partybox-mosquitto mosquitto_pub -t alcolbox/nfc/signup -m '{"uid":"04A1B2C3","request_id":"<uuid>"}'
```
