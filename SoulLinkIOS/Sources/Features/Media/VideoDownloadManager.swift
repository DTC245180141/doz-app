import Foundation
import Photos
import SwiftUI
import UIKit

/// Quản lý tải video (Clips/Reels) chạy nền toàn ứng dụng Meyin và lưu vào ứng dụng Ảnh (Photos).
/// Theo dõi tiến trình byte thực tế qua `URLSessionDownloadDelegate` và hiển thị thanh tiến trình nổi phía dưới màn hình.
@MainActor
final class VideoDownloadManager: NSObject, ObservableObject {
    static let shared = VideoDownloadManager()

    enum DownloadState: Equatable {
        case idle
        case downloading(progress: Double?, label: String)
        case success(message: String)
        case error(message: String)
    }

    @Published private(set) var state: DownloadState = .idle
    @Published var showPermissionDeniedAlert: Bool = false

    private var session: URLSession?
    private var activeTask: URLSessionDownloadTask?
    private var watermarkExporter: MeyinWatermarkExporter?
    private var lastClip: FeedPostRecord?
    private var activeToken: UUID = UUID()
    private var lastEmittedPercent: Int = -1
    private var autoHideTask: Task<Void, Never>?

    private override init() {
        super.init()
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 30
        config.timeoutIntervalForResource = 300
        self.session = URLSession(configuration: config, delegate: self, delegateQueue: nil)
    }

    /// Kiểm tra điều kiện cho phép tải video bài viết/clip.
    static func isBlockedBySystemMusic(_ clip: FeedPostRecord) -> Bool {
        let musicIdTrimmed = clip.musicId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return clip.hasMusic || !musicIdTrimmed.isEmpty
    }

    static func canDownload(_ clip: FeedPostRecord) -> Bool {
        let hasVideo = !(clip.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        return hasVideo && clip.allowDownload && !isBlockedBySystemMusic(clip)
    }

    /// Bắt đầu tải video về Ảnh (Photos). Chạy độc lập nên không bị hủy khi đóng Share sheet.
    func startDownload(clip: FeedPostRecord) {
        if Self.isBlockedBySystemMusic(clip) {
            HapticFeedback.error()
            state = .error(message: "Không thể tải video có nhạc bản quyền hệ thống.")
            return
        }
        guard clip.allowDownload else {
            HapticFeedback.error()
            state = .error(message: "Tác giả đã tắt quyền tải xuống video này.")
            return
        }
        guard let rawPath = clip.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines),
              !rawPath.isEmpty else {
            HapticFeedback.error()
            state = .error(message: "Đường dẫn video không hợp lệ.")
            return
        }

        lastClip = clip
        let currentToken = UUID()
        activeToken = currentToken
        autoHideTask?.cancel()
        activeTask?.cancel()
        activeTask = nil
        watermarkExporter?.cancel()
        watermarkExporter = nil
        lastEmittedPercent = -1

        Task { [weak self] in
            guard let self else { return }
            let authStatus = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
            guard self.activeToken == currentToken else { return }
            guard authStatus == .authorized || authStatus == .limited else {
                HapticFeedback.error()
                self.showPermissionDeniedAlert = true
                return
            }
            self.beginURLSessionDownload(rawPath: rawPath, token: currentToken)
        }
    }

    func cancelDownload() {
        autoHideTask?.cancel()
        activeToken = UUID()
        activeTask?.cancel()
        activeTask = nil
        watermarkExporter?.cancel()
        watermarkExporter = nil
        lastEmittedPercent = -1
        withAnimation(.easeInOut(duration: 0.2)) {
            state = .idle
        }
    }

    func retryLastDownload() {
        guard let clip = lastClip else { return }
        startDownload(clip: clip)
    }

    func dismissStatus() {
        if case .downloading = state { return }
        autoHideTask?.cancel()
        withAnimation(.easeInOut(duration: 0.2)) {
            state = .idle
        }
    }

