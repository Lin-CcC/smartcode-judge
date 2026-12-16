const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('scjOverlay', {
  onUpdate: (cb) => {
    const handler = (_e, data) => cb(data);
    ipcRenderer.on('overlay:update', handler);
    return () => ipcRenderer.removeListener('overlay:update', handler);
  }
});
