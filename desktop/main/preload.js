const { contextBridge, ipcRenderer } = require('electron');
const EVENTS = new Set(['streams', 'music', 'scan', 'games', 'sources', 'mpv', 'full']);
contextBridge.exposeInMainWorld('moon', {
  call: async (name, arg) => { const r = await ipcRenderer.invoke('call', name, arg); if (r.error) throw new Error(r.error); return r.value; },
  on: (name, fn) => { if (!EVENTS.has(name)) return () => {}; const f = (_, v) => fn(v); ipcRenderer.on(name, f); return () => ipcRenderer.off(name, f); },
});
