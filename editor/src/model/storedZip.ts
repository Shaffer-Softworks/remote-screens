// Zip files as Android's boot animation needs them: every entry stored, never compressed. Reading also accepts
// deflated entries, since an animation somebody zipped by hand often has them.

const LOCAL_HEADER = 0x04034b50
const CENTRAL_HEADER = 0x02014b50
const END_OF_DIRECTORY = 0x06054b50
const LOCAL_HEADER_BYTES = 30
const CENTRAL_HEADER_BYTES = 46
const END_OF_DIRECTORY_BYTES = 22
const MAX_COMMENT_BYTES = 0xffff
const ZIP_VERSION = 20
const UTF8_FLAG = 0x0800
const ENCRYPTED_FLAG = 0x0001
/** 1 January 1980, the first date a zip can hold, so the same frames always make the same file. */
const FIXED_DATE = 0x0021
const METHOD_STORED = 0
const METHOD_DEFLATED = 8

const CRC_TABLE = Uint32Array.from({ length: 256 }, (_, index) => {
  let value = index
  for (let bit = 0; bit < 8; bit++) value = value & 1 ? (value >>> 1) ^ 0xedb88320 : value >>> 1
  return value >>> 0
})

export function crc32(bytes: Uint8Array): number {
  let crc = 0xffffffff
  for (const byte of bytes) crc = (crc >>> 8) ^ CRC_TABLE[(crc ^ byte) & 0xff]
  return (crc ^ 0xffffffff) >>> 0
}

export interface ZipEntry { name: string; bytes: Uint8Array<ArrayBuffer> }

/** [entries] in the order given, uncompressed. */
export function writeStoredZip(entries: ZipEntry[]): Blob {
  const encoder = new TextEncoder()
  const pieces: Uint8Array<ArrayBuffer>[] = []
  const directory: Uint8Array<ArrayBuffer>[] = []
  let offset = 0
  let directoryBytes = 0
  for (const entry of entries) {
    const name = encoder.encode(entry.name)
    const checksum = crc32(entry.bytes)

    const local = new Uint8Array(LOCAL_HEADER_BYTES + name.length)
    const localView = new DataView(local.buffer)
    localView.setUint32(0, LOCAL_HEADER, true)
    localView.setUint16(4, ZIP_VERSION, true)
    localView.setUint16(6, UTF8_FLAG, true)
    localView.setUint16(8, METHOD_STORED, true)
    localView.setUint16(12, FIXED_DATE, true)
    localView.setUint32(14, checksum, true)
    localView.setUint32(18, entry.bytes.length, true)
    localView.setUint32(22, entry.bytes.length, true)
    localView.setUint16(26, name.length, true)
    local.set(name, LOCAL_HEADER_BYTES)

    const central = new Uint8Array(CENTRAL_HEADER_BYTES + name.length)
    const centralView = new DataView(central.buffer)
    centralView.setUint32(0, CENTRAL_HEADER, true)
    centralView.setUint16(4, ZIP_VERSION, true)
    centralView.setUint16(6, ZIP_VERSION, true)
    centralView.setUint16(8, UTF8_FLAG, true)
    centralView.setUint16(10, METHOD_STORED, true)
    centralView.setUint16(14, FIXED_DATE, true)
    centralView.setUint32(16, checksum, true)
    centralView.setUint32(20, entry.bytes.length, true)
    centralView.setUint32(24, entry.bytes.length, true)
    centralView.setUint16(28, name.length, true)
    centralView.setUint32(42, offset, true)
    central.set(name, CENTRAL_HEADER_BYTES)

    pieces.push(local, entry.bytes)
    directory.push(central)
    offset += local.length + entry.bytes.length
    directoryBytes += central.length
  }
  const end = new Uint8Array(END_OF_DIRECTORY_BYTES)
  const endView = new DataView(end.buffer)
  endView.setUint32(0, END_OF_DIRECTORY, true)
  endView.setUint16(8, entries.length, true)
  endView.setUint16(10, entries.length, true)
  endView.setUint32(12, directoryBytes, true)
  endView.setUint32(16, offset, true)
  return new Blob([...pieces, ...directory, end], { type: 'application/zip' })
}

async function inflate(bytes: Uint8Array<ArrayBuffer>): Promise<Uint8Array<ArrayBuffer>> {
  const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('deflate-raw'))
  return new Uint8Array(await new Response(stream).arrayBuffer())
}

/** The files in [archive], without folders. Throws when it is not a zip or unpacks to more than [maxBytes]. */
export async function readZip(archive: ArrayBuffer, maxBytes: number): Promise<ZipEntry[]> {
  const view = new DataView(archive)
  let end = archive.byteLength - END_OF_DIRECTORY_BYTES
  const earliest = Math.max(0, end - MAX_COMMENT_BYTES)
  while (end >= earliest && view.getUint32(end, true) !== END_OF_DIRECTORY) end--
  if (end < earliest) throw new Error('This is not a zip file')

  const decoder = new TextDecoder()
  const entries: ZipEntry[] = []
  const count = view.getUint16(end + 10, true)
  let position = view.getUint32(end + 16, true)
  let total = 0
  try {
    for (let index = 0; index < count; index++) {
      if (view.getUint32(position, true) !== CENTRAL_HEADER) throw new RangeError('bad directory')
      const flags = view.getUint16(position + 8, true)
      const method = view.getUint16(position + 10, true)
      const packedBytes = view.getUint32(position + 20, true)
      const unpackedBytes = view.getUint32(position + 24, true)
      const nameBytes = view.getUint16(position + 28, true)
      const skipped = view.getUint16(position + 30, true) + view.getUint16(position + 32, true)
      const local = view.getUint32(position + 42, true)
      const name = decoder.decode(new Uint8Array(archive, position + CENTRAL_HEADER_BYTES, nameBytes))
      position += CENTRAL_HEADER_BYTES + nameBytes + skipped
      if (name.endsWith('/')) continue
      if (flags & ENCRYPTED_FLAG) throw new Error('This zip is password protected')
      if (method !== METHOD_STORED && method !== METHOD_DEFLATED) {
        throw new Error(`${name} uses a compression this tool cannot read`)
      }
      total += unpackedBytes
      if (total > maxBytes) throw new Error('This zip is too large')
      // The local header's extra field can differ in length from the directory's, so it is read from there.
      const start = local + LOCAL_HEADER_BYTES
        + view.getUint16(local + 26, true) + view.getUint16(local + 28, true)
      const packed = new Uint8Array(archive, start, packedBytes)
      entries.push({ name, bytes: method === METHOD_STORED ? packed : await inflate(packed) })
    }
  } catch (cause) {
    if (cause instanceof RangeError || cause instanceof TypeError) throw new Error('This zip file is damaged', { cause })
    throw cause
  }
  return entries
}
