// 答题窗口通过 preload 注入登录令牌：令牌不出现在 URL、历史记录或页面源码里。
// 页面脚本在 DOMContentLoaded 之前读取 localStorage，所以必须在 preload 里同步写入。
const { ipcRenderer } = require('electron');

const TOKEN_KEY = 'Admin-Token';

function injectToken() {
  try {
    const token = ipcRenderer.sendSync('workspace:token');
    if (typeof token === 'string' && token) {
      window.localStorage.setItem(TOKEN_KEY, token);
    }
  } catch (e) {
    // 站点未就绪时再试一次，仍失败则交给主进程提示重新登录
  }
}

injectToken();
window.addEventListener('DOMContentLoaded', injectToken);
