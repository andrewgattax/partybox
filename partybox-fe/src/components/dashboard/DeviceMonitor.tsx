import type { DevicePresence, Devices } from '../../api/types'
import type { DeviceEvent } from '../../hooks/useActivity'
import { useCountdown, useElapsed } from '../../hooks/useCountdown'
import type { Measuring, SystemStatus } from '../../hooks/useLiveFeed'
import { clock } from './format'

type Led = { color: 'green' | 'blue' | 'yellow' | 'red' | 'purple' | 'off'; label: string }

/**
 * Stato in tempo reale dei due Arduino: presenza (MQTT Last Will, PROJECT_SPECS §4.3), stato che il
 * backend gli comanda e colore teorico del LED (PROJECT_SPECS §4.5: il LED respira sempre nel colore
 * dello stato; stesse regole dei simulatori in partybox-sim).
 */
export function DeviceMonitor(props: {
  devices: Devices | null
  status: SystemStatus | null
  measuring: Measuring | null
  lastNfcEvent: DeviceEvent | null
  lastSensorEvent: DeviceEvent | null
}) {
  const { devices, status, measuring } = props
  const signupLeft = useCountdown(status?.state === 'SIGNUP' ? status.expires_at : null)
  const measuringFor = useElapsed(measuring?.started_at)

  const nfc = devices?.nfc
  const sensor = devices?.sensor

  const nfcState: [string, Led] = !status
    ? ['—', { color: 'off', label: 'sconosciuto' }]
    : status.state === 'SIGNUP'
      ? [`Registrazione card${signupLeft != null ? ` · ${signupLeft}s` : ''}`, { color: 'blue', label: 'blu' }]
      : status.state === 'MEASURING'
        ? ['Occupato (misura in corso)', { color: 'yellow', label: 'giallo' }]
        : status.state === 'WARMUP'
          ? ['Pronto, ma i login sono rifiutati (sensore in riscaldamento)', { color: 'green', label: 'verde' }]
        : status.state === 'OFFLINE'
          ? ['Pronto, ma i login sono rifiutati (etilometro offline)', { color: 'green', label: 'verde' }]
          : ['Pronto per il login', { color: 'green', label: 'verde' }]

  // il riscaldamento è uno stato locale di A2 (PROJECT_SPECS §4.4): vale più dello stato comandato
  const sensorState: [string, Led] = sensor?.ready === false
    ? ['In riscaldamento: login rifiutati', { color: 'purple', label: 'viola' }]
    : !status
    ? ['—', { color: 'off', label: 'sconosciuto' }]
    : status.state === 'MEASURING'
      ? [
          `Misura: ${measuring?.name ?? `utente #${status.user_id}`}${measuringFor != null ? ` · ${measuringFor}s` : ''}`,
          { color: 'yellow', label: 'giallo, poi blu mentre soffia' },
        ]
      : ['Pronto', { color: 'green', label: 'verde' }]

  return (
    <section className="card" aria-labelledby="devices-title">
      <h2 id="devices-title">Dispositivi</h2>
      <div className="devices">
        <Device name="Lettore NFC" code="A1" presence={nfc} state={nfcState} event={props.lastNfcEvent} />
        <Device name="Etilometro" code="A2" presence={sensor} state={sensorState} event={props.lastSensorEvent} />
      </div>
    </section>
  )
}

function Device(props: {
  name: string
  code: string
  presence: DevicePresence | undefined
  state: [string, Led]
  event: DeviceEvent | null
}) {
  const { presence } = props
  const online = presence?.online === true
  const [stateText, ledIfOnline] = props.state
  // se l'Arduino è spento il LED non è acceso, qualunque cosa comandi il backend
  const led: Led = online ? ledIfOnline : { color: 'off', label: 'spento' }

  return (
    <article className={`device${online ? '' : ' device--offline'}`}>
      <header className="device__head">
        <h3>
          {props.name} <span className="device__code">{props.code}</span>
        </h3>
        <span className={`pill pill--${online ? 'ok' : presence?.since ? 'error' : 'muted'}`}>
          {online ? 'Online' : presence?.since ? 'Offline' : 'Mai visto'}
        </span>
      </header>
      <dl className="device__facts">
        <div>
          <dt>{online ? 'Online dalle' : 'Offline dalle'}</dt>
          <dd>{clock(presence?.since)}</dd>
        </div>
        <div>
          <dt>Stato</dt>
          <dd>{online ? stateText : '—'}</dd>
        </div>
        <div>
          <dt>LED teorico</dt>
          <dd>
            <span className={`led led--${led.color}`} aria-hidden /> {led.label}
          </dd>
        </div>
        <div>
          <dt>Ultimo evento</dt>
          <dd className={props.event ? `tone--${props.event.tone}` : undefined}>
            {props.event ? `${clock(props.event.at)} · ${props.event.text}` : '—'}
          </dd>
        </div>
      </dl>
    </article>
  )
}
