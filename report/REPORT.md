# PartyBox — Project Report

**Edge Computing in the IoT** — December 2026

De Finis Matteo Pio · Gatta Andrea · Montaruli Manuel Luca

## 1. Overview

PartyBox is a breathalyzer game for parties. A guest registers once with an NFC card; from then on
they tap the card on the reader, blow into the sensor, and their result appears on a live
leaderboard shown on a TV.

The system is made of three parts:

- **Box** (Arduino 1, *A1*): NFC card reader, a small display and a status LED.
- **The Gun** (Arduino 2, *A2*): the ethanol sensor to blow into, a small display and a status LED.
- **A laptop** running the server side in four Docker containers: MQTT broker, backend, database
  and web frontend. The operator registers guests and monitors the boards from a dashboard; the
  leaderboard runs in a browser on the TV.

Everything lives in one repository: firmware (`partybox-ard/`), backend (`partybox-be/`), frontend
(`partybox-fe/`), board simulators (`partybox-sim/`) and the Docker Compose file that starts the
server side.

## 2. Requirements

| # | Requirement | Status | Notes |
|---|-------------|--------|-------|
| R1 | The system must be portable and easy to carry around | Satisfied | |
| R2 | The system must run on a rechargeable battery (through USB-C) | Satisfied | |
| R3 | The system must be able to measure the alcohol level of a user's breath | **Not satisfied** | The ethanol sensor does not give reliable readings (§9) |
| R4 | The system has to identify users via NFC cards | Satisfied | Guests are registered from the dashboard and log in by tapping their card |
| R5 | The system has to store the measurements and user identities in a database | Satisfied | MySQL on the laptop |
| R6 | The system must be able to display the measurements on a small display located on the case itself | Satisfied | A1 shows name, result and leaderboard position; A2 guides the breath and shows the result |
| R7 | The system must be able to communicate on a network through a backend to serve data (identities, measurements) and receive requests | **Changed** | The backend runs on a laptop, not on the boards (§3) |
| R8 | The system needs to be confined in a case | **Changed** | Two cases, one per board, plus the laptop |
| R9 | The system must cool passively | Satisfied | |

## 3. Architecture: intended vs. actual

### 3.1 Intended: edge computing only

Our initial design had no external server: the two boards would run everything. A1 identifies the
guest, A2 measures, and the two boards talk to each other directly over a peer-to-peer link (for
example BLE). The system logic, the storage of users and measurements and the network interface
used to serve the data and receive requests would all live on the boards.

```
 ┌────────────────────────────┐    peer-to-peer     ┌────────────────────────────┐
 │ Box (Arduino 1)            │    (e.g. BLE)       │ The Gun (Arduino 2)        │
 │ NFC reader, display, LED   │◄───────────────────►│ sensor, display, LED       │
 └─────────────┬──────────────┘                     └──────────────┬─────────────┘
               └──────────────────────────┬────────────────────────┘
                                          │ logic, storage and network
                                          │ interface on the boards
                                          ▼
                               clients on the network
```

### 3.2 Actual (MVP): fog computing

While building the system we realised that we needed a laptop anyway: guests have to be registered
(name and card), and the operator needs to see what is happening and fix mistakes, all from a
dashboard. Once a laptop was part of the system, it was much easier to move orchestration, storage
and user interface onto it, and to keep the boards as edge devices for sensing and actuation.

The laptop works as a **fog node**: it sits next to the devices, on the same local Wi-Fi network (a
hotspot), and nothing runs in the cloud.

```
  EDGE: sensing and actuation            FOG: orchestration, storage, UI
                                         laptop, 4 Docker containers
 ┌────────────────────────────┐         ┌──────────────────────────────────┐
 │ Box (Arduino 1)            │  MQTT   │ MQTT broker (Mosquitto)          │
 │ NFC reader, display, LED   │◄───────►│        ▲                         │
 └────────────────────────────┘  Wi-Fi  │        ▼                         │
 ┌────────────────────────────┐         │ Backend (Spring Boot) ◄─► MySQL  │
 │ The Gun (Arduino 2)        │◄───────►│ state machine, logic             │
 │ sensor, display, LED       │         │                                  │
 └────────────────────────────┘         │ Frontend (React)                 │
                                        └────────────────┬─────────────────┘
                                                         │ WebSocket, SSE, REST
                                        ┌────────────────┴─────────────────┐
                                        │ TV: live leaderboard             │
                                        │ laptop: operator dashboard       │
                                        └──────────────────────────────────┘
```

