// 纯 JS 二维码编码器（不依赖网络和任何外部库）。
// 从 E:\yql\二维码生成器.html 的 qr-encoder 搬过来，改成 ES 模块导出 encode。
// encode(text, ecl) → { version, size, modules, mask }；放不进最大二维码返回 null。
'use strict'

const ECC_PER_BLOCK = {
  L: [-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30],
  M: [-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28],
  Q: [-1, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30, 28, 30, 30, 30, 30, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30],
  H: [-1, 17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28, 30, 24, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30],
}
const NUM_BLOCKS = {
  L: [-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25],
  M: [-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49],
  Q: [-1, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20, 23, 23, 25, 27, 29, 34, 34, 35, 38, 40, 43, 45, 48, 51, 53, 56, 59, 62, 65, 68],
  H: [-1, 1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25, 25, 34, 30, 32, 35, 37, 40, 42, 45, 48, 51, 54, 57, 60, 63, 66, 70, 74, 77, 81],
}
const FORMAT_BITS = { L: 1, M: 0, Q: 3, H: 2 }
const ALNUM = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:'

function numRawDataModules(ver) {
  let result = (16 * ver + 128) * ver + 64
  if (ver >= 2) {
    const numAlign = Math.floor(ver / 7) + 2
    result -= (25 * numAlign - 10) * numAlign - 55
    if (ver >= 7) result -= 36
  }
  return result
}

function numDataCodewords(ver, ecl) {
  return Math.floor(numRawDataModules(ver) / 8) - ECC_PER_BLOCK[ecl][ver] * NUM_BLOCKS[ecl][ver]
}

function makeSegment(text) {
  const bits = []
  const push = (value, length) => {
    for (let i = length - 1; i >= 0; i--) bits.push((value >>> i) & 1)
  }
  if (/^[0-9]+$/.test(text)) {
    for (let i = 0; i < text.length; i += 3) {
      const part = text.slice(i, i + 3)
      push(parseInt(part, 10), part.length * 3 + 1)
    }
    return { mode: 1, countBits: [10, 12, 14], numChars: text.length, bits }
  }
  if (/^[A-Z0-9 $%*+.\/:-]+$/.test(text)) {
    let i = 0
    for (; i + 2 <= text.length; i += 2) {
      push(ALNUM.indexOf(text[i]) * 45 + ALNUM.indexOf(text[i + 1]), 11)
    }
    if (i < text.length) push(ALNUM.indexOf(text[i]), 6)
    return { mode: 2, countBits: [9, 11, 13], numChars: text.length, bits }
  }
  const bytes = new TextEncoder().encode(text)
  for (const b of bytes) push(b, 8)
  return { mode: 4, countBits: [8, 16, 16], numChars: bytes.length, bits }
}

function rsMultiply(x, y) {
  let z = 0
  for (let i = 7; i >= 0; i--) {
    z = (z << 1) ^ ((z >>> 7) * 0x11D)
    z ^= ((y >>> i) & 1) * x
  }
  return z
}

function rsDivisor(degree) {
  const result = new Array(degree).fill(0)
  result[degree - 1] = 1
  let root = 1
  for (let i = 0; i < degree; i++) {
    for (let j = 0; j < degree; j++) {
      result[j] = rsMultiply(result[j], root)
      if (j + 1 < degree) result[j] ^= result[j + 1]
    }
    root = rsMultiply(root, 2)
  }
  return result
}

function rsRemainder(data, divisor) {
  const result = divisor.map(() => 0)
  for (const b of data) {
    const factor = b ^ result.shift()
    result.push(0)
    divisor.forEach((coef, i) => { result[i] ^= rsMultiply(coef, factor) })
  }
  return result
}

function addEccAndInterleave(data, ver, ecl) {
  const numBlocks = NUM_BLOCKS[ecl][ver]
  const blockEccLen = ECC_PER_BLOCK[ecl][ver]
  const rawCodewords = Math.floor(numRawDataModules(ver) / 8)
  const numShortBlocks = numBlocks - rawCodewords % numBlocks
  const shortBlockLen = Math.floor(rawCodewords / numBlocks)
  const divisor = rsDivisor(blockEccLen)
  const blocks = []
  for (let i = 0, k = 0; i < numBlocks; i++) {
    const dat = data.slice(k, k + shortBlockLen - blockEccLen + (i < numShortBlocks ? 0 : 1))
    k += dat.length
    const ecc = rsRemainder(dat, divisor)
    if (i < numShortBlocks) dat.push(0)
    blocks.push(dat.concat(ecc))
  }
  const result = []
  for (let i = 0; i < blocks[0].length; i++) {
    blocks.forEach((block, j) => {
      if (i !== shortBlockLen - blockEccLen || j >= numShortBlocks) result.push(block[i])
    })
  }
  return result
}