    func openAppSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }

    private func beginURLSessionDownload(rawPath: String, token: UUID) {
        guard let request = buildAuthorizedRequest(rawPath: rawPath) else {
            HapticFeedback.error()
            state = .error(message: "Không thể tạo yêu cầu tải video.")
            return
        }

        withAnimation(.easeInOut(duration: 0.2)) {
            state = .downloading(progress: nil, label: "Đang tải video...")
        }

        guard let task = session?.downloadTask(with: request) else {
            state = .error(message: "Không thể khởi tạo trình tải xuống.")
            return
        }
        task.taskDescription = token.uuidString
        activeTask = task
        task.resume()
    }

    private func buildAuthorizedRequest(rawPath: String) -> URLRequest? {
        if let engine = EngineManager.shared.engine,
           let auth = try? engine.getMediaAuthHeaders(pathOrUrl: rawPath),
           let url = URL(string: auth.fullUrl) {
            var request = URLRequest(url: url)
            request.httpMethod = "GET"
            if !auth.authorization.isEmpty {
                request.setValue(auth.authorization, forHTTPHeaderField: "Authorization")
            }
            if !auth.deviceId.isEmpty {
                request.setValue(auth.deviceId, forHTTPHeaderField: "X-Device-Id")
                request.setValue(auth.deviceId, forHTTPHeaderField: "x-device-id")
            }
            if !auth.timestamp.isEmpty {
                request.setValue(auth.timestamp, forHTTPHeaderField: "x-timestamp")
            }
            if !auth.nonce.isEmpty {
                request.setValue(auth.nonce, forHTTPHeaderField: "x-nonce")
            }
            if !auth.signature.isEmpty {
                request.setValue(auth.signature, forHTTPHeaderField: "x-signature")
            }
            request.setValue("ios", forHTTPHeaderField: "X-Platform")
            return request
        }

        guard let url = URL(string: rawPath) else { return nil }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.setValue("ios", forHTTPHeaderField: "X-Platform")
        return request
    }

    private func saveTempVideoToPhotos(tempFileURL: URL, token: UUID) async {
        let outputURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("Meyin_wm_\(UUID().uuidString).mp4")
        let authorHandle = resolvedAuthorHandle()
        let exporter = MeyinWatermarkExporter()
        watermarkExporter = exporter

        defer {
            try? FileManager.default.removeItem(at: tempFileURL)
            try? FileManager.default.removeItem(at: outputURL)
            if watermarkExporter === exporter {
                watermarkExporter = nil
            }
        }

        // Giai đoạn 2 (50% -> 100%): Chèn watermark logo chữ Y xoay bằng AVFoundation
        if activeToken == token {
            lastEmittedPercent = 50
            state = .downloading(progress: 0.5, label: "Đang chèn logo...")
        }

        do {
            try await exporter.exportVideoWithWatermark(
                inputURL: tempFileURL,
                outputURL: outputURL,
                authorHandle: authorHandle,
                jumpOppositeCorner: true
            ) { [weak self] exportProgress in
                let combined = min(max(0.5 + exportProgress * 0.48, 0.5), 0.98)
                Task { @MainActor [weak self] in
                    guard let self, self.activeToken == token else { return }
                    let pct = Int((combined * 100.0).rounded(.down))
                    if pct != self.lastEmittedPercent {
                        self.lastEmittedPercent = pct
                        self.state = .downloading(progress: combined, label: "Đang chèn logo...")
                    }
                }
            }

            guard activeToken == token else { return }

            try await PHPhotoLibrary.shared().performChanges {
                PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: outputURL)
            }
            guard activeToken == token else { return }
            activeTask = nil
            HapticFeedback.success()
            withAnimation(.easeInOut(duration: 0.2)) {
                state = .success(message: "Đã lưu vào Ảnh")
            }
            autoHideTask?.cancel()
            autoHideTask = Task { [weak self] in
                try? await Task.sleep(nanoseconds: 2_600_000_000)
                guard let self, !Task.isCancelled, self.activeToken == token else { return }
                await MainActor.run {
                    withAnimation(.easeInOut(duration: 0.25)) {
                        self.state = .idle
                    }
                }
            }
        } catch MeyinWatermarkError.cancelled {
            if activeToken == token {
                activeTask = nil
                withAnimation(.easeInOut(duration: 0.2)) {
                    state = .idle
                }
            }
        } catch {
            guard activeToken == token else { return }
            activeTask = nil
            HapticFeedback.error()
            let detail = error.localizedDescription
            let message = detail.isEmpty ? "Không thể lưu video vào Ảnh." : detail
            withAnimation(.easeInOut(duration: 0.2)) {
                state = .error(message: message)
            }
        }
    }

    private func resolvedAuthorHandle() -> String {
        guard let clip = lastClip else { return "Meyin" }
        let username = clip.authorUsername.trimmingCharacters(in: .whitespacesAndNewlines)
        if !username.isEmpty { return username }
        let display = clip.authorDisplayName.trimmingCharacters(in: .whitespacesAndNewlines)
        return display.isEmpty ? "Meyin" : display
    }

    private func handleProgressUpdate(fraction: Double?, tokenString: String?) {
        guard let tokenString, tokenString == activeToken.uuidString else { return }
        // Giai đoạn 1 (0% -> 50%): Tải tệp gốc từ máy chủ về thư mục tạm
        if let fraction {
            let scaled = min(max(fraction, 0.0), 1.0) * 0.5
            let pct = Int((scaled * 100.0).rounded(.down))
            if pct != lastEmittedPercent || pct == 50 {
                lastEmittedPercent = pct
                state = .downloading(progress: scaled, label: "Đang tải video...")
            }
        } else if lastEmittedPercent == -1 {
            state = .downloading(progress: nil, label: "Đang tải video...")
        }
    }

    private func handleTaskFailure(message: String, tokenString: String?) {
        guard let tokenString, tokenString == activeToken.uuidString else { return }
        activeTask = nil
        HapticFeedback.error()
        withAnimation(.easeInOut(duration: 0.2)) {
            state = .error(message: message)
        }
    }
}

