import { routes } from '../data/amc.js'

document.querySelector('#app').textContent = `MotiRuta · ${routes.length} rutas AMC`

if (import.meta.env.PROD && 'serviceWorker' in navigator) {
  navigator.serviceWorker.register(`./sw.js?v=${__BUILD_ID__}`).catch(console.error)
}