function buildMatrix(ver, ecl, codewords, forcedMask) {
  const size = ver * 4 + 17
  const modules = Array.from({ length: size }, () => new Array(size).fill(false))
  const isFunction = Array.from({ length: size }, () => new Array(size).fill(false))
  const bit = (value, i) => ((value >>> i) & 1) !== 0
  const setFunction = (x, y, dark) => { modules[y][x] = dark; isFunction[y][x] = true }

  function drawFinder(cx, cy) {
    for (let dy = -4; dy <= 4; dy++) {
      for (let dx = -4; dx <= 4; dx++) {
        const dist = Math.max(Math.abs(dx), Math.abs(dy))
        const x = cx + dx, y = cy + dy
        if (x >= 0 && x < size && y >= 0 && y < size) setFunction(x, y, dist !== 2 && dist !== 4)
      }
    }
  }

  function drawAlignment(cx, cy) {
    for (let dy = -2; dy <= 2; dy++) {
      for (let dx = -2; dx <= 2; dx++) {
        setFunction(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1)
      }
    }
  }

  function alignmentPositions() {
    if (ver === 1) return []
    const numAlign = Math.floor(ver / 7) + 2
    const step = ver === 32 ? 26 : Math.ceil((ver * 4 + 4) / (numAlign * 2 - 2)) * 2
    const result = [6]
    for (let pos = size - 7; result.length < numAlign; pos -= step) result.splice(1, 0, pos)
    return result
  }

  function drawFormatBits(mask) {
    const data = (FORMAT_BITS[ecl] << 3) | mask
    let rem = data
    for (let i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537)
    const bits = ((data << 10) | rem) ^ 0x5412
    for (let i = 0; i <= 5; i++) setFunction(8, i, bit(bits, i))
    setFunction(8, 7, bit(bits, 6))
    setFunction(8, 8, bit(bits, 7))
    setFunction(7, 8, bit(bits, 8))
    for (let i = 9; i < 15; i++) setFunction(14 - i, 8, bit(bits, i))
    for (let i = 0; i < 8; i++) setFunction(size - 1 - i, 8, bit(bits, i))
    for (let i = 8; i < 15; i++) setFunction(8, size - 15 + i, bit(bits, i))
    setFunction(8, size - 8, true)
  }

  function drawVersion() {
    if (ver < 7) return
    let rem = ver
    for (let i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25)
    const bits = (ver << 12) | rem
    for (let i = 0; i < 18; i++) {
      const a = size - 11 + i % 3
      const b = Math.floor(i / 3)
      setFunction(a, b, bit(bits, i))
      setFunction(b, a, bit(bits, i))
    }
  }

  function drawCodewords() {
    let i = 0
    for (let right = size - 1; right >= 1; right -= 2) {
      if (right === 6) right = 5
      for (let vert = 0; vert < size; vert++) {
        for (let j = 0; j < 2; j++) {
          const x = right - j
          const upward = ((right + 1) & 2) === 0
          const y = upward ? size - 1 - vert : vert
          if (!isFunction[y][x] && i < codewords.length * 8) {
            modules[y][x] = bit(codewords[i >>> 3], 7 - (i & 7))
            i++
          }
        }
      }
    }
  }

  function applyMask(mask) {
    for (let y = 0; y < size; y++) {
      for (let x = 0; x < size; x++) {
        if (isFunction[y][x]) continue
        let invert
        switch (mask) {
          case 0: invert = (x + y) % 2 === 0; break
          case 1: invert = y % 2 === 0; break
          case 2: invert = x % 3 === 0; break
          case 3: invert = (x + y) % 3 === 0; break
          case 4: invert = (Math.floor(x / 3) + Math.floor(y / 2)) % 2 === 0; break
          case 5: invert = x * y % 2 + x * y % 3 === 0; break
          case 6: invert = (x * y % 2 + x * y % 3) % 2 === 0; break
          default: invert = ((x + y) % 2 + x * y % 3) % 2 === 0; break
        }
        if (invert) modules[y][x] = !modules[y][x]
      }
    }
  }

  function penaltyScore() {
    let result = 0
    const addHistory = (runLength, history) => {
      if (history[0] === 0) runLength += size
      history.pop()
      history.unshift(runLength)
    }
    const countPatterns = (history) => {
      const n = history[1]
      const core = n > 0 && history[2] === n && history[3] === n * 3 && history[4] === n && history[5] === n
      return (core && history[0] >= n * 4 && history[6] >= n ? 1 : 0)
        + (core && history[6] >= n * 4 && history[0] >= n ? 1 : 0)
    }
    const terminateAndCount = (runColor, runLength, history) => {
      if (runColor) {
        addHistory(runLength, history)
        runLength = 0
      }
      runLength += size
      addHistory(runLength, history)
      return countPatterns(history)
    }
    const scanLines = (get) => {
      for (let a = 0; a < size; a++) {
        let runColor = false, runLength = 0
        const history = [0, 0, 0, 0, 0, 0, 0]
        for (let b = 0; b < size; b++) {
          if (get(a, b) === runColor) {
            runLength++
            if (runLength === 5) result += 3
            else if (runLength > 5) result++
          } else {
            addHistory(runLength, history)
            if (!runColor) result += countPatterns(history) * 40
            runColor = get(a, b)
            runLength = 1
          }
        }
        result += terminateAndCount(runColor, runLength, history) * 40
      }
    }
    scanLines((y, x) => modules[y][x])
    scanLines((x, y) => modules[y][x])

    let dark = 0
    for (let y = 0; y < size; y++) {
      for (let x = 0; x < size; x++) {
        const color = modules[y][x]
        if (color) dark++
        if (y + 1 < size && x + 1 < size
          && color === modules[y][x + 1] && color === modules[y + 1][x] && color === modules[y + 1][x + 1]) {
          result += 3
        }
      }
    }
    const total = size * size
    result += (Math.ceil(Math.abs(dark * 20 - total * 10) / total) - 1) * 10
    return result
  }

  for (let i = 0; i < size; i++) {
    setFunction(6, i, i % 2 === 0)
    setFunction(i, 6, i % 2 === 0)
  }
  drawFinder(3, 3)
  drawFinder(size - 4, 3)
  drawFinder(3, size - 4)
  const align = alignmentPositions()
  const last = align.length - 1
  for (let i = 0; i <= last; i++) {
    for (let j = 0; j <= last; j++) {
      const onFinder = (i === 0 && j === 0) || (i === 0 && j === last) || (i === last && j === 0)
      if (!onFinder) drawAlignment(align[i], align[j])
    }
  }
  drawFormatBits(0)
  drawVersion()
  drawCodewords()

  let mask = forcedMask
  if (mask === undefined) {
    let best = Infinity
    for (let m = 0; m < 8; m++) {
      applyMask(m)
      drawFormatBits(m)
      const score = penaltyScore()
      if (score < best) {
        best = score
        mask = m
      }
      applyMask(m)
    }
  }
  applyMask(mask)
  drawFormatBits(mask)
  return { size, modules, mask }
}