- The boards connect over Wi-Fi to the MQTT broker and only speak MQTT (§5).
- The **backend** (Java, Spring Boot) is the single source of truth: it owns the state machine
  (§4), talks to the boards through the broker, stores users and measurements in MySQL and pushes
  live updates to the browsers over a WebSocket (registrations use an SSE stream, the rest is REST).
- The **frontend** (React) has two pages on the same live feed: the leaderboard for the TV and the
  dashboard for the operator (registration, state of the two boards, activity log, user management).
- A single `docker compose up` starts the four containers.

What still runs at the edge:

- A2 samples its sensor ten times per second, filters the signal, decides when a valid breath
  happened and sends a single number: raw samples never leave the board.
- A1 polls the NFC reader, ignores a card left on the reader, formats the card ID and sends one
  message per tap.
- Both boards drive their LED and display from the state they receive, handle connection problems
  on their own, run a hardware watchdog and declare whether they are online (§5).

## 4. The system as a state machine

The backend is the only component that decides. At any moment the whole system is in one **phase**:

| Phase | Meaning |
|-------|---------|
| `IDLE` | Both boards online and the sensor ready: a card tap starts a measurement |
| `WARMUP` | Both boards online, but the sensor is still warming up: only new registrations are accepted |
| `OFFLINE` | At least one board is offline (or was never heard from): no measurements; registrations only if the reader is online |
| `SIGNUP` | Waiting for the card of a guest being registered from the dashboard (30 s timeout) |
| `MEASURING` | Waiting for the breath result of a guest (30 s timeout) |

`IDLE`, `WARMUP` and `OFFLINE` are the **resting** phases (no operation in progress). Which one
applies is decided by the presence of the boards (§5), in order of priority: `OFFLINE`, then
`WARMUP`, then `IDLE`. The backend starts in `OFFLINE` and stays there until it hears from both
boards.

```
 ┌───────── resting phases, chosen by the presence of the boards ──────────┐
 │                                                                         │
 │   OFFLINE  ◄────►  WARMUP  ◄────►  IDLE                                 │
 │   a board is off   sensor heating  both boards ready                    │
 │                                                                         │
 └──────────┬───────────────────────────────────────┬──────────────────────┘
            │ registration from the dashboard       │ registered card tapped
            │ (any resting phase, reader online)    │ (only from IDLE)
            ▼                                       ▼
         SIGNUP                                  MEASURING
         waiting for the card (30 s)             waiting for the breath (30 s)
            │                                       │
            │ registered, error,                    │ saved, invalid value
            │ timeout or cancelled                  │ or timeout
            ▼                                       ▼
         back to the resting phase that holds at that moment
```

A few rules keep the state machine consistent:

- **Atomic transitions**: every transition is a check-and-set under a lock, so two cards tapped at
  the same time cannot start two measurements.
- **Request ids and timeouts**: every registration and measurement gets a `request_id` and a 30 s
  timeout. Late or duplicated messages (a result arriving after the timeout, a card tapped after the
  registration expired) carry an old id and are discarded.
- **Operations are not interrupted**: if a board goes offline during a registration or a
  measurement, the operation goes on; when it ends, the system returns to the resting phase that
  holds at that moment.
- **Every transition is published**: to the boards as a status (§5) and to the browsers as a
  `status` message.

The boards do not see the phases directly: each one receives its own status.

| Backend phase | Status of A1 (reader) | Status of A2 (sensor) |
|---------------|-----------------------|-----------------------|
| `IDLE`, `WARMUP`, `OFFLINE` | `IDLE` | `IDLE` |
| `SIGNUP` | `SIGNUP` (guest name, seconds left) | `IDLE` |
| `MEASURING` | `BUSY` (name of who is blowing) | `MEASURING` (name) |

