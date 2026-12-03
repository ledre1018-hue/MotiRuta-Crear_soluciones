const initialState = () => ({
  activeShiftId: null, shifts: [], passes: [], queue: [], settings: {},
})

export async function openStore() {
  const db = await new Promise((resolve, reject) => {
    const request = indexedDB.open('motiruta-planillero', 1)
    request.onupgradeneeded = () => request.result.createObjectStore('app')
    request.onsuccess = () => resolve(request.result)
    request.onerror = () => reject(request.error)
  })
  const channel = new BroadcastChannel('motiruta-planillero')
  const access = (change) => new Promise((resolve, reject) => {
    const tx = db.transaction('app', change ? 'readwrite' : 'readonly')
    const store = tx.objectStore('app')
    const request = store.get('state')
    let state
    let failure
    request.onsuccess = () => {
      state = { ...initialState(), ...request.result }
      if (!change) return
      try {
        change(state)
        store.put(state, 'state')
      } catch (error) {
        failure = error
        tx.abort()
      }
    }
    tx.oncomplete = () => {
      if (change) channel.postMessage('updated')
      resolve(state)
    }
    tx.onabort = () => reject(failure ?? tx.error)
  })
  return {
    read: () => access(),
    update: (change) => access(change),
    onChange: (callback) => channel.addEventListener('message', callback),
  }
}
