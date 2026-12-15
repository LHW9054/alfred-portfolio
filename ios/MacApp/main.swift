// Alfred 맥 프로그램: 브라우저 없이 창으로 여는 앱.
// 서버(8100)가 꺼져 있으면 start.sh 로 켜고, 준비되면 화면을 보여 준다. 엑셀/워드는 '다운로드' 폴더에 저장.
import Cocoa
import WebKit

let projectDir = (ProcessInfo.processInfo.environment["ALFRED_DIR"] ?? NSString(string: "~/Desktop/DEV/alfred").expandingTildeInPath)
let home = URL(string: "http://localhost:8100/")!

final class AppDelegate: NSObject, NSApplicationDelegate, WKNavigationDelegate, WKUIDelegate, WKDownloadDelegate {
    var window: NSWindow!
    var web: WKWebView!
    var label: NSTextField!
    var downloadTargets: [ObjectIdentifier: URL] = [:]

    func applicationDidFinishLaunching(_ n: Notification) {
        let cfg = WKWebViewConfiguration()
        cfg.applicationNameForUserAgent = "AlfredMac"   // 웹 화면이 창 버튼(빨강·노랑·초록) 자리를 비워 둠
        web = WKWebView(frame: .zero, configuration: cfg)
        web.navigationDelegate = self
        web.uiDelegate = self
        window = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 1180, height: 820),
                          styleMask: [.titled, .closable, .miniaturizable, .resizable],
                          backing: .buffered, defer: false)
        window.title = "Alfred"
        window.titlebarAppearsTransparent = true   // 화면 위에 크림색 제목 줄 → 창 버튼이 내용과 겹치지 않음
        window.backgroundColor = NSColor(red: 0.984, green: 0.973, blue: 0.957, alpha: 1)
        window.center()
        window.setFrameAutosaveName("AlfredMain")
        window.contentView = web
        label = NSTextField(labelWithString: "Alfred 준비 중… (서버를 켜는 데 10초쯤 걸려요)")
        label.font = .systemFont(ofSize: 15, weight: .medium)
        label.textColor = .secondaryLabelColor
        label.frame = NSRect(x: 0, y: 380, width: 1180, height: 30)
        label.alignment = .center
        label.autoresizingMask = [.width, .minYMargin, .maxYMargin]
        web.addSubview(label)
        window.makeKeyAndOrderFront(nil)
        buildMenu()
        NSApp.activate(ignoringOtherApps: true)
        ensureServer()
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ s: NSApplication) -> Bool { true }

    func buildMenu() {
        let main = NSMenu()
        let appItem = NSMenuItem(); main.addItem(appItem)
        let appMenu = NSMenu()
        appMenu.addItem(withTitle: "Alfred 종료", action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q")
        appItem.submenu = appMenu
        let editItem = NSMenuItem(); main.addItem(editItem)
        let edit = NSMenu(title: "편집")
        edit.addItem(withTitle: "실행 취소", action: Selector(("undo:")), keyEquivalent: "z")
        edit.addItem(withTitle: "잘라내기", action: #selector(NSText.cut(_:)), keyEquivalent: "x")
        edit.addItem(withTitle: "복사", action: #selector(NSText.copy(_:)), keyEquivalent: "c")
        edit.addItem(withTitle: "붙여넣기", action: #selector(NSText.paste(_:)), keyEquivalent: "v")
        edit.addItem(withTitle: "전체 선택", action: #selector(NSText.selectAll(_:)), keyEquivalent: "a")
        editItem.submenu = edit
        let viewItem = NSMenuItem(); main.addItem(viewItem)
        let view = NSMenu(title: "보기")
        view.addItem(withTitle: "새로고침", action: #selector(reload), keyEquivalent: "r")
        view.addItem(withTitle: "홈", action: #selector(goHome), keyEquivalent: "h")
        view.addItem(.separator())
        view.addItem(withTitle: "📱 아이폰 앱 다시 설치…", action: #selector(reinstallPhone), keyEquivalent: "")
        viewItem.submenu = view
        NSApp.mainMenu = main
    }

    @objc func reload() { web.reload() }
    @objc func goHome() { web.load(URLRequest(url: home)) }
    /// 터미널을 열어 아이폰 앱을 다시 설치 (무료 계정 7일 기간 다시 시작)
    @objc func reinstallPhone() {
        NSWorkspace.shared.open(URL(fileURLWithPath: projectDir + "/아이폰 앱 다시 설치.command"))
    }

    func ping(_ done: @escaping (Bool) -> Void) {
        var req = URLRequest(url: URL(string: "http://localhost:8100/api/sync/ping")!)
        req.timeoutInterval = 1.5
        URLSession.shared.dataTask(with: req) { _, res, _ in
            done((res as? HTTPURLResponse)?.statusCode == 200)
        }.resume()
    }

    func ensureServer() {
        ping { ok in
            DispatchQueue.main.async {
                if ok { self.show() } else { self.startServer(); self.waitForServer(tries: 90) }
            }
        }
    }

    func startServer() {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/bin/zsh")
        p.arguments = ["-lc", "cd '\(projectDir)' && ./start.sh"]
        try? p.run()
    }

    func waitForServer(tries: Int) {
        ping { ok in
            DispatchQueue.main.async {
                if ok { self.show() }
                else if tries <= 0 { self.label.stringValue = "서버를 켜지 못했어요. 터미널에서 \(projectDir)/start.sh 를 실행해 보세요." }
                else { DispatchQueue.main.asyncAfter(deadline: .now() + 1) { self.waitForServer(tries: tries - 1) } }
            }
        }
    }

    func show() {
        label.removeFromSuperview()
        web.load(URLRequest(url: home))
    }

    // 다른 사이트 링크는 기본 브라우저로
    func webView(_ w: WKWebView, decidePolicyFor a: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        if let u = a.request.url, let host = u.host, host != "localhost", u.scheme?.hasPrefix("http") == true {
            NSWorkspace.shared.open(u); decisionHandler(.cancel); return
        }
        if a.shouldPerformDownload { decisionHandler(.download); return }
        decisionHandler(.allow)
    }

    // 엑셀/워드처럼 화면에 못 띄우는 건 다운로드
    func webView(_ w: WKWebView, decidePolicyFor r: WKNavigationResponse, decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
        decisionHandler(r.canShowMIMEType ? .allow : .download)
    }

    func webView(_ w: WKWebView, navigationAction: WKNavigationAction, didBecome d: WKDownload) { d.delegate = self }
    func webView(_ w: WKWebView, navigationResponse: WKNavigationResponse, didBecome d: WKDownload) { d.delegate = self }

    func download(_ d: WKDownload, decideDestinationUsing r: URLResponse, suggestedFilename name: String, completionHandler: @escaping (URL?) -> Void) {
        let dir = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask)[0]
        var url = dir.appendingPathComponent(name)
        var i = 1
        while FileManager.default.fileExists(atPath: url.path) {
            let base = (name as NSString).deletingPathExtension, ext = (name as NSString).pathExtension
            url = dir.appendingPathComponent("\(base) (\(i)).\(ext)"); i += 1
        }
        downloadTargets[ObjectIdentifier(d)] = url
        completionHandler(url)
    }

    func downloadDidFinish(_ d: WKDownload) {
        if let u = downloadTargets.removeValue(forKey: ObjectIdentifier(d)) { NSWorkspace.shared.activateFileViewerSelecting([u]) }
    }

    // confirm()/alert()/prompt() 를 맥 대화상자로
    func webView(_ w: WKWebView, runJavaScriptConfirmPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        let a = NSAlert(); a.messageText = m; a.addButton(withTitle: "확인"); a.addButton(withTitle: "취소")
        completionHandler(a.runModal() == .alertFirstButtonReturn)
    }
    func webView(_ w: WKWebView, runJavaScriptAlertPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping () -> Void) {
        let a = NSAlert(); a.messageText = m; a.runModal(); completionHandler()
    }
    func webView(_ w: WKWebView, runJavaScriptTextInputPanelWithPrompt p: String, defaultText: String?, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping (String?) -> Void) {
        let a = NSAlert(); a.messageText = p; a.addButton(withTitle: "확인"); a.addButton(withTitle: "취소")
        let field = NSTextField(frame: NSRect(x: 0, y: 0, width: 260, height: 24)); field.stringValue = defaultText ?? ""
        a.accessoryView = field
        completionHandler(a.runModal() == .alertFirstButtonReturn ? field.stringValue : nil)
    }
}

let app = NSApplication.shared
let delegate = AppDelegate()
app.delegate = delegate
app.setActivationPolicy(.regular)
app.run()
