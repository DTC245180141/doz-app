import AVFoundation
import AVKit
import CoreImage
import SwiftUI
import UIKit
import UniformTypeIdentifiers

enum CapturedMedia {
    case photo(Data)
    case video(URL)
}

struct CameraSessionPreviewView: UIViewRepresentable {
    let session: AVCaptureSession

    func makeUIView(context: Context) -> CameraPreviewUIView {
        let view = CameraPreviewUIView()
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspectFill
        return view
    }

    func updateUIView(_ uiView: CameraPreviewUIView, context: Context) {
        if uiView.previewLayer.session !== session {
            uiView.previewLayer.session = session
        }
    }

    static func dismantleUIView(_ uiView: CameraPreviewUIView, coordinator: ()) {
        uiView.previewLayer.session = nil
    }
}

final class CameraPreviewUIView: UIView {
    override class var layerClass: AnyClass {
        AVCaptureVideoPreviewLayer.self
    }

    var previewLayer: AVCaptureVideoPreviewLayer {
        layer as! AVCaptureVideoPreviewLayer
    }
}

struct InAppCameraSheetView: View {
    @Environment(\.dismiss) private var dismiss

    let allowVideo: Bool
    let onCapture: (CapturedMedia) -> Void

    var body: some View {
        CameraPickerController(allowVideo: allowVideo) { media in
            dismiss()
            if let media {
                onCapture(media)
            }
        }
        .ignoresSafeArea()
    }
}

private struct CameraPickerController: UIViewControllerRepresentable {
    let allowVideo: Bool
    let onFinish: (CapturedMedia?) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onFinish: onFinish)
    }

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.delegate = context.coordinator
        picker.sourceType = UIImagePickerController.isSourceTypeAvailable(.camera) ? .camera : .photoLibrary
        let availableTypes = UIImagePickerController.availableMediaTypes(for: picker.sourceType) ?? []
        let requestedTypes = allowVideo
            ? [UTType.image.identifier, UTType.movie.identifier]
            : [UTType.image.identifier]
        picker.mediaTypes = requestedTypes.filter { availableTypes.contains($0) }
        picker.videoQuality = .typeMedium
        return picker
    }

    func updateUIViewController(_ uiViewController: UIImagePickerController, context: Context) {}

    final class Coordinator: NSObject, UINavigationControllerDelegate, UIImagePickerControllerDelegate {
        private let onFinish: (CapturedMedia?) -> Void

        init(onFinish: @escaping (CapturedMedia?) -> Void) {
            self.onFinish = onFinish
        }

        func imagePickerController(
            _ picker: UIImagePickerController,
            didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]
        ) {
            if let movieURL = info[.mediaURL] as? URL {
                onFinish(.video(movieURL))
            } else if let image = info[.originalImage] as? UIImage,
                      let data = image.jpegData(compressionQuality: 0.9) {
                onFinish(.photo(data))
            } else {
                onFinish(nil)
            }
        }

        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
            onFinish(nil)
        }
    }
}

struct PhotoFilterEditorSheet: View {
    @Environment(\.dismiss) private var dismiss

    let sourceImageData: Data
    let onSave: (Data) -> Void

    @State private var selectedFilter: String?

    private struct Filter: Identifiable {
        let title: String
        let identifier: String?

        var id: String { identifier ?? "original" }
    }

    private let filters: [Filter] = [
        Filter(title: "Original", identifier: nil),
        Filter(title: "Chrome", identifier: "CIPhotoEffectChrome"),
        Filter(title: "Fade", identifier: "CIPhotoEffectFade"),
        Filter(title: "Instant", identifier: "CIPhotoEffectInstant"),
        Filter(title: "Mono", identifier: "CIPhotoEffectMono"),
        Filter(title: "Noir", identifier: "CIPhotoEffectNoir"),
        Filter(title: "Transfer", identifier: "CIPhotoEffectTransfer"),
    ]

