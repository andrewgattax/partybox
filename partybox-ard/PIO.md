# PlatformIO Quick Reference

Verified against PlatformIO Core 6.2.0, Portenta H7 (M7 core) project.

## Setup

`pio` lives in the PlatformIO virtualenv and is not on `PATH` by default:

```sh
echo 'export PATH="$HOME/.platformio/penv/bin:$PATH"' >> ~/.zshrc
source ~/.zshrc

pio --version   # PlatformIO Core, version 6.2.0
```

## Build

```sh
pio run                          # build default env
pio run -e portenta_h7_m7        # build a specific env
pio run -t clean                 # wipe build artifacts
pio run -t cleanall              # wipe .pio entirely
pio run --list-targets           # available targets (build, upload, ...)
pio run -j 4                     # limit parallelism
pio run -v                       # verbose compiler output
```

## Flash

```sh
pio run -t upload                       # build + flash
pio run -t upload --upload-port /dev/cu.usbmodem1101
pio run -t upload -p /dev/cu.usbmodem1101   # sets upload AND monitor port
```

This board declares `upload_protocol = dfu` with `offset_address = 0x08040000`,
so it expects the Arduino bootloader to still be intact.

## Serial monitor

```sh
pio device list                            # enumerate ports
pio device monitor -b 115200               # monitor on detected port
pio device monitor -p /dev/cu.usbmodem1101 -b 115200
pio device monitor --filter "log2file"     # tee output to a file
```

Exit with `Ctrl+C` (or `Ctrl+]`). The default baud is **9600** — pass `-b 115200`
unless `monitor_speed` is set in `platformio.ini`.

## Config inspection

```sh
pio project config          # computed config (all envs)
pio project config -e portenta_h7_m7
pio pkg list                # installed platform/tool/library versions
pio pkg install -e portenta_h7_m7      # fetch missing deps
pio pkg update              # update project deps
pio pkg outdated            # what's stale
pio boards                  # board explorer
```

## Debug & test

```sh
pio debug                  # GDB session (needs debug probe)
pio check                  # static analysis (cppcheck)
pio test                   # unit tests from test/
pio test --list-tests
```

## Housekeeping

```sh
pio home                   # web UI at localhost:8008
pio system info            # environment summary
pio system prune           # reclaim disk from cached packages
pio upgrade                # update PlatformIO itself
```

## Typical workflow

```sh
pio run -t upload && pio device monitor -b 115200
```

## Gotchas

- `pio` and `platformio` are the same binary; `pio` is the modern alias.
- A fresh clone may fail with "unknown upload port" — plug the board in and
  re-run `pio device list` to get the exact path.
- If `pio` is not found after installing, `~/.platformio/penv/bin/pio` always works.
- `pio run -t upload` needs the bootloader; a blank screen after flashing usually
  means the bootloader was overwritten.
