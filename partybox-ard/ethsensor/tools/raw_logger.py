#!/usr/bin/env python3
"""Logger dell'esperimento sul sensore di A2 (branch esperimento/raw-log).

Si aggancia al seriale di A2 con `pio device monitor` (ambiente `raw` di platformio.ini: il firmware
stampa solo il valore grezzo in mV, un numero per riga) e salva ogni valore in un CSV.

Eventi da tastiera, senza invio; finiscono nella riga del prossimo valore letto:
    A  start_blowing   ho iniziato a soffiare
    S  end_blowing     ho finito
    D  start_fresh     ho iniziato a soffiare aria pulita
    F  end_fresh       ho finito aria pulita
Ctrl+C ferma e salva (il CSV è comunque scritto riga per riga).

Uso (dalla cartella partybox-ard/ethsensor, dopo `pio run -e raw -t upload`):
    python3 tools/raw_logger.py [--port /dev/cu.usbmodemXXXX] [--out file.csv]

Colonne del CSV: time (ora locale ISO, ms), t_s (secondi dall'avvio del log), raw_mv, events
(eventi premuti dopo il valore precedente, separati da ';').
"""

import argparse
import csv
import datetime as dt
import os
import pty
import select
import shutil
import subprocess
import sys
import termios
import time
import tty
from pathlib import Path

EVENTS = {
    "a": "start_blowing",
    "s": "end_blowing",
    "d": "start_fresh",
    "f": "end_fresh",
}

PROJECT = Path(__file__).resolve().parent.parent  # partybox-ard/ethsensor


def find_pio() -> str:
    pio = shutil.which("pio")
    if pio:
        return pio
    candidate = Path.home() / ".platformio" / "penv" / "bin" / "pio"
    if candidate.exists():
        return str(candidate)
    sys.exit("pio non trovato: aggiungi ~/.platformio/penv/bin al PATH (vedi partybox-ard/PIO.md)")


def main() -> int:
    parser = argparse.ArgumentParser(description="Log CSV del valore grezzo di A2 con eventi da tastiera")
    parser.add_argument("--port", help="porta seriale (default: la sceglie pio)")
    parser.add_argument("--out", help="file CSV (default: logs/a2_raw_<data>_<ora>.csv)")
    args = parser.parse_args()

    started = dt.datetime.now()
    out = Path(args.out) if args.out else PROJECT / "logs" / f"a2_raw_{started:%Y%m%d_%H%M%S}.csv"
    out.parent.mkdir(parents=True, exist_ok=True)

    cmd = [find_pio(), "device", "monitor", "-d", str(PROJECT), "-e", "raw", "--quiet"]
    if args.port:
        cmd += ["--port", args.port]

    # pio device monitor vuole un terminale vero: gli si dà uno pseudo-terminale, così la tastiera
    # resta a questo script. Sessione propria: il Ctrl+C lo gestisce lo script, non pio.
    master, slave = pty.openpty()
    tty.setraw(slave)
    proc = subprocess.Popen(cmd, stdin=slave, stdout=slave, stderr=slave, start_new_session=True, close_fds=True)
    os.close(slave)

    stdin_fd = sys.stdin.fileno()
    interactive = sys.stdin.isatty()
    old_term = termios.tcgetattr(stdin_fd) if interactive else None
    if interactive:
        tty.setcbreak(stdin_fd)  # un tasto alla volta, senza invio; Ctrl+C resta un SIGINT

    print(f"Log in {out}")
    print("Tasti: A start_blowing · S end_blowing · D start_fresh · F end_fresh · Ctrl+C per fermare")
    print(f"Avvio di: {' '.join(cmd)}\n")

    t0 = time.monotonic()
    rows = 0
    pending: list[str] = []
    counts = {name: 0 for name in EVENTS.values()}
    last_value = "—"
    last_event = "—"
    buffer = ""

    def status_line() -> None:
        sys.stdout.write(f"\r\x1b[K{last_value:>5} mV · righe {rows} · ultimo evento {last_event}"
                         + (f" · in attesa: {';'.join(pending)}" if pending else ""))
        sys.stdout.flush()

    def write_row(writer, raw_mv: str) -> None:
        nonlocal rows
        now = dt.datetime.now()
        writer.writerow([now.isoformat(timespec="milliseconds"), f"{time.monotonic() - t0:.3f}", raw_mv,
                         ";".join(pending)])
        pending.clear()
        rows += 1

    with out.open("w", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["time", "t_s", "raw_mv", "events"])
        f.flush()
        try:
            while True:
                watch = [master] + ([stdin_fd] if interactive else [])
                ready, _, _ = select.select(watch, [], [], 0.5)

                if stdin_fd in ready:
                    for ch in os.read(stdin_fd, 64).decode(errors="ignore").lower():
                        if ch in EVENTS:
                            name = EVENTS[ch]
                            pending.append(name)
                            counts[name] += 1
                            last_event = f"{name} ({dt.datetime.now():%H:%M:%S})"
                            sys.stdout.write(f"\r\x1b[K>>> {name}\n")
                    status_line()

                if master in ready:
                    try:
                        chunk = os.read(master, 4096)
                    except OSError:  # pio è uscito
                        chunk = b""
                    if not chunk:
                        break
                    buffer += chunk.decode(errors="ignore")
                    *lines, buffer = buffer.replace("\r", "\n").split("\n")
                    for line in lines:
                        line = line.strip()
                        if not line:
                            continue
                        if line.isdigit():
                            last_value = line
                            write_row(writer, line)
                        else:
                            # messaggi di pio (porta non trovata, riconnessione…): non vanno nel CSV
                            sys.stdout.write(f"\r\x1b[K[pio] {line}\n")
                    f.flush()
                    status_line()

                if proc.poll() is not None and master not in ready:
                    break
        except KeyboardInterrupt:
            pass
        finally:
            if pending:  # eventi premuti dopo l'ultimo valore: riga senza valore, per non perderli
                write_row(writer, "")
            f.flush()
            if old_term is not None:
                termios.tcsetattr(stdin_fd, termios.TCSADRAIN, old_term)
            if proc.poll() is None:
                proc.terminate()
                try:
                    proc.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    proc.kill()
            os.close(master)

    print(f"\n\nSalvato {out} ({rows} righe)")
    print("Eventi: " + ", ".join(f"{name} {n}" for name, n in counts.items()))
    if proc.returncode not in (0, None, -15) and rows == 0:
        print(f"pio è uscito con codice {proc.returncode}: la scheda è collegata e ha il firmware raw?")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
