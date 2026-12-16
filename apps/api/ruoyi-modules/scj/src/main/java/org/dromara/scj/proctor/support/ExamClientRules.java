package org.dromara.scj.proctor.support;

import java.util.List;

/**
 * P0 静态检测规则。P2 接入服务端签名后，客户端验签通过才更新本地规则。
 *
 * <p>规则只描述可执行文件名与类别，不包含窗口标题、路径或命令行。
 * 客户端自身的 WebView2 子进程必须放行，否则每台机器都会误报。
 */
public final class ExamClientRules {

    public static final String VERSION = "2026-10-29.1";

    public record Rule(String ruleId, String processName, String category, String action) {
    }

    private static final List<Rule> RULES = List.of(
        new Rule("browser.chrome", "chrome.exe", "browser", "flag"),
        new Rule("browser.edge", "msedge.exe", "browser", "flag"),
        new Rule("browser.firefox", "firefox.exe", "browser", "flag"),
        new Rule("chat.wechat", "WeChat.exe", "chat", "flag"),
        new Rule("chat.qq", "QQ.exe", "chat", "flag"),
        new Rule("chat.dingtalk", "DingTalk.exe", "chat", "flag"),
        new Rule("chat.feishu", "Feishu.exe", "chat", "flag"),
        new Rule("remote.todesk", "ToDesk.exe", "remote", "flag"),
        new Rule("remote.sunlogin", "SunloginClient.exe", "remote", "flag"),
        new Rule("remote.anydesk", "AnyDesk.exe", "remote", "flag"),
        new Rule("remote.teamviewer", "TeamViewer.exe", "remote", "flag"),
        new Rule("devtool.vscode", "Code.exe", "devtool", "flag"),
        new Rule("vm.vmware", "vmware-vmx.exe", "vm", "flag"),
        new Rule("system.webview2", "msedgewebview2.exe", "system", "allow"));

    private ExamClientRules() {
    }

    public static List<Rule> all() {
        return RULES;
    }
}