Each board also has **local states** that the backend does not know about: `BOOT`,
`WIFI_CONNECTING`, `MQTT_CONNECTING`, `WAITING_STATUS` (connected, no status received yet) and, on
A2 only, `WARMUP`. Connection states take precedence over the status from the backend, because
without a broker the last status received may be stale.

**A measurement, step by step.**

1. A guest taps their card: A1 publishes the card ID.
2. The backend finds the user and moves from `IDLE` to `MEASURING`: A1 gets the status `BUSY`, A2
   the status `MEASURING`; A1 receives the outcome `OK` with the guest's name, A2 the measurement
   request with the name and the seconds available.
3. The guest blows; A2 detects a valid breath and publishes its peak value.
4. The backend saves the measurement, goes back to `IDLE`, sends the result to both boards (mg/L,
   plus the leaderboard position for A1) and pushes the new leaderboard to the browsers.

Without a valid result within 30 s the backend goes back to rest anyway and reports the failure to
the boards and to the browsers.

**A registration** works the same way: the operator types the guest's name in the dashboard, the
system moves to `SIGNUP` and A1 turns blue showing the name; the guest taps a new card, A1 publishes
its ID together with the `request_id`, and the backend creates the user. The dashboard follows the
outcome on an SSE stream; the registration can be cancelled and expires after 30 s.

## 5. Event handling with MQTT

All the communication between the boards and the backend is MQTT with JSON payloads (topic prefix
`alcolbox/`):

| Topic | Direction | Retained | Content |
|-------|-----------|----------|---------|
| `nfc/scan` | A1 → backend | no | ID of the tapped card (login) |
| `nfc/signup` | A1 → backend | no | ID of the card + `request_id` of the ongoing registration |
| `nfc/status` | backend → A1 | yes | `IDLE` · `SIGNUP` (name, seconds left) · `BUSY` (name) |
| `nfc/feedback` | backend → A1 | no | one outcome: `OK`, `REGISTERED`, `CANCELLED`, `MEASURED` (mg/L, position), `ERROR` (reason), `BUSY` |
| `measure/request` | backend → A2 | no | user, `request_id`, name, seconds available |
| `measure/result` | A2 → backend | no | `request_id`, peak value, baseline |
| `sensor/status` | backend → A2 | yes | `IDLE` · `MEASURING` (name) |
| `sensor/feedback` | backend → A2 | no | `MEASURED` (name, mg/L) · `ERROR` |
| `nfc/online`, `sensor/online` | A1/A2 → backend | yes | presence, also used as Last Will (see the box below) |

The contract is written down in a shared specification that firmware, backend and simulators all
follow; when it had to change, the specification was updated first.

**States and events are two different kinds of message.**

- A **status** describes the state a board must be in, and is published *retained*: the broker keeps
  the last one and delivers it immediately to whoever subscribes. A board that reboots or reconnects
  is realigned at once, and the backend republishes all statuses when it starts, overwriting stale
  ones. During a registration the `SIGNUP` status is republished every 5 s with the seconds left, so
  a reconnecting A1 shows the right countdown.
- A **feedback** is an event: one message per outcome, *not retained*, shown for a short time (LED
  blinks, a screen on the display) before the board goes back to its status. Every outcome has its
  own feedback: a board never infers an outcome from the order in which statuses and feedbacks
  arrive, since that order is not guaranteed. A cancelled registration, for example, is the
  feedback `CANCELLED`, not "`SIGNUP` followed by `IDLE`".

**Nobody waits forever.** If A2 is stuck or switched off during a measurement, the backend times
out after 30 s and tells everyone. If the backend goes down, A2 stops at its own deadline and, with
no feedback within 5 s, closes the measurement by itself (red blinks). A1 shows "no answer from the
server" when a tap gets no feedback within 3 s.

**Events inside the backend.** The same style continues in the backend: each incoming topic has a
handler that parses the message and calls a service; services publish domain events (measurement
started, completed or failed, registration completed, …), and separate listeners translate them into
MQTT messages for the boards, WebSocket messages for the browsers or SSE events for the
registration stream. Services know nothing about the protocols.

