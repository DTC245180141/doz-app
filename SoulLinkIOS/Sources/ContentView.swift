import SwiftUI
import UIKit

@MainActor
final class SoulLinkBootstrapViewModel: ObservableObject {
    @Published var apiBaseUrl: String = "https://api.duanlqd.tech"
    @Published var coreInitialized: Bool = false
    @Published var coreStatus: CoreStatusDto?
    @Published var initError: String?

    @Published var isPinging: Bool = false
    @Published var pingResultText: String?

    @Published var accessKey: String = ""
    @Published var isVerifyingGate: Bool = false
    @Published var gateStatusText: String?

    @Published var username: String = ""
    @Published var password: String = ""
    @Published var isLoggingIn: Bool = false
    @Published var authSession: AuthSessionDto?
    @Published var authMessage: String?

    private var engine: SoulLinkEngine?

    init() {
        initializeEngine()
    }

    func initializeEngine() {
        do {
            let appSupport = try FileManager.default.url(
                for: .applicationSupportDirectory,
                in: .userDomainMask,
                appropriateFor: nil,
                create: true
            )
            let dataDir = appSupport.appendingPathComponent("SoulLinkCore", isDirectory: true)
            try FileManager.default.createDirectory(at: dataDir, withIntermediateDirectories: true)

            let created = try SoulLinkEngine(dataDir: dataDir.path, apiBaseUrl: apiBaseUrl)
            let vendorId = UIDevice.current.identifierForVendor?.uuidString ?? UUID().uuidString
            created.setDeviceFingerprint(fingerprint: vendorId)

            self.engine = created
            self.coreStatus = created.getCoreStatus()
            self.coreInitialized = true
            self.initError = nil
        } catch {
            self.coreInitialized = false
            self.coreStatus = nil
            self.initError = formatCoreError(error)
        }
    }

    func refreshStatus() {
        guard let engine else { return }
        self.coreStatus = engine.getCoreStatus()
    }

    func pingServer() async {
        guard let engine else {
            pingResultText = "Rust Core chưa khởi tạo."
            return
        }
        guard !isPinging else { return }

        isPinging = true
        defer { isPinging = false }

        do {
            let cleanedUrl = apiBaseUrl.trimmingCharacters(in: .whitespacesAndNewlines)
            try engine.setApiBaseUrl(url: cleanedUrl)

            let startedAt = Date()
            let clockOffsetSecs = try await engine.syncServerClock()
            let elapsedMs = Int(Date().timeIntervalSince(startedAt) * 1000)

            self.coreStatus = engine.getCoreStatus()
            self.pingResultText = "OK (\(elapsedMs) ms) • Clock offset: \(clockOffsetSecs)s"
        } catch {
            self.pingResultText = "Ping thất bại: \(formatCoreError(error))"
        }
    }

    func verifyGateKey() async {
        guard let engine else {
            gateStatusText = "Rust Core chưa khởi tạo."
            return
        }
        let trimmedKey = accessKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedKey.isEmpty else {
            gateStatusText = "Vui lòng nhập Access Key."
            return
        }
        guard !isVerifyingGate else { return }

        isVerifyingGate = true
        defer { isVerifyingGate = false }

        do {
            let totalRamMb = Int64(ProcessInfo.processInfo.physicalMemory / (1024 * 1024))
            _ = try await engine.verifyAccessKey(
                accessKey: trimmedKey,
                deviceModel: UIDevice.current.model,
                manufacturer: "Apple",
                androidSdk: 0,
                totalRamMb: totalRamMb
            )
            self.coreStatus = engine.getCoreStatus()
            self.gateStatusText = "Developer Gate đã mở khóa (stage: \(self.coreStatus?.stage ?? "AUTH"))."
        } catch {
            self.gateStatusText = "Xác thực Gate lỗi: \(formatCoreError(error))"
        }
    }

    func login() async {
        guard let engine else {
            authMessage = "Rust Core chưa khởi tạo."
            return
        }
        let trimmedUsername = username.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedUsername.isEmpty, !password.isEmpty else {
            authMessage = "Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu."
            return
        }
        guard !isLoggingIn else { return }

        isLoggingIn = true
        defer { isLoggingIn = false }

        do {
            let session = try await engine.login(
                username: trimmedUsername,
                password: password,
                acceptedTermsVersion: nil
            )
            self.authSession = session
            self.coreStatus = engine.getCoreStatus()
            self.authMessage = "Đăng nhập thành công: \(session.displayName) (@\(session.username))"
            self.password = ""
        } catch {
            self.authMessage = "Đăng nhập thất bại: \(formatCoreError(error))"
        }
    }

