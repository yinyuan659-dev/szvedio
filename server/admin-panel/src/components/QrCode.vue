<template>
  <div class="qr-code" v-if="url">
    <canvas ref="cv" class="qr-canvas" />
    <div class="qr-name" :title="url">{{ name }}</div>
  </div>
</template>

<script setup>
import { ref, watch, onMounted, nextTick } from 'vue'
import { encode } from '@/utils/qr'

const props = defineProps({
  url: { type: String, default: '' },
  name: { type: String, default: '' },
  size: { type: Number, default: 150 }  // 画布目标像素（二维码正方形）
})

const cv = ref(null)
const QUIET = 4  // 二维码四周留白模块数

function draw() {
  const canvas = cv.value
  if (!canvas) return
  const text = (props.url || '').trim()
  if (!text) return
  let qr
  try {
    qr = encode(text, 'M')
  } catch (e) {
    qr = null
  }
  if (!qr) return
  const total = qr.size + QUIET * 2
  const scale = Math.max(2, Math.floor(props.size / total))
  const px = total * scale
  canvas.width = px
  canvas.height = px
  const ctx = canvas.getContext('2d')
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, 0, px, px)
  ctx.fillStyle = '#000000'
  for (let y = 0; y < qr.size; y++) {
    for (let x = 0; x < qr.size; x++) {
      if (qr.modules[y][x]) ctx.fillRect((x + QUIET) * scale, (y + QUIET) * scale, scale, scale)
    }
  }
}

watch(() => props.url, () => nextTick(draw))
onMounted(draw)
</script>

<style scoped>
.qr-code {
  display: inline-flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 8px;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  background: #fff;
}
.qr-canvas {
  width: 150px;
  height: 150px;
  image-rendering: pixelated;
  display: block;
}
.qr-name {
  font-size: 13px;
  color: #303133;
  font-weight: 600;
  max-width: 170px;
  text-align: center;
  word-break: break-all;
}
</style>
