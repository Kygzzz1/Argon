import SwiftUI
import WebKit

@main
struct ArgonApp: App {
    var body: some Scene {
        WindowGroup { BrowserView().preferredColorScheme(.dark) }
    }
}

struct Bookmark: Codable, Hashable {
    var title: String
    var url: String
}

final class Tab: Identifiable {
    let id = UUID()
    let web: WKWebView
    var title = "Neuer Tab"
    var url = ""
    var progress = 0.0
    var canBack = false
    var canForward = false
    var onChange: () -> Void = {}
    private var observers: [NSKeyValueObservation] = []

    init(config: WKWebViewConfiguration) {
        web = WKWebView(frame: .zero, configuration: config)
        web.allowsBackForwardNavigationGestures = true
        observers = [
            web.observe(\.title) { [weak self] w, _ in self?.title = w.title ?? "Neuer Tab"; self?.onChange() },
            web.observe(\.url) { [weak self] w, _ in self?.url = w.url?.absoluteString ?? ""; self?.onChange() },
            web.observe(\.estimatedProgress) { [weak self] w, _ in self?.progress = w.estimatedProgress; self?.onChange() },
            web.observe(\.canGoBack) { [weak self] w, _ in self?.canBack = w.canGoBack; self?.onChange() },
            web.observe(\.canGoForward) { [weak self] w, _ in self?.canForward = w.canGoForward; self?.onChange() }
        ]
    }
}

final class BrowserModel: ObservableObject {
    static let engines: [(String, String)] = [
        ("DuckDuckGo", "https://duckduckgo.com/?q="), ("Brave", "https://search.brave.com/search?q="),
        ("Google", "https://www.google.com/search?q="), ("Bing", "https://www.bing.com/search?q="),
        ("Startpage", "https://www.startpage.com/do/search?q="), ("Ecosia", "https://www.ecosia.org/search?q=")
    ]
    static let bangs: [String: String] = [
        "g": "https://www.google.com/search?q=", "yt": "https://www.youtube.com/results?search_query=",
        "tt": "https://www.tiktok.com/search?q=", "w": "https://de.wikipedia.org/w/index.php?search=",
        "gh": "https://github.com/search?q=", "a": "https://www.amazon.de/s?k="
    ]

    @Published var tabs: [Tab] = []
    @Published var current: Tab?
    @Published var engine = "DuckDuckGo" { didSet { UserDefaults.standard.set(engine, forKey: "engine") } }
    @Published var bookmarks: [Bookmark] = [] {
        didSet { UserDefaults.standard.set(try? JSONEncoder().encode(bookmarks), forKey: "bookmarks") }
    }
    let config = WKWebViewConfiguration()

    init() {
        engine = UserDefaults.standard.string(forKey: "engine") ?? "DuckDuckGo"
        if let data = UserDefaults.standard.data(forKey: "bookmarks"),
           let saved = try? JSONDecoder().decode([Bookmark].self, from: data) { bookmarks = saved }
        newTab()
        loadRules()
    }

    // Adblock: Regeln aus rules.json (wird beim Bauen erzeugt)
    private func loadRules() {
        guard let path = Bundle.main.path(forResource: "rules", ofType: "json"),
              let json = try? String(contentsOfFile: path) else { return }
        WKContentRuleListStore.default().compileContentRuleList(forIdentifier: "argon", encodedContentRuleList: json) { [weak self] list, _ in
            guard let self = self, let list = list else { return }
            DispatchQueue.main.async { self.config.userContentController.add(list) }
        }
    }

    func newTab(_ url: String = "https://duckduckgo.com") {
        let tab = Tab(config: config)
        tab.onChange = { [weak self] in self?.objectWillChange.send() }
        tabs.append(tab)
        current = tab
        if let target = URL(string: url) { tab.web.load(URLRequest(url: target)) }
    }

    func select(_ tab: Tab) { current = tab }

    func close(at offsets: IndexSet) {
        let removed = offsets.map { tabs[$0] }
        tabs.remove(atOffsets: offsets)
        if tabs.isEmpty { newTab() }
        else if let current = current, removed.contains(where: { $0 === current }) { self.current = tabs.last }
    }