export function encode(text, ecl = 'M', forcedMask) {
  const seg = makeSegment(text)
  let ver = 1, capacityBits = 0
  for (; ; ver++) {
    if (ver > 40) return null
    const countBits = seg.countBits[Math.floor((ver + 7) / 17)]
    capacityBits = numDataCodewords(ver, ecl) * 8
    if (seg.numChars < (1 << countBits) && 4 + countBits + seg.bits.length <= capacityBits) break
  }

  const bits = []
  const push = (value, length) => {
    for (let i = length - 1; i >= 0; i--) bits.push((value >>> i) & 1)
  }
  push(seg.mode, 4)
  push(seg.numChars, seg.countBits[Math.floor((ver + 7) / 17)])
  for (const b of seg.bits) bits.push(b)
  push(0, Math.min(4, capacityBits - bits.length))
  push(0, (8 - bits.length % 8) % 8)
  for (let pad = 0xEC; bits.length < capacityBits; pad ^= 0xEC ^ 0x11) push(pad, 8)

  const data = []
  for (let i = 0; i < bits.length; i += 8) {
    let value = 0
    for (let j = 0; j < 8; j++) value = (value << 1) | bits[i + j]
    data.push(value)
  }

  const matrix = buildMatrix(ver, ecl, addEccAndInterleave(data, ver, ecl), forcedMask)
  return { version: ver, size: matrix.size, modules: matrix.modules, mask: matrix.mask }
}

export default { encode }
