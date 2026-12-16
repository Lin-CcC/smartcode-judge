import { BrowserWindow } from 'electron';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { WEB_BASE_URL } from './config.js';

const here = dirname(fileURLToPath(import.meta.url));

export function rendererFile(name: string): string {
  return join(here, '..', 'renderer', name);
}

export function preloadFile(name: string): string {
  return join(here, name);
}

export function createMainWindow(): BrowserWindow {
  const win = new BrowserWindow({
    width: 1280,
    height: 800,
    minWidth: 1024,
    minHeight: 700,
    title: '智程云评 · 考试客户端',
    autoHideMenuBar: true,
    backgroundColor: '#0f1b2d',
    webPreferences: {
      preload: preloadFile('preload.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      devTools: process.env.SCJ_DEVTOOLS === '1'
    }
  });
  win.removeMenu();
  win.webContents.on('before-input-event', (event, input) => {
    const key = input.key.toLowerCase();
    if (input.control && input.shift && (key === 'i' || key === 'j' || key === 'c')) event.preventDefault();
    if (key === 'f12') event.preventDefault();
  });
  void win.loadFile(rendererFile('index.html'));
  return win;
}

export function createWorkspaceWindow(): BrowserWindow {
  const win = new BrowserWindow({
    width: 1360,
    height: 880,
    minWidth: 1024,
    minHeight: 700,
    title: '智程云评 · 在线答题',
    autoHideMenuBar: true,
    backgroundColor: '#0f1b2d',
    show: false,
    webPreferences: {
      preload: preloadFile('preload-workspace.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false,
      devTools: process.env.SCJ_DEVTOOLS === '1'
    }
  });
  win.removeMenu();
  // 答题窗口只允许停留在平台自己的站点内：禁止弹出新窗口、禁止跳到外站
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', (event, target) => {
    try {
      const home = new URL(WEB_BASE_URL);
      const next = new URL(target);
      if (next.origin !== home.origin) event.preventDefault();
    } catch {
      event.preventDefault();
    }
  });
  win.webContents.on('before-input-event', (event, input) => {
    const key = input.key.toLowerCase();
    if (input.control && input.shift && (key === 'i' || key === 'j' || key === 'c')) event.preventDefault();
    if (key === 'f12') event.preventDefault();
  });
  win.once('ready-to-show', () => win.show());
  return win;
}

export function createOverlayWindow(): BrowserWindow {
  const win = new BrowserWindow({
    show: false,
    fullscreen: true,
    frame: false,
    alwaysOnTop: true,
    skipTaskbar: true,
    resizable: false,
    backgroundColor: '#000000',
    webPreferences: {
      preload: preloadFile('preload-overlay.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  });
  win.setAlwaysOnTop(true, 'screen-saver');
  void win.loadFile(rendererFile('overlay.html'));
  return win;
}
