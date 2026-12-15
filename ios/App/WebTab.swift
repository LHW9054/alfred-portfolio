import SwiftUI
import WebKit
import CryptoKit

/// 가계부·주짓수·몸무게 화면.
/// 화면 파일(html/css/js)은 앱 안에 들어 있어서 맥이 없어도 열리고,
/// 데이터(/api)는 맥에 물어보되 안 되면 마지막으로 받은 값을 보여 준다.
/// 저장은 웹 화면이 폰(IndexedDB)에 먼저 쌓았다가 맥에 닿으면 보낸다.
struct WebTab: View {
    let path: String
    let title: String
    var ignoreTop = true   // 위에 다른 버튼이 있으면 false
    @State private var canGoBack = false
    @State private var backToken = 0
    @State private var reloadToken = 0

    var body: some View {
        ZStack {
            AlfredBackground()
            WebView(url: URL(string: AlfredScheme.origin + path)!, canGoBack: $canGoBack, reloadToken: reloadToken, backToken: backToken)
                .ignoresSafeArea(edges: ignoreTop ? .top : [])
                .overlay(alignment: .topLeading) {
                    if canGoBack {
                        Button { backToken += 1 } label: {
                            Image(systemName: "chevron.left").font(.subheadline.bold())
                                .frame(width: 36, height: 36)
                                .background(.ultraThinMaterial, in: Circle())
                        }
                        .padding(.leading, 12).padding(.top, ignoreTop ? 54 : 6)
                    }
                }
        }
    }
}

/// alfred://app/... 요청을 처리: 화면 파일은 앱 안에서, /api 는 맥으로 (실패하면 저장해 둔 응답)
final class AlfredScheme: NSObject, WKURLSchemeHandler {
    static let scheme = "alfred"
    static let origin = "alfred://app"
    private var stopped = Set<ObjectIdentifier>()

    static var staticDir: URL? { Bundle.main.url(forResource: "static", withExtension: nil) }

