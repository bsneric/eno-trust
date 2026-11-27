/**
 * SM3 摘要（GB/T 32905）。只实现摘要，够用来算国标请求头 bodyHash。
 *
 * 为什么不用现成的 npm 包：国标 bodyHash 是可选头，为它引一个未审计的依赖
 * 不划算；SM3 本身两百行以内，放在仓库里可读可核。
 *
 * 用法：sm3Hex('{"keywords":""}') → 64 位小写十六进制
 */

const IV = [
  0x7380166f, 0x4914b2b9, 0x172442d7, 0xda8a0600,
  0xa96f30bc, 0x163138aa, 0xe38dee4d, 0xb0fb0e4e
]

function rotl(x, n) {
  const s = n & 31
  return s === 0 ? x >>> 0 : ((x << s) | (x >>> (32 - s))) >>> 0
}

function p0(x) {
  return (x ^ rotl(x, 9) ^ rotl(x, 17)) >>> 0
}

function p1(x) {
  return (x ^ rotl(x, 15) ^ rotl(x, 23)) >>> 0
}

function ff(j, x, y, z) {
  return j < 16 ? (x ^ y ^ z) >>> 0 : ((x & y) | (x & z) | (y & z)) >>> 0
}

function gg(j, x, y, z) {
  return j < 16 ? (x ^ y ^ z) >>> 0 : ((x & y) | (~x & z)) >>> 0
}

/** 把字符串按 UTF-8 编码成字节数组 */
export function utf8Bytes(text) {
  if (typeof TextEncoder !== 'undefined') {
    return Array.from(new TextEncoder().encode(text))
  }
  const out = []
  for (let i = 0; i < text.length; i++) {
    let c = text.codePointAt(i)
    if (c > 0xffff) i++
    if (c < 0x80) out.push(c)
    else if (c < 0x800) out.push(0xc0 | (c >> 6), 0x80 | (c & 63))
    else if (c < 0x10000) out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63))
    else out.push(0xf0 | (c >> 18), 0x80 | ((c >> 12) & 63), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63))
  }
  return out
}

/** 对字节数组计算 SM3，返回字节数组 */
export function sm3Bytes(bytes) {
  const msg = bytes.slice()
  const bitLen = msg.length * 8
  msg.push(0x80)
  while (msg.length % 64 !== 56) msg.push(0)
  // 64 位大端长度；JS 位运算只有 32 位，高 32 位用除法拿
  const hi = Math.floor(bitLen / 0x100000000)
  const lo = bitLen >>> 0
  msg.push((hi >>> 24) & 0xff, (hi >>> 16) & 0xff, (hi >>> 8) & 0xff, hi & 0xff)
  msg.push((lo >>> 24) & 0xff, (lo >>> 16) & 0xff, (lo >>> 8) & 0xff, lo & 0xff)

  const v = IV.slice()

  for (let off = 0; off < msg.length; off += 64) {
    const w = new Array(68)
    for (let i = 0; i < 16; i++) {
      const p = off + i * 4
      w[i] = ((msg[p] << 24) | (msg[p + 1] << 16) | (msg[p + 2] << 8) | msg[p + 3]) >>> 0
    }
    for (let j = 16; j < 68; j++) {
      w[j] = (p1((w[j - 16] ^ w[j - 9] ^ rotl(w[j - 3], 15)) >>> 0)
        ^ rotl(w[j - 13], 7) ^ w[j - 6]) >>> 0
    }
    const w1 = new Array(64)
    for (let j = 0; j < 64; j++) w1[j] = (w[j] ^ w[j + 4]) >>> 0

    let [a, b, c, d, e, f, g, h] = v

    for (let j = 0; j < 64; j++) {
      const t = j < 16 ? 0x79cc4519 : 0x7a879d8a
      const ss1 = rotl((rotl(a, 12) + e + rotl(t, j)) >>> 0, 7)
      const ss2 = (ss1 ^ rotl(a, 12)) >>> 0
      const tt1 = (ff(j, a, b, c) + d + ss2 + w1[j]) >>> 0
      const tt2 = (gg(j, e, f, g) + h + ss1 + w[j]) >>> 0
      d = c
      c = rotl(b, 9)
      b = a
      a = tt1
      h = g
      g = rotl(f, 19)
      f = e
      e = p0(tt2)
    }

    v[0] = (v[0] ^ a) >>> 0
    v[1] = (v[1] ^ b) >>> 0
    v[2] = (v[2] ^ c) >>> 0
    v[3] = (v[3] ^ d) >>> 0
    v[4] = (v[4] ^ e) >>> 0
    v[5] = (v[5] ^ f) >>> 0
    v[6] = (v[6] ^ g) >>> 0
    v[7] = (v[7] ^ h) >>> 0
  }

  const out = []
  for (const word of v) {
    out.push((word >>> 24) & 0xff, (word >>> 16) & 0xff, (word >>> 8) & 0xff, word & 0xff)
  }
  return out
}

function toHex(bytes) {
  return bytes.map((b) => b.toString(16).padStart(2, '0')).join('')
}

/** 字符串 → SM3 十六进制摘要 */
export function sm3Hex(text) {
  return toHex(sm3Bytes(utf8Bytes(text)))
}

/** 字节数组 → 十六进制（批量接口核对摘要时用） */
export function bytesToHex(bytes) {
  return toHex(bytes)
}
