const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('scj', {
  invoke: (channel, payload) => ipcRenderer.invoke(channel, payload),
  onOverlay: (cb) => {
    const handler = (_e, data) => cb(data);
    ipcRenderer.on('overlay:update', handler);
    return () => ipcRenderer.removeListener('overlay:update', handler);
  },
  onWorkspaceClosed: (cb) => {
    const handler = () => cb();
    ipcRenderer.on('workspace:closed', handler);
    return () => ipcRenderer.removeListener('workspace:closed', handler);
  }
});
