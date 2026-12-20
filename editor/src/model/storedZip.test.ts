import { deflateRawSync } from 'node:zlib'
import { describe, expect, it } from 'vitest'
import { crc32, readZip, writeStoredZip } from './storedZip'

const text = (value: string) => new TextEncoder().encode(value)
const LIMIT = 10_000

describe('stored zip', () => {
  it('matches the standard check value', () => {
    expect(crc32(text('123456789'))).toBe(0xcbf43926)
  })

  it('stores entries uncompressed and reads them back in order', async () => {
    const entries = [{ name: 'desc.txt', bytes: text('1 2 3\n') }, { name: 'part0/00000.png', bytes: text('aaaaaaaa') }]
    const archive = await writeStoredZip(entries).arrayBuffer()
    const view = new DataView(archive)

    expect(view.getUint16(8, true)).toBe(0)
    expect(view.getUint32(18, true)).toBe(view.getUint32(22, true))
    expect(await readZip(archive, LIMIT)).toEqual(entries)
  })

  it('reads a deflated entry', async () => {
    const original = text('boot '.repeat(50))
    const packed = new Uint8Array(deflateRawSync(original))
    const bytes = new Uint8Array(await writeStoredZip([{ name: 'a', bytes: packed }]).arrayBuffer())
    const view = new DataView(bytes.buffer)
    const directory = view.getUint32(bytes.length - 6, true)
    view.setUint16(directory + 10, 8, true)
    view.setUint32(directory + 24, original.length, true)

    expect((await readZip(bytes.buffer, LIMIT))[0].bytes).toEqual(original)
  })

  it('refuses other files, damaged zips and oversized contents', async () => {
    const archive = await writeStoredZip([{ name: 'a', bytes: text('hello') }]).arrayBuffer()
    await expect(readZip(text('not a zip, just some text').buffer, LIMIT)).rejects.toThrow('not a zip')
    await expect(readZip(new ArrayBuffer(3), LIMIT)).rejects.toThrow('not a zip')
    await expect(readZip(archive.slice(20), LIMIT)).rejects.toThrow('damaged')
    await expect(readZip(archive, 4)).rejects.toThrow('too large')
  })
})