    static var cacheDir: URL {
        let d = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("apicache", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }

    /// alfred://app/api/... → http://맥주소:8100/api/...
    static func serverURL(for url: URL) -> URL? {
        let suffix = url.path + (url.query.map { "?" + $0 } ?? "")
        return URL(string: Api.base(Api.server) + suffix)
    }

    func webView(_ webView: WKWebView, start task: WKURLSchemeTask) {
        guard let url = task.request.url else { return }
        let path = url.path.isEmpty ? "/" : url.path
        if path.hasPrefix("/api/") || path.hasPrefix("/cal/") {
            let req = task.request
            Task { await proxy(task, req, url) }
        } else {
            serveFile(task, url, path)
        }
    }

    func webView(_ webView: WKWebView, stop task: WKURLSchemeTask) {
        stopped.insert(ObjectIdentifier(task))
    }

    // ───── 화면 파일 ─────
    private func serveFile(_ task: WKURLSchemeTask, _ url: URL, _ path: String) {
        let rel = path == "/" ? "index.html" : String(path.dropFirst())
        guard let dir = Self.staticDir, !rel.contains(".."),
              let data = try? Data(contentsOf: dir.appendingPathComponent(rel)) else {
            respond(task, url, status: 404, headers: ["Content-Type": "text/plain"], body: Data("없는 화면".utf8))
            return
        }
        respond(task, url, status: 200, headers: ["Content-Type": Self.mime(rel), "Cache-Control": "no-store"], body: data)
    }

    static func mime(_ name: String) -> String {
        switch (name as NSString).pathExtension.lowercased() {
        case "html": return "text/html; charset=utf-8"
        case "js": return "application/javascript; charset=utf-8"
        case "css": return "text/css; charset=utf-8"
        case "png": return "image/png"
        case "svg": return "image/svg+xml"
        case "json", "webmanifest": return "application/json; charset=utf-8"
        default: return "application/octet-stream"
        }
    }

    // ───── 데이터: 맥으로 보내고, 안 되면 저장해 둔 응답 ─────
    private func proxy(_ task: WKURLSchemeTask, _ original: URLRequest, _ url: URL) async {
        let suffix = url.path + (url.query.map { "?" + $0 } ?? "")
        let method = original.httpMethod ?? "GET"
        let cacheFile = Self.cacheDir.appendingPathComponent(Self.key(suffix))

        // 보낼 내용: httpBody 가 비면 스트림에서 읽는다. 둘 다 없으면 맥에 보내지 않고 '연결 안 됨'으로
        // (빈 내용을 보내면 맥이 400 을 주고, 웹은 400 받은 기록을 버리므로 — 폰에 그대로 남겨 두기 위해)
        var body = original.httpBody
        if body == nil, let stream = original.httpBodyStream {
            stream.open(); defer { stream.close() }
            var d = Data(); let buf = UnsafeMutablePointer<UInt8>.allocate(capacity: 16384); defer { buf.deallocate() }
            while stream.hasBytesAvailable { let n = stream.read(buf, maxLength: 16384); if n <= 0 { break }; d.append(buf, count: n) }
            body = d
        }
        if suffix.hasPrefix("/api/sync/push") && (body?.isEmpty ?? true) { fail(task, URLError(.cannotDecodeContentData)); return }

        func send(_ base: String) async throws -> (Data, HTTPURLResponse) {
            var r = Api.request(URL(string: Api.base(base) + suffix)!, timeout: method == "GET" ? 4 : 10)
            r.httpMethod = method
            r.httpBody = body
            if let ct = original.value(forHTTPHeaderField: "Content-Type") { r.setValue(ct, forHTTPHeaderField: "Content-Type") }
            let (d, res) = try await URLSession.shared.data(for: r)
            guard let http = res as? HTTPURLResponse else { throw URLError(.badServerResponse) }
            return (d, http)
        }

        var result: (Data, HTTPURLResponse)?
        if await Reach.shared.maybeOnline() {
            // 이름 주소(.local)가 기억돼 있으면 먼저 IP 로 바꿔 둠 (느린 이름 찾기 피하기)
            if Api.server.contains(".local") { _ = await Reach.shared.rediscover(force: true) }
            result = try? await send(Api.server)
            if result == nil, let found = await Reach.shared.rediscover() { result = try? await send(found) }
        }

        if let (d, http) = result {
            await Reach.shared.ok()
            if method == "GET" && http.statusCode == 200 {
                let ct = http.value(forHTTPHeaderField: "Content-Type") ?? "application/json"
                try? (Data((ct + "\n").utf8) + d).write(to: cacheFile, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
                if suffix == "/api/wallet" { Self.saveAccounts(d) }
            }
            var h: [String: String] = ["Content-Type": http.value(forHTTPHeaderField: "Content-Type") ?? "application/json"]
            if let cd = http.value(forHTTPHeaderField: "Content-Disposition") { h["Content-Disposition"] = cd }
            respond(task, url, status: http.statusCode, headers: h, body: d)
            return
        }

        await Reach.shared.failed()
        if method == "GET", let raw = try? Data(contentsOf: cacheFile), let nl = raw.firstIndex(of: 0x0A) {
            let ct = String(decoding: raw[..<nl], as: UTF8.self)
            respond(task, url, status: 200, headers: ["Content-Type": ct, "X-Alfred-Offline": "1"], body: raw[(nl + 1)...])
        } else {
            fail(task, URLError(.notConnectedToInternet))
        }
    }

    static func key(_ s: String) -> String {
        SHA256.hash(data: Data(s.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    /// 잠금화면 지출 입력이 쓸 계좌 목록
    nonisolated static func saveAccounts(_ d: Data) {
        struct A: Codable { var id: String; var name: String; var kind: String }
        struct W: Codable { var accounts: [A] }
        guard let w = try? JSONDecoder().decode(W.self, from: d) else { return }
        let f = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("accounts.json")
        try? JSONEncoder().encode(w.accounts).write(to: f, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    private func respond(_ task: WKURLSchemeTask, _ url: URL, status: Int, headers: [String: String], body: Data) {
        DispatchQueue.main.async { [self] in
            guard !stopped.contains(ObjectIdentifier(task)),
                  let res = HTTPURLResponse(url: url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: headers) else { return }
            task.didReceive(res)
            task.didReceive(body)
            task.didFinish()
        }
    }

    private func fail(_ task: WKURLSchemeTask, _ e: Error) {
        DispatchQueue.main.async { [self] in
            guard !stopped.contains(ObjectIdentifier(task)) else { return }
            task.didFailWithError(e)
        }
    }
}

/// 맥에 닿는지 기억: 방금 실패했으면 잠깐은 바로 '오프라인'으로 (화면이 오래 기다리지 않게)
actor Reach {
    static let shared = Reach()
    private var lastFail: Date?
    private var lastSearch: Date?

    func maybeOnline() -> Bool {
        guard let f = lastFail else { return true }
        return Date().timeIntervalSince(f) > 15
    }
    func ok() async { lastFail = nil; await MainActor.run { SyncStatus.shared.reachable = true } }
    func failed() async { lastFail = Date(); await MainActor.run { SyncStatus.shared.reachable = false } }
    /// 맥 주소가 바뀌었을 수 있으니 1분에 한 번만 다시 찾아본다
    func rediscover(force: Bool = false) async -> String? {
        if !force, let s = lastSearch, Date().timeIntervalSince(s) < 60 { return nil }
        lastSearch = Date()
        return await Api.findServer()
    }
}

/// 웹 화면 → 앱: "아직 안 올라간 기록 N건" 을 알려 줌
final class WebBridge: NSObject, WKScriptMessageHandler {
    func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) {
        guard let d = m.body as? [String: Any] else { return }
        let n = (d["pending"] as? Int) ?? (d["pending"] as? Double).map(Int.init) ?? 0
        let online = d["online"] as? Bool
        Task { @MainActor in
            SyncStatus.shared.webPending = n
            if let online { SyncStatus.shared.reachable = online }
        }
    }
}

struct WebView: UIViewRepresentable {
    let url: URL
    @Binding var canGoBack: Bool
    var reloadToken: Int
    var backToken: Int = 0

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> WKWebView {
        let cfg = WKWebViewConfiguration()
        cfg.setURLSchemeHandler(AlfredScheme(), forURLScheme: AlfredScheme.scheme)
        cfg.applicationNameForUserAgent = "AlfredApp"   // 웹 화면이 '앱 안'임을 알고 자기 메뉴를 숨김
        cfg.userContentController.add(WebBridge(), name: "alfred")
        // 일본어 데모 앱(ja.lproj 만 있는 빌드)이면 웹 화면도 일본어로 (12/15 포트폴리오 데모). 개인용 앱은 그대로 한국어
        if Lang.isJa {
            cfg.userContentController.addUserScript(WKUserScript(source: "window.ALFRED_LANG='ja'", injectionTime: .atDocumentStart, forMainFrameOnly: false))
        }
        let w = WKWebView(frame: .zero, configuration: cfg)
        w.scrollView.showsVerticalScrollIndicator = false
        w.scrollView.showsHorizontalScrollIndicator = false
        w.isOpaque = false
        // 위·아래로 끝까지 당겼을 때 보이는 바탕도 웹 화면과 같은 색 (예전엔 투명이라 색이 끊겨 보였음)
        w.backgroundColor = UIColor(Palette.bg)
        w.scrollView.backgroundColor = UIColor(Palette.bg)
        w.scrollView.contentInsetAdjustmentBehavior = .never   // CSS 의 safe-area 로 노치 아래부터 사용
        w.scrollView.minimumZoomScale = 1
        w.scrollView.maximumZoomScale = 1
        w.scrollView.bouncesZoom = false
        w.scrollView.pinchGestureRecognizer?.isEnabled = false
        w.navigationDelegate = context.coordinator
        w.uiDelegate = context.coordinator
        w.allowsBackForwardNavigationGestures = true
        let rc = UIRefreshControl()
        rc.addTarget(context.coordinator, action: #selector(Coordinator.refresh(_:)), for: .valueChanged)
        w.scrollView.refreshControl = rc
        w.load(URLRequest(url: url))
        context.coordinator.token = reloadToken
        context.coordinator.back = backToken
        context.coordinator.observe(w)
        return w
    }

    func updateUIView(_ w: WKWebView, context: Context) {
        if context.coordinator.back != backToken {
            context.coordinator.back = backToken
            if w.canGoBack { w.goBack() }
        }
        if context.coordinator.token != reloadToken {
            context.coordinator.token = reloadToken
            w.load(URLRequest(url: url))
        }
    }

    static func dismantleUIView(_ w: WKWebView, coordinator: Coordinator) {
        w.configuration.userContentController.removeScriptMessageHandler(forName: "alfred")
    }

    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate {
        let parent: WebView
        var token = 0
        var back = 0
        var kvo: NSKeyValueObservation?
        weak var web: WKWebView?
        var flushObs: NSObjectProtocol?
        var reloadObs: NSObjectProtocol?
        init(_ p: WebView) { parent = p }

        func observe(_ w: WKWebView) {
            web = w
            kvo = w.observe(\.canGoBack, options: [.initial, .new]) { [weak self] w, _ in
                DispatchQueue.main.async { self?.parent.canGoBack = w.canGoBack }
            }
            flushObs = NotificationCenter.default.addObserver(forName: .alfredFlushWeb, object: nil, queue: .main) { [weak self] _ in
                self?.web?.evaluateJavaScript("window.sync && sync.flush(true)")
            }
            // 값만 다시 불러옴. 적는 중이거나 창이 떠 있으면 그대로 둠
            reloadObs = NotificationCenter.default.addObserver(forName: .alfredReloadWeb, object: nil, queue: .main) { [weak self] _ in
                self?.web?.evaluateJavaScript("if (window.load && !document.querySelector('dialog[open], input:focus, textarea:focus')) load(); null")
            }
        }

        deinit { [flushObs, reloadObs].compactMap { $0 }.forEach(NotificationCenter.default.removeObserver) }

        @objc func refresh(_ rc: UIRefreshControl) {
            (rc.superview?.superview as? WKWebView)?.reload()
            rc.endRefreshing()
        }

        func webView(_ w: WKWebView, didFinish n: WKNavigation!) {
            w.scrollView.pinchGestureRecognizer?.isEnabled = false   // 페이지가 바뀔 때마다 다시
        }

        // 엑셀/워드 다운로드는 맥에서 직접 받아 공유 시트로
        func webView(_ w: WKWebView, decidePolicyFor r: WKNavigationResponse, decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
            let disp = (r.response as? HTTPURLResponse)?.value(forHTTPHeaderField: "Content-Disposition") ?? ""
            let office = ["application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"].contains(r.response.mimeType ?? "")
            if r.canShowMIMEType && !office && !disp.lowercased().contains("attachment") { decisionHandler(.allow); return }
            decisionHandler(.cancel)
            guard let u = r.response.url.flatMap(AlfredScheme.serverURL(for:)) else { return }
            let name = r.response.suggestedFilename ?? "alfred-file"
            URLSession.shared.downloadTask(with: Api.request(u, timeout: 30)) { tmp, _, _ in
                guard let tmp else { return }
                let dest = FileManager.default.temporaryDirectory.appendingPathComponent(name)
                try? FileManager.default.removeItem(at: dest)
                try? FileManager.default.moveItem(at: tmp, to: dest)
                DispatchQueue.main.async {
                    let vc = UIActivityViewController(activityItems: [dest], applicationActivities: nil)
                    self.present(vc)   // 시트 안에서도 뜨게 맨 위 화면에
                }
            }.resume()
        }

        func webView(_ w: WKWebView, runJavaScriptConfirmPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
            let a = UIAlertController(title: nil, message: m, preferredStyle: .alert)
            a.addAction(UIAlertAction(title: "취소", style: .cancel) { _ in completionHandler(false) })
            a.addAction(UIAlertAction(title: "확인", style: .default) { _ in completionHandler(true) })
            if !present(a) { completionHandler(false) }
        }

        func webView(_ w: WKWebView, runJavaScriptAlertPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping () -> Void) {
            let a = UIAlertController(title: nil, message: m, preferredStyle: .alert)
            a.addAction(UIAlertAction(title: "확인", style: .default) { _ in completionHandler() })
            if !present(a) { completionHandler() }
        }

        func webView(_ w: WKWebView, runJavaScriptTextInputPanelWithPrompt p: String, defaultText: String?, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping (String?) -> Void) {
            let a = UIAlertController(title: nil, message: p, preferredStyle: .alert)
            a.addTextField { $0.text = defaultText; $0.keyboardType = (defaultText.map { Double($0) != nil } ?? false) ? .numberPad : .default }
            a.addAction(UIAlertAction(title: "취소", style: .cancel) { _ in completionHandler(nil) })
            a.addAction(UIAlertAction(title: "확인", style: .default) { _ in completionHandler(a.textFields?.first?.text) })
            if !present(a) { completionHandler(nil) }
        }

        /// 맨 위 화면에 띄우기 (웹 화면이 시트 안에 있을 때 맨 아래 화면에 띄우면 실패하고,
        /// 확인 창 응답을 못 받은 웹뷰가 앱을 종료시킴 → 대회 삭제 시 튕기던 원인). 못 띄우면 false 반환
        @discardableResult
        private func present(_ vc: UIViewController) -> Bool {
            guard var top = UIApplication.shared.connectedScenes.compactMap({ ($0 as? UIWindowScene)?.keyWindow }).first?.rootViewController else { return false }
            while let p = top.presentedViewController, !p.isBeingDismissed { top = p }
            top.present(vc, animated: true)
            return true
        }
    }
}