    func toUrl(_ text: String) -> URL? {
        let t = text.trimmingCharacters(in: .whitespaces)
        if t.contains("://") { return URL(string: t) }
        let words = t.split(separator: " ").map(String.init)
        if let bang = words.first(where: { $0.count > 1 && $0.hasPrefix("!") && Self.bangs[String($0.dropFirst())] != nil }) {
            let query = words.filter { $0 != bang }.joined(separator: " ")
            let base = Self.bangs[String(bang.dropFirst())] ?? ""
            return URL(string: base + (query.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? ""))
        }
        if !t.contains(" ") && t.contains(".") { return URL(string: "https://" + t) }
        let base = Self.engines.first(where: { $0.0 == engine })?.1 ?? Self.engines[0].1
        return URL(string: base + (t.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? ""))
    }

    func go(_ text: String) {
        guard !text.isEmpty, let url = toUrl(text) else { return }
        current?.web.load(URLRequest(url: url))
    }

    func addBookmark() {
        guard let tab = current, !tab.url.isEmpty, !bookmarks.contains(where: { $0.url == tab.url }) else { return }
        bookmarks.append(Bookmark(title: tab.title, url: tab.url))
    }
}

struct WebHost: UIViewRepresentable {
    let web: WKWebView
    func makeUIView(context: Context) -> WKWebView { web }
    func updateUIView(_ view: WKWebView, context: Context) {}
}

struct BrowserView: View {
    @StateObject private var model = BrowserModel()
    @State private var address = ""
    @State private var showTabs = false
    @FocusState private var focused: Bool
    private let accent = Color(red: 0.3, green: 0.76, blue: 1)

    var body: some View {
        VStack(spacing: 0) {
            TextField("Suchen oder Adresse eingeben", text: $address)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .keyboardType(.webSearch)
                .focused($focused)
                .onSubmit { model.go(address); focused = false }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .background(Color(red: 0.11, green: 0.15, blue: 0.26), in: Capsule())
                .padding(10)
            if let tab = model.current, tab.progress < 1 {
                ProgressView(value: tab.progress).tint(accent)
            }
            ZStack {
                ForEach(model.tabs) { tab in
                    WebHost(web: tab.web)
                        .opacity(tab === model.current ? 1 : 0)
                        .allowsHitTesting(tab === model.current)
                }
            }
            toolbar
        }
        .background(Color(red: 0.04, green: 0.08, blue: 0.25).ignoresSafeArea())
        .onChange(of: model.current?.url) { _ in if !focused { address = model.current?.url ?? "" } }
        .onChange(of: model.current?.id) { _ in address = model.current?.url ?? "" }
        .sheet(isPresented: $showTabs) { tabsSheet }
    }

    private func icon(_ name: String) -> some View {
        Image(systemName: name).frame(maxWidth: .infinity, minHeight: 44)
    }

    private var toolbar: some View {
        HStack {
            Button { model.current?.web.goBack() } label: { icon("chevron.left") }
                .disabled(!(model.current?.canBack ?? false))
            Button { model.current?.web.goForward() } label: { icon("chevron.right") }
                .disabled(!(model.current?.canForward ?? false))
            Button { model.current?.web.reload() } label: { icon("arrow.clockwise") }
            Button { model.addBookmark() } label: { icon("star") }
            Button { showTabs = true } label: { icon("square.on.square") }
            Menu {
                Button("Neuer Tab") { model.newTab() }
                Menu("Lesezeichen") {
                    ForEach(model.bookmarks, id: \.self) { mark in
                        Button(mark.title) { model.go(mark.url) }
                    }
                    Button("Alle löschen", role: .destructive) { model.bookmarks = [] }
                }
                Picker("Suchmaschine", selection: $model.engine) {
                    ForEach(BrowserModel.engines.map { $0.0 }, id: \.self) { Text($0).tag($0) }
                }
            } label: { icon("ellipsis") }
        }
        .tint(accent)
        .padding(.vertical, 4)
        .background(Color(red: 0.02, green: 0.04, blue: 0.11))
    }

    private var tabsSheet: some View {
        NavigationView {
            List {
                ForEach(model.tabs) { tab in
                    Button(tab.title) { model.select(tab); showTabs = false }
                }
                .onDelete { model.close(at: $0) }
            }
            .navigationTitle("Tabs")
            .toolbar { Button("Neuer Tab") { model.newTab(); showTabs = false } }
        }
    }
}
