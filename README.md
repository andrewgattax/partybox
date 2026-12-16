# Partybox

Etilometro IoT con classifica live. Ci si registra con una card NFC, la si appoggia sul lettore,
si soffia nel sensore e il valore compare subito nella leaderboard web.

| Cartella | Cosa |
|----------|------|
| `partybox-ard/` | Firmware Arduino (Portenta H7): `nfcscanner` (lettore NFC) e `ethsensor` (sensore etanolo) |
| `partybox-be/` | Backend Spring Boot: login con la card, misure, classifica |
| `partybox-fe/` | Frontend React: `/leaderboard` per il TV, `/dashboard` per l'operatore |
| `partybox-sim/` | Simulatori CLI degli Arduino, per provare tutto senza hardware |

Gli Arduino parlano col backend via MQTT, il frontend via WebSocket e SSE. Specifiche complete in
[`PROJECT_SPECS.md`](PROJECT_SPECS.md).

## Avvio

Serve Docker.

```bash
docker compose up -d --build --wait
```

- Classifica (TV): http://localhost:5173/leaderboard — tasto `T` per provare l'annuncio del nuovo primo
- Dashboard (operatore): http://localhost:5173/dashboard
- Presentazione: http://localhost:5173/presentation — tasti `D` e `L` per passare a dashboard e classifica
- Su ogni pagina il tasto `F` mette o toglie lo schermo intero
- Backend: http://localhost:8080 (`/actuator/health`)
- Broker MQTT: `localhost:1883` · MySQL: `localhost:3306`

Stop: `docker compose down`. I dati restano in `docker/`.

## Provare senza Arduino

In due terminali:

```bash
npm --prefix partybox-sim install
npm --prefix partybox-sim run reader   # lettore NFC
npm --prefix partybox-sim run sensor   # etilometro
```

1. **Registrazione**: compila il form nella dashboard, poi nel reader `scan 04C0FFEE`.
2. **Misura**: nel reader `scan 04C0FFEE` di nuovo; il sensore risponde in ~3 s e la classifica si aggiorna.

## Firmware

```bash
cp partybox-ard/ethsensor/include/config.example.h partybox-ard/ethsensor/include/config.h   # WiFi e broker
pio run -d partybox-ard/ethsensor -t upload
```