    func logout() {
        guard let engine else { return }
        do {
            try engine.logout()
            self.authSession = nil
            self.coreStatus = engine.getCoreStatus()
            self.authMessage = "Đã đăng xuất."
        } catch {
            self.authMessage = "Lỗi đăng xuất: \(formatCoreError(error))"
        }
    }

    private func formatCoreError(_ error: Error) -> String {
        if let coreError = error as? SoulLinkError {
            switch coreError {
            case .Storage(let reason):
                return "Storage: \(reason)"
            case .Crypto(let reason):
                return "Crypto: \(reason)"
            case .Network(let reason):
                return "Network: \(reason)"
            case .Api(let code, let detail):
                return "API [\(code)]: \(detail)"
            case .InvalidInput(let reason):
                return "Invalid input: \(reason)"
            }
        }
        return error.localizedDescription
    }
}

struct ContentView: View {
    @StateObject private var vm = SoulLinkBootstrapViewModel()

    var body: some View {
        NavigationView {
            Form {
                Section("Trạng thái Rust Core (soullink_core)") {
                    HStack {
                        Text("Khởi tạo")
                        Spacer()
                        Label(
                            vm.coreInitialized ? "Sẵn sàng" : "Lỗi",
                            systemImage: vm.coreInitialized ? "checkmark.circle.fill" : "xmark.octagon.fill"
                        )
                        .foregroundColor(vm.coreInitialized ? .green : .red)
                    }

                    if let status = vm.coreStatus {
                        LabeledContent("Phiên bản Core", value: status.coreVersion)
                        LabeledContent("Stage", value: status.stage)
                        LabeledContent("API Base URL", value: status.apiBaseUrl)
                        LabeledContent("Device ID", value: status.deviceId)
                        VStack(alignment: .leading, spacing: 4) {
                            Text("X25519 Public Key")
                                .font(.caption)
                                .foregroundColor(.secondary)
                            Text(status.publicKeyX25519)
                                .font(.caption2.monospaced())
                                .textSelection(.enabled)
                        }
                    }

                    if let initError = vm.initError {
                        Text(initError)
                            .font(.footnote)
                            .foregroundColor(.red)
                    }

                    Button("Khởi tạo lại Core") {
                        vm.initializeEngine()
                    }
                }

                Section("Kiểm tra kết nối Server") {
                    TextField("API Base URL", text: $vm.apiBaseUrl)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)

                    Button {
                        Task { await vm.pingServer() }
                    } label: {
                        HStack {
                            Text("Ping https://api.duanlqd.tech")
                            Spacer()
                            if vm.isPinging {
                                ProgressView()
                            }
                        }
                    }
                    .disabled(vm.isPinging || !vm.coreInitialized)

                    if let pingResult = vm.pingResultText {
                        Text(pingResult)
                            .font(.footnote)
                            .foregroundColor(pingResult.hasPrefix("OK") ? .green : .orange)
                    }
                }

                if vm.coreStatus?.stage == "GATE" {
                    Section("Developer Gate (Zero-Trust)") {
                        SecureField("Access Key", text: $vm.accessKey)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()

                        Button {
                            Task { await vm.verifyGateKey() }
                        } label: {
                            HStack {
                                Text("Mở khóa Gate")
                                Spacer()
                                if vm.isVerifyingGate {
                                    ProgressView()
                                }
                            }
                        }
                        .disabled(vm.isVerifyingGate || !vm.coreInitialized)

                        if let gateText = vm.gateStatusText {
                            Text(gateText)
                                .font(.footnote)
                                .foregroundColor(.secondary)
                        }
                    }
                }

                Section("Đăng nhập DoffZuck") {
                    if let session = vm.authSession {
                        LabeledContent("Tên hiển thị", value: session.displayName)
                        LabeledContent("Username", value: "@\(session.username)")
                        LabeledContent("User ID", value: session.userId)
                        Button("Đăng xuất", role: .destructive) {
                            vm.logout()
                        }
                    } else {
                        TextField("Tên đăng nhập", text: $vm.username)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()

                        SecureField("Mật khẩu", text: $vm.password)

                        Button {
                            Task { await vm.login() }
                        } label: {
                            HStack {
                                Text("Đăng nhập")
                                Spacer()
                                if vm.isLoggingIn {
                                    ProgressView()
                                }
                            }
                        }
                        .disabled(vm.isLoggingIn || !vm.coreInitialized)
                    }

                    if let authMessage = vm.authMessage {
                        Text(authMessage)
                            .font(.footnote)
                            .foregroundColor(vm.authSession != nil ? .green : .red)
                    }
                }
            }
            .navigationTitle("DoffZuck iOS")
        }
    }
}