    private var previewImage: UIImage? {
        Self.filteredImage(data: sourceImageData, filterName: selectedFilter)
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                Group {
                    if let previewImage {
                        Image(uiImage: previewImage)
                            .resizable()
                            .scaledToFit()
                    } else {
                        VStack(spacing: 8) {
                            Image(systemName: "photo")
                            Text("Không thể mở ảnh")
                        }
                        .foregroundColor(AppPalette.textSecondary)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color.black.opacity(0.9))
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(filters) { filter in
                            Button {
                                selectedFilter = filter.identifier
                            } label: {
                                Text(filter.title)
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(selectedFilter == filter.identifier ? .white : AppPalette.textPrimary)
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 9)
                                    .background(
                                        selectedFilter == filter.identifier
                                            ? AppPalette.primary
                                            : AppPalette.surfaceElevated
                                    )
                                    .clipShape(Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(16)
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Bộ lọc ảnh")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") {
                        if let previewImage,
                           let data = previewImage.jpegData(compressionQuality: 0.9) {
                            onSave(data)
                        }
                        dismiss()
                    }
                    .disabled(previewImage == nil)
                }
            }
        }
    }

    private static func filteredImage(data: Data, filterName: String?) -> UIImage? {
        guard let image = UIImage(data: data) else { return nil }
        guard let filterName else { return image }
        guard let input = CIImage(data: data),
              let filter = CIFilter(name: filterName) else {
            return image
        }
        filter.setValue(input, forKey: kCIInputImageKey)
        guard let output = filter.outputImage,
              let cgImage = CIContext().createCGImage(output, from: output.extent) else {
            return image
        }
        return UIImage(cgImage: cgImage, scale: image.scale, orientation: image.imageOrientation)
    }
}

struct FullScreenVideoPlayerSheet: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var engineManager: EngineManager

    let videoPath: String
    var title: String = "Video"

    @State private var player: AVPlayer?

    var body: some View {
        NavigationStack {
            Group {
                if let player {
                    VideoPlayer(player: player)
                        .background(Color.black)
                } else {
                    VStack(spacing: 8) {
                        Image(systemName: "video.slash")
                        Text("Không thể phát video")
                    }
                    .foregroundColor(.white)
                }
            }
            .background(Color.black.ignoresSafeArea())
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Đóng") {
                        player?.pause()
                        dismiss()
                    }
                }
            }
            .task(id: videoPath) {
                let item: AVPlayerItem?
                if let url = URL(string: videoPath), url.isFileURL {
                    item = AVPlayerItem(url: url)
                } else {
                    item = engineManager.makeProtectedPlayerItem(for: videoPath)
                }
                guard let item else { return }
                let newPlayer = AVPlayer(playerItem: item)
                player = newPlayer
                newPlayer.play()
            }
            .onDisappear {
                player?.pause()
                player = nil
            }
        }
    }
}

enum VideoExportQualityPreset: String, CaseIterable, Identifiable {
    case sd480
    case hd720
    case hd1080

    var id: String { rawValue }

    var label: String {
        switch self {
        case .sd480: return "480p"
        case .hd720: return "720p"
        case .hd1080: return "1080p"
        }
    }

    var exportPresetName: String {
        switch self {
        case .sd480: return AVAssetExportPreset640x480
        case .hd720: return AVAssetExportPreset1280x720
        case .hd1080: return AVAssetExportPreset1920x1080
        }
    }
}

enum NativeVideoExporter {
    @MainActor
    static func exportStandardMp4(
        sourceUrl: URL,
        quality: VideoExportQualityPreset,
        onProgress: @escaping @MainActor (Double) -> Void
    ) async throws -> URL {
        let asset = AVURLAsset(url: sourceUrl)
        let preset = AVAssetExportSession.exportPresets(compatibleWith: asset)
            .contains(quality.exportPresetName)
            ? quality.exportPresetName
            : AVAssetExportPresetMediumQuality
        guard let exporter = AVAssetExportSession(asset: asset, presetName: preset) else {
            throw VideoExportError.cannotCreateExporter
        }

        let outputURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("doffzuck_export_\(UUID().uuidString).mp4")
        exporter.outputURL = outputURL
        exporter.outputFileType = .mp4
        exporter.shouldOptimizeForNetworkUse = true

        let progressTask = Task { @MainActor in
            while !Task.isCancelled,
                  exporter.status != .completed,
                  exporter.status != .failed,
                  exporter.status != .cancelled {
                onProgress(Double(exporter.progress))
                try? await Task.sleep(nanoseconds: 200_000_000)
            }
        }
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            exporter.exportAsynchronously {
                continuation.resume()
            }
        }
        progressTask.cancel()

        guard exporter.status == .completed else {
            try? FileManager.default.removeItem(at: outputURL)
            throw exporter.error ?? VideoExportError.exportFailed
        }
        onProgress(1)
        return outputURL
    }

    private enum VideoExportError: LocalizedError {
        case cannotCreateExporter
        case exportFailed

        var errorDescription: String? {
            switch self {
            case .cannotCreateExporter: return "Không thể khởi tạo bộ mã hóa video."
            case .exportFailed: return "Không thể xuất video MP4."
            }
        }
    }
}