> **Box — Last Will and Testament on the Arduinos**
>
> The backend must know whether each board is on: a measurement cannot start with the sensor off,
> and the dashboard shows the state of both boards. A board that loses power cannot say goodbye, so
> we use MQTT's *Last Will and Testament*:
>
> 1. When it connects, each board leaves the broker a "last will": the message `{"online": false}`,
>    retained, QoS 1, on its presence topic (`nfc/online` or `sensor/online`).
> 2. Right after connecting it publishes `{"online": true}` on the same topic, retained. A2 adds
>    `"ready": false` while the sensor warms up and `"ready": true` afterwards.
> 3. If the board disappears (power off, crash, Wi-Fi lost), the broker stops hearing from it and
>    publishes the last will on its behalf. With a keep-alive of 6 s the broker gives up after
>    1.5 × 6 s, so a board is seen offline within about 9 s.
> 4. On an orderly shutdown (serial command `shutdown` on A1) the board publishes
>    `{"online": false}` itself before disconnecting.
>
> Since presence messages are retained, the backend learns the state of the boards even when it
> starts after them. It turns presence into the resting phase (`OFFLINE`, `WARMUP`, `IDLE`) and
> forwards it to the dashboard. The simulators (§10) use the same mechanism, so stopping a simulator
> looks exactly like unplugging a board.

## 6. Status LED

Each board has an RGB LED that tells, at a glance, what it is doing. The model is deliberately
simple:

- the LED **always breathes**: its brightness oscillates smoothly between 100% and 60% of the colour,
  with a 2 s period;
- every **state** has its own **colour**, different from the other states of the same board;
- an **outcome** (an event) is **3 fast blinks** of its colour (125 ms on, 125 ms off, 750 ms in
  total), after which the LED goes back to the colour of the state;
- a state change during the blinks does not interrupt them, it only changes the colour reached
  afterwards. This is what makes the order of statuses and feedbacks irrelevant (§5).

**States** (colour as long as the board stays in the state):

| State | Box (A1) | The Gun (A2) |
|-------|----------|--------------|
| `BOOT` | white | white |
| `WIFI_CONNECTING` | red | red |
| `MQTT_CONNECTING` | orange | orange |
| `WAITING_STATUS` | cyan | cyan |
| `WARMUP` (sensor warming up) | — | violet |
| `IDLE` (ready) | green | green |
| `SIGNUP` (tap the card to register) | blue | — |
| `BUSY` (a measurement is in progress on A2) | yellow | — |
| `MEASURING`, waiting for the breath ("blow!") | — | blue |
| `MEASURING`, breath in progress | — | orange |

