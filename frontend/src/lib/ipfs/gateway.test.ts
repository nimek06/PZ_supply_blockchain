import { describe, expect, it } from 'vitest'
import { fetchReportText, GatewayError, isCid } from './gateway'

const CID_V1 = 'bafkreib4pqtikzdjlj4zigobmd63lig7u6oqxvbvqbk6qdudkjeubguuu4'
const CID_V0 = 'QmYwAPJzv5CZsnA625s3Xf2nemtYgPpHdWEz79ojWnPbdG'

function respond(body: BodyInit | null, init?: ResponseInit): typeof fetch {
  return async () => new Response(body, init)
}

async function failure(promise: Promise<unknown>): Promise<string> {
  try {
    await promise
  } catch (error) {
    expect(error).toBeInstanceOf(GatewayError)
    return (error as GatewayError).kind
  }
  throw new Error('oczekiwano błędu')
}

describe('isCid', () => {
  it('przyjmuje CIDv0 i CIDv1, odrzuca ścieżki i URL', () => {
    expect(isCid(CID_V0)).toBe(true)
    expect(isCid(CID_V1)).toBe(true)
    expect(isCid(`${CID_V1}/index.html`)).toBe(false)
    expect(isCid('https://example.com/ipfs/x')).toBe(false)
    expect(isCid('../api/v1')).toBe(false)
  })
})

describe('fetchReportText', () => {
  it('pobiera raport z bramki po CID v0 i v1, bez ciasteczek', async () => {
    const urls: string[] = []
    const fetchImpl: typeof fetch = async (url, init) => {
      urls.push(String(url))
      expect(init?.credentials).toBe('omit')
      return new Response('{"a":1}')
    }
    expect(await fetchReportText(CID_V1, { fetchImpl, baseUrl: '/ipfs' })).toBe('{"a":1}')
    expect(await fetchReportText(CID_V0, { fetchImpl, baseUrl: '/ipfs/' })).toBe('{"a":1}')
    expect(urls).toEqual([`/ipfs/${CID_V1}`, `/ipfs/${CID_V0}`])
  })

  it('zły CID nie trafia do sieci', async () => {
    const fetchImpl: typeof fetch = async () => {
      throw new Error('nie powinno być wywołane')
    }
    expect(await failure(fetchReportText('nie-cid', { fetchImpl }))).toBe('INVALID_CID')
  })

  it('404, 5xx i brak sieci', async () => {
    expect(await failure(fetchReportText(CID_V1, { fetchImpl: respond('x', { status: 404 }) }))).toBe('NOT_FOUND')
    expect(await failure(fetchReportText(CID_V1, { fetchImpl: respond('x', { status: 502 }) }))).toBe('GATEWAY_ERROR')
    const offline: typeof fetch = async () => {
      throw new TypeError('Failed to fetch')
    }
    expect(await failure(fetchReportText(CID_V1, { fetchImpl: offline }))).toBe('NETWORK')
  })

  it('timeout bramki', async () => {
    const hanging: typeof fetch = (_url, init) =>
      new Promise((_resolve, reject) => init?.signal?.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError'))))
    expect(await failure(fetchReportText(CID_V1, { fetchImpl: hanging, timeoutMs: 20 }))).toBe('TIMEOUT')
  })

  it('za duży raport, także bez nagłówka długości', async () => {
    const big = 'x'.repeat(200)
    expect(await failure(fetchReportText(CID_V1, { fetchImpl: respond(big, { headers: { 'content-length': '200' } }), maxBytes: 100 }))).toBe('TOO_LARGE')
    const stream = new ReadableStream({
      start(controller) {
        controller.enqueue(new TextEncoder().encode(big))
        controller.close()
      },
    })
    expect(await failure(fetchReportText(CID_V1, { fetchImpl: respond(stream), maxBytes: 100 }))).toBe('TOO_LARGE')
  })

  it('treść, która nie jest UTF-8', async () => {
    expect(await failure(fetchReportText(CID_V1, { fetchImpl: respond(new Uint8Array([0xff, 0xfe, 0xfd])) }))).toBe('NOT_TEXT')
  })

  it('anulowanie z zewnątrz nie jest udawane jako błąd bramki', async () => {
    const controller = new AbortController()
    const hanging: typeof fetch = (_url, init) =>
      new Promise((_resolve, reject) => init?.signal?.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError'))))
    const pending = fetchReportText(CID_V1, { fetchImpl: hanging, signal: controller.signal })
    controller.abort()
    await expect(pending).rejects.not.toBeInstanceOf(GatewayError)
  })
})
