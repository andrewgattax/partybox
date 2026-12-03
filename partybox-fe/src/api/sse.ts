/** Un evento SSE già assemblato (https://html.spec.whatwg.org/#event-stream-interpretation). */
export interface SseMessage {
  event: string
  data: string
}

/**
 * Legge uno stream `text/event-stream` da un body `fetch` e restituisce gli eventi uno alla volta.
 * I commenti (righe che iniziano con `:`, es. l'heartbeat `:ping`) vengono ignorati.
 * Serve perché `EventSource` supporta solo GET, mentre il signup è una POST.
 */
export async function* readSse(body: ReadableStream<Uint8Array>): AsyncGenerator<SseMessage> {
  const reader = body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let event = ''
  let data: string[] = []

  try {
    for (;;) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })

      // Separatori di riga ammessi: \r\n, \n, \r. Un \r finale potrebbe essere metà di un \r\n:
      // lo si lascia nel buffer fino al prossimo chunk.
      let match: RegExpExecArray | null
      const lineEnd = /\r\n|\n|\r(?!$)/g
      let consumed = 0
      while ((match = lineEnd.exec(buffer)) !== null) {
        const line = buffer.slice(consumed, match.index)
        consumed = match.index + match[0].length

        if (line === '') {
          // riga vuota: fine dell'evento
          if (data.length > 0) {
            yield { event: event || 'message', data: data.join('\n') }
          }
          event = ''
          data = []
          continue
        }
        if (line.startsWith(':')) continue // commento / heartbeat

        const colon = line.indexOf(':')
        const field = colon === -1 ? line : line.slice(0, colon)
        let val = colon === -1 ? '' : line.slice(colon + 1)
        if (val.startsWith(' ')) val = val.slice(1)

        if (field === 'event') event = val
        else if (field === 'data') data.push(val)
        // id / retry non servono qui
      }
      buffer = buffer.slice(consumed)
    }
  } finally {
    reader.releaseLock()
  }
}