extension VideoDownloadManager: URLSessionDownloadDelegate {
    nonisolated func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didWriteData bytesWritten: Int64,
        totalBytesWritten: Int64,
        totalBytesExpectedToWrite: Int64
    ) {
        let tokenString = downloadTask.taskDescription
        let fraction: Double?
        if totalBytesExpectedToWrite > 0 {
            let raw = Double(totalBytesWritten) / Double(totalBytesExpectedToWrite)
            fraction = min(max(raw, 0.0), 1.0)
        } else {
            fraction = nil
        }

        Task { @MainActor [weak self] in
            self?.handleProgressUpdate(fraction: fraction, tokenString: tokenString)
        }
    }

    nonisolated func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didFinishDownloadingTo location: URL
    ) {
        let tokenString = downloadTask.taskDescription
        let httpStatus = (downloadTask.response as? HTTPURLResponse)?.statusCode ?? 200
        if !(200...299).contains(httpStatus) {
            let msg = "Tải video thất bại (HTTP \(httpStatus))."
            Task { @MainActor [weak self] in
                self?.handleTaskFailure(message: msg, tokenString: tokenString)
            }
            return
        }

        let fileName = "Meyin_\(UUID().uuidString).mp4"
        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent(fileName)
        do {
            if FileManager.default.fileExists(atPath: tempURL.path) {
                try FileManager.default.removeItem(at: tempURL)
            }
            try FileManager.default.moveItem(at: location, to: tempURL)
        } catch {
            let msg = "Không thể lưu tạm tệp video."
            Task { @MainActor [weak self] in
                self?.handleTaskFailure(message: msg, tokenString: tokenString)
            }
            return
        }

        guard let tokenString, let token = UUID(uuidString: tokenString) else {
            try? FileManager.default.removeItem(at: tempURL)
            return
        }

        Task { @MainActor [weak self] in
            guard let self, self.activeToken == token else {
                try? FileManager.default.removeItem(at: tempURL)
                return
            }
            await self.saveTempVideoToPhotos(tempFileURL: tempURL, token: token)
        }
    }

    nonisolated func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        didCompleteWithError error: Error?
    ) {
        guard let error else { return }
        let nsError = error as NSError
        if nsError.domain == NSURLErrorDomain && nsError.code == NSURLErrorCancelled {
            return
        }
        let tokenString = task.taskDescription
        let detail = error.localizedDescription
        let message = detail.isEmpty ? "Không thể tải video. Vui lòng thử lại." : detail
        Task { @MainActor [weak self] in
            self?.handleTaskFailure(message: message, tokenString: tokenString)
        }
    }
}

