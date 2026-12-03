import { directions } from '../data/amc.js'
import { dateLabel, time } from './clock.js'
import { pointById, turnReport } from './domain.js'

function receiptData(state, shift) {
  const { counts, breakdown } = turnReport(state, shift)
  return {
    title: shift.demo ? 'Comprobante de demostración' : 'Comprobante de cierre',
    point: pointById(shift.pointId).name,
    date: dateLabel(shift.startedAt),
    operator: shift.operator,
    range: `${time(shift.startedAt, true)} – ${time(shift.closedAt, true)}`,
    counts: `${counts.total} pasos · ${counts.close} muy juntos · ${counts.gap} huecos`,
    rows: breakdown.map((item) => ({
      label: `${item.routeId} ${directions[item.directionId]}`,
      values: [item.total, item.good, item.close, item.gap],
    })),
  }
}

export function whatsapp(state, shift) {
  const receipt = receiptData(state, shift)
  const rows = receipt.rows.map(({ label, values: [total, good, close, gap] }) =>
    `${label} · ${total} pasos · ${good} bien · ${close} juntos · ${gap} huecos`)
  const text = [
    `MotiRuta · ${receipt.title}`, receipt.point,
    `${receipt.operator} · ${receipt.date}`, receipt.range,
    receipt.counts, '', ...rows,
  ].join('\n')
  const url = new URL('https://wa.me/')
  url.searchParams.set('text', text)
  window.open(url.href, '_blank', 'noopener,noreferrer')
}

async function receiptFile(receipt) {
  const canvas = document.createElement('canvas')
  canvas.width = 840
  canvas.height = 470 + receipt.rows.length * 43
  const paint = canvas.getContext('2d')
  const text = (value, x, y, style = '400 25px system-ui', color = '#161616') => {
    paint.font = style
    paint.fillStyle = color
    paint.fillText(value, x, y)
  }
  paint.fillStyle = '#fff'
  paint.fillRect(0, 0, canvas.width, canvas.height)
  paint.fillStyle = '#161616'
  paint.fillRect(0, 0, canvas.width, 109)
  paint.fillStyle = '#D92D20'
  paint.fillRect(0, 0, 12, 109)
  text('MotiRuta', 48, 66, '800 40px system-ui', '#fff')
  text(receipt.title, 48, 158, '700 25px system-ui', '#D92D20')
  text(receipt.point, 48, 216, '800 46px system-ui')
  text(`${receipt.operator} · ${receipt.date}`, 48, 261)
  text(receipt.range, 48, 301)
  paint.fillStyle = '#F5F7F7'
  paint.fillRect(48, 326, 744, 56)
  text(receipt.counts, 68, 363, '700 27px system-ui')
  const columns = [410, 515, 620, 725]
  text('Ruta / sentido', 48, 429, '700 22px system-ui')
  for (const [index, label] of ['Pasos', 'Bien', 'Juntos', 'Huecos'].entries()) {
    text(label, columns[index], 429, '700 22px system-ui')
  }
  for (const [index, { label, values }] of receipt.rows.entries()) {
    const y = 473 + index * 43
    text(label, 48, y)
    for (const [column, value] of values.entries()) text(value, columns[column], y)
  }
  const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/png'))
  if (!blob) throw new Error('No se pudo crear la imagen del comprobante.')
  return new File([blob], 'motiruta-comprobante.png', { type: 'image/png' })
}

export async function shareReceipt(state, shift) {
  const receipt = receiptData(state, shift)
  const file = await receiptFile(receipt)
  if (navigator.canShare?.({ files: [file] })) {
    try {
      await navigator.share({ title: `MotiRuta · ${receipt.title}`, files: [file] })
      return ''
    } catch (error) {
      if (error.name === 'AbortError') throw error
    }
  }
  const url = URL.createObjectURL(file)
  const link = document.createElement('a')
  link.href = url
  link.download = file.name
  link.click()
  window.setTimeout(() => URL.revokeObjectURL(url), 30_000)
  return 'Comprobante descargado como imagen.'
}