**Outcomes** (3 blinks, then back to the state's colour):

| Outcome | Box (A1) | The Gun (A2) |
|---------|----------|--------------|
| Login accepted, card registered, measurement completed | green | green (measurement completed) |
| Error: unknown card, card already registered, registration expired, measurement failed, sensor not ready | red | red (measurement failed) |
| No answer from the backend, or card tapped while disconnected | red | red (no outcome after a measurement) |
| System busy (card tapped during a measurement) | orange | — |
| Registration cancelled | no blinks, back to green | — |

Seen from outside: when the system is ready both LEDs are green; during a registration A1 is blue;
during a measurement A1 is yellow while A2 is blue and turns orange as soon as the guest is blowing
hard enough, then both blink green (or red) and go back to green. While the sensor warms up A2 is
violet.

## 7. Threads

The boards run the Arduino framework on top of Mbed OS, which provides a real-time OS with threads,
mutexes, event flags and message queues. We used them where the single Arduino `loop()` was not
enough.

### 7.1 The LED on its own thread

The LED is always animated: breathing means updating its PWM about 50 times per second, and an
outcome is a sequence of 125 ms blinks. Driving this from `loop()` has two problems:

- the animation would force `loop()` to come back every 20 ms, or block it with delays during the
  blinks;
- `loop()` is regularly blocked for seconds: a Wi-Fi connection attempt scans the networks and waits
  up to 8 s, an MQTT connection attempt up to 5 s. Exactly when the LED should say "connecting", the
  animation would freeze.

So the LED library runs the animation on a **dedicated thread**. `loop()` only calls
`setColor(state)` or `setColor(state, outcome)`; the thread reads the requested colour under a mutex,
computes the brightness, writes the PWM pins and sleeps until the next step, or until `setColor()`
wakes it up through an event flag. It is the only code that touches the LED pins, and it sleeps
almost all the time.

**A lesson on priorities.** In the first version the LED thread ran below normal priority. As soon as
a board connected to the broker, the LED froze on orange: with a TCP socket open, a networking thread
of the Arduino core (normal priority) never sleeps and yields only to threads of the same priority,
so a lower-priority thread never runs again. Raising the LED thread above normal fixed it; since the
thread sleeps almost all the time, it takes no CPU from the rest.

### 7.2 The NFC reader on its own thread (A1)

When no card is present, each poll of the NFC reader blocks the caller for about 110 ms. Called from
`loop()`, it kept `loop()` blocked 83% of the time (about 8 iterations per second) and delayed MQTT
messages, display updates and serial commands by the same amount. Now a dedicated thread polls the
reader and hands its events (card read, reader found, reader lost) to `loop()` through a **mail
queue**, with the card ID copied into the message; an iteration of `loop()` now takes about 140 µs.

No state is shared between threads: the LED thread receives its colour under a mutex and the reader
thread sends copies through the queue.

The hardware watchdog is refreshed by `loop()`, so it would not notice a stuck reader thread (for
example a hung bus): the board would keep showing "ready" while ignoring cards. For this reason
`loop()` also checks how long ago the reader thread completed an iteration, and reboots the board if
it has been stuck for more than 20 s.

### 7.3 What stays in `loop()`

Wi-Fi and MQTT stay in `loop()` on purpose. Connection attempts only block when the network is
missing, when there is nothing else to do but show "connecting"; and the MQTT callbacks update the
state machine of the board, so moving them to another thread would mean synchronising the whole state
machine and watching one more thread, for no gain. On A2 the only extra thread is the LED: sampling
the sensor is non-blocking (driven by `millis()`) and does not need one.

For the same reason we left the second core of the board unused: Wi-Fi is only available on the main
core, the main core is idle most of the time, and using the second one would have meant a separate
firmware plus inter-core communication with nothing to gain.

### 7.4 Concurrency in the backend

The backend receives work from many threads at once: MQTT messages, HTTP requests from the
dashboard, the timers of the 30 s timeouts, WebSocket sends. The state machine copes with this with
atomic transitions under a lock (a test checks that, with many threads trying to start a measurement
together, exactly one succeeds), timeouts that do nothing if their `request_id` is no longer the
current one (a result and a timeout racing each other), events published outside the critical
section, and WebSocket sessions wrapped so that a slow browser cannot block the others. The retained
status sent to the boards is always read from the current state rather than from the event that
triggered it: two quick transitions can be delivered in the opposite order, and this way the last
retained status on the broker is always the true one.

## 8. Shared libraries

The two firmwares need several identical pieces: a status LED that behaves the same way, Wi-Fi and
MQTT with Last Will and presence, a hardware watchdog. Instead of copying code between the two
PlatformIO projects we wrote small C++ libraries in `partybox-ard/lib/`, included by both projects
(`lib_extra_dirs = ../lib` in their `platformio.ini`).

| Library | Used by | Purpose |
|---------|---------|---------|
| `StatusLed` | A1, A2, hardware test project | RGB LED: breathing, one colour per state, 3-blink outcomes, animation thread (§6, §7.1) |
| `NetLink` | A1, A2 | `WifiLink`: one Wi-Fi connection attempt with a timeout. `MqttLink`: Last Will, connection, subscriptions, presence, publishing, orderly shutdown |
| `HwWatchdog` | A1, A2 | Hardware watchdog: reboots the board if `loop()` stops |
| `LedConsole` | tests only | Serial commands to try the LED by hand |

Code used by one board only lives in that project: `NfcReader` and `OledDisplay` for A1,
`EthDisplay` for A2.

The libraries follow three rules:

- **No pins, timings or topics inside.** Each project passes them through a `Config` structure filled
  from its own `config.h`, so the same `StatusLed` drives the LED of both boards.
- **No policy inside.** `MqttLink`, for example, makes one connection attempt and returns: the
  firmware decides when to retry and what to show in the meantime.
- **No knowledge of the application.** `NfcReader` knows nothing about MQTT or the display: it only
  returns events.

The result is that a fix is made once for both boards (the LED priority problem of §7.1 is an
example), and the two boards behave identically where they should: presence, Last Will and LED.

## 9. The ethanol sensor

### 9.1 How a measurement should work

The sensor is analog: A2 reads a voltage in mV, which should rise with the ethanol in the breath.
The sensor needs about five minutes to warm up after power-on, so A2 starts in the `WARMUP` state (violet
LED) and declares itself "not ready" in its presence message; meanwhile the system is in the `WARMUP`
phase and logins are refused with a "sensor not ready" error, while registrations still work.

**Baseline decisions.** To recognise a breath, the reading has to be compared with a reference level
in clean air, the *baseline*. A fixed baseline turned out to be impossible, because the output with
nobody blowing kept changing (§9.3). We therefore made it relative and periodic:

- while idle, A2 averages 16 samples in clean air every minute (the first one right after the
  warm-up). The baseline is never read during the warm-up or a measurement;
- during a measurement A2 samples ten times per second and smooths the signal with a moving average
  of 8 samples. A breath is valid when the average stays above **baseline + 150 mV for 3 s in a row**;
  if it drops below the threshold, the count starts again;
- the result is the peak of the average during that breath, sent together with the baseline (stored
  next to each measurement, for a future calibration);
- with no valid breath within 30 s A2 sends nothing and the measurement fails: a "clean air" value on
  the leaderboard would be wrong.

The backend converts the raw value into mg/L with a placeholder formula that has never been
calibrated. Before this design, the first firmware simply sampled for a fixed window after a
countdown and sent the maximum.

### 9.2 The experiment

Even with a relative baseline, the readings on the real sensor made no sense, so we ran a dedicated
experiment (branch `esperimento/raw-log`):

- **a minimal firmware** for A2 (`src/raw_logger.cpp`) that only prints the raw value in mV ten times
  per second: no Wi-Fi, MQTT, LED or display that could interfere;
- **a Python logger** (`tools/raw_logger.py`) that reads the serial port and writes every value to a
  CSV file with a timestamp. While logging, keys mark the start and end of each breath: `A`/`S` for a
  person who had been drinking (*blowing* in the plots), `D`/`F` for a sober person (*fresh air* in
  the plots), so the events land in the CSV next to the samples;
- **Python analysis scripts** (`tools/analysis/`): statistics over time, values around each event,
  noise and drift, detection of abrupt steps, plots, and a *replay* of the firmware's breath detection
  on the recorded data.

We recorded two sessions with the same setup: about 35 minutes (21,287 samples, no gaps) with 4
breaths of a person who had been drinking and 3 of a sober person, then about 6 minutes with 2 more
breaths of a person who had been drinking.

### 9.3 What the data shows

![Session 1: the whole log](img/sensor-overview.png)

*Figure 1 — Session 1 (about 35 minutes). Grey: raw samples at 10 Hz; black: 1 s moving average
(its drops at the very beginning and at the very end are artifacts of the averaging at the edges of
the data). Red: breaths of a person who had been drinking; blue: breaths of a sober person; orange
dashed lines: abrupt steps of the signal within less than a second.*

![Session 1: zoom on every event](img/sensor-events.png)

*Figure 2 — Zoom on each breath (from 30 s before its start to 60 s after its end) and, bottom
right, on the two jumps with no event marked. Same colours as Figure 1; the final drop in the
"blowing @ 2088s" panel is the same edge artifact (end of the log).*

- **There is no stable baseline.** With no breath marked, the output ranged from about 80 mV to about
  1,500 mV. Slow drift (7–20 mV per minute in the quiet stretches) could be followed by a baseline
  taken every minute, but at about 25 and 34 minutes the signal **jumped by +400 and +600 mV within a
  second** with no event marked, and stayed high for minutes. We do not know the cause; we believe it
  is an electrical problem in the sensor or in its wiring.
- **Breaths with alcohol do not give a consistent response.** Over the two sessions, the person who
  had been drinking blew six times. Only once was there a clear rise (+590 mV), and it came at the
  end of a 7 s breath, after a dip during it; then the signal took several minutes to come back down.
  Two breaths gave about +100 mV, one a dip of about 70 mV, and in the second session both breaths
  made the value **drop** (by about 100 and 40 mV) instead of rising.
- **Sober breaths are not neutral either.** One gave a short spike of about +140 mV, and one made the
  value fall by more than 1,000 mV, from about 1,530 to about 450 mV.
- **Noise is not the problem.** After removing the slow trend, the sample-to-sample noise is about
  10 mV (standard deviation), about 5 mV after the moving average: far below the 150 mV threshold.
  What breaks the measurement are the jumps and the inconsistent response, which no filter can fix.

**Replaying the firmware.** Running the breath-detection logic of the firmware offline on the
recorded data (8-sample moving average, baseline from 16 samples taken about 20 s before, threshold
+150 mV held for 3 s, 30 s timeout):

| Case | Breaths | Accepted as a valid measurement |
|------|---------|---------------------------------|
| Person who had been drinking (both sessions) | 6 | 1 (+561 mV over the baseline) |
| Sober person | 3 | 1 (+221 mV: a sober guest would have scored) |
| The two jumps with no event marked, had a measurement been running | 2 | 2 (+599 and +691 mV) |

### 9.4 Conclusion

With this behaviour no threshold, fixed or relative, can tell a breath with alcohol from a sober one
or from the sensor's own jumps. R3 is therefore not satisfied: the measurement chain works from end to
end (firmware, MQTT contract, backend, leaderboard), but the value it carries is not meaningful.

## 10. Simulators

The backend and the dashboard were developed before the firmware implemented the MQTT contract. To
work without the boards we wrote two command-line simulators in JavaScript (Node.js with the `mqtt`
library), one per board, that behave like the real boards according to the contract:

- **reader** (A1): follows the retained status and, when a card is "tapped" (`scan <id>`, or
  `random` for an unknown card), publishes on `nfc/scan` or, during a registration, on `nfc/signup`
  with the `request_id`. Without a connection or a status the card is ignored, as on the real board;
- **sensor** (A2): goes through the warm-up (`ready: false`, then `true`); on a measurement request
  it simulates sampling, moving average and the 3 s breath above the threshold, then publishes the
  peak (random or set with `value <mV>`) together with a baseline.

Both declare their presence with a Last Will, so stopping a simulator shows the board as offline in
the dashboard. Every state change is logged with the colour the real LED would show and, for the
reader, the screen the display would show: the LED and display logic could be checked before the
hardware was ready.

The sensor simulator also has **failure modes**, to test the backend on demand:

| Mode | Behaviour | Expected result |
|------|-----------|-----------------|
| `normal` | valid breath | measurement saved |
| `noreply` | valid breath, but no result sent | backend timeout after 30 s, error |
| `invalid` | out-of-range value | value rejected, error |
| `noblow` | the guest never blows | backend timeout, error |
| `short` | breaths too short (1.5 s) | backend timeout, error |

The simulators made development easier in general: the whole flow (registration, login,
measurement, leaderboard) can run on a laptop with no hardware, and the rare cases (timeouts, invalid
values, a board going offline) can be reproduced at will. Whenever the contract changed, the
simulators changed with it.

## 11. Future work

The main open point is the measurement itself (R3). We bought a commercial breathalyzer and we are
examining its mainboard, looking for a debug serial port we could connect to. If the measurement is
available there, the `ethsensor` firmware (A2) would read the value from the breathalyzer instead of
from our sensor. Since A2 already hides the measurement behind the MQTT contract, the change would be
mostly confined to its firmware (and to the conversion of the value in the backend): state machine,
LEDs, displays and leaderboard would stay as they are.

Other open points from our specifications:

- calibrating the conversion from the raw value to mg/L, which is currently a placeholder;
- authentication for the management functions of the dashboard: for now anyone on the local network
  can modify or delete the data;
- MQTT security (credentials, TLS): the broker currently accepts anonymous clients on the local
  network;
- a deployment outside the local network.