/// Thanh tiến trình tải video nổi gắn ở cạnh dưới màn hình chính (trên safe area / tab bar).
struct FloatingVideoDownloadBarHost: View {
    @ObservedObject private var manager = VideoDownloadManager.shared

    var body: some View {
        Group {
            switch manager.state {
            case .idle:
                EmptyView()
            case let .downloading(progress, label):
                DownloadingVideoBarView(
                    label: label,
                    progress: progress,
                    onCancel: {
                        HapticFeedback.light()
                        manager.cancelDownload()
                    }
                )
                .transition(.move(edge: .bottom).combined(with: .opacity))
            case let .success(message):
                SuccessVideoBarView(
                    message: message,
                    onDismiss: { manager.dismissStatus() }
                )
                .transition(.move(edge: .bottom).combined(with: .opacity))
            case let .error(message):
                ErrorVideoBarView(
                    message: message,
                    onRetry: {
                        HapticFeedback.light()
                        manager.retryLastDownload()
                    },
                    onDismiss: {
                        HapticFeedback.light()
                        manager.dismissStatus()
                    }
                )
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .alert("Cần quyền Thư viện ảnh", isPresented: $manager.showPermissionDeniedAlert) {
            Button("Mở Cài đặt") {
                manager.openAppSettings()
            }
            Button("Để sau", role: .cancel) {}
        } message: {
            Text("Vui lòng cho phép Meyin thêm ảnh/video trong Cài đặt để lưu video vào ứng dụng Ảnh.")
        }
    }
}

private struct DownloadingVideoBarView: View {
    let label: String
    let progress: Double?
    let onCancel: () -> Void

    private var percentText: String {
        guard let progress else { return "Đang xử lý..." }
        let pct = Int((progress * 100.0).rounded(.down))
        return "\(min(max(pct, 0), 100))%"
    }

    var body: some View {
        VStack(spacing: 6) {
            HStack(spacing: 10) {
                Image(systemName: "arrow.down.circle.fill")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.primary)
                Text(label)
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                Spacer(minLength: 4)
                Text(percentText)
                    .font(.caption.weight(.bold))
                    .foregroundColor(AppPalette.primary)
                    .monospacedDigit()
                Button(action: onCancel) {
                    Image(systemName: "xmark")
                        .font(.caption.weight(.bold))
                        .foregroundColor(AppPalette.textSecondary)
                        .frame(width: 24, height: 24)
                }
                .buttonStyle(.plain)
            }

            if let progress {
                ProgressView(value: progress, total: 1.0)
                    .tint(AppPalette.primary)
            } else {
                ProgressView()
                    .tint(AppPalette.primary)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AppPalette.border, lineWidth: 0.5)
        )
    }
}

private struct SuccessVideoBarView: View {
    let message: String
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "checkmark.circle.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.success)
            Text(message)
                .font(.caption.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)
                .lineLimit(1)
            Spacer(minLength: 4)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AppPalette.success.opacity(0.45), lineWidth: 0.5)
        )
        .onTapGesture(perform: onDismiss)
    }
}

private struct ErrorVideoBarView: View {
    let message: String
    let onRetry: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.danger)
            Text(message)
                .font(.caption.weight(.medium))
                .foregroundColor(AppPalette.textPrimary)
                .lineLimit(2)
            Spacer(minLength: 4)
            Button(action: onRetry) {
                Text("Thử lại")
                    .font(.caption2.weight(.bold))
                    .foregroundColor(AppPalette.primary)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 5)
                    .background(AppPalette.primary.opacity(0.14))
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            }
            .buttonStyle(.plain)
            Button(action: onDismiss) {
                Image(systemName: "xmark")
                    .font(.caption.weight(.bold))
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(width: 24, height: 24)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AppPalette.danger.opacity(0.5), lineWidth: 0.5)
        )
    }
}
