import CoreImage
import CoreImage.CIFilterBuiltins
import SwiftUI
import UIKit

// MARK: - CoreImage Color Filter Presets

enum PhotoColorFilterPreset: String, CaseIterable, Identifiable {
    case original
    case vivid
    case warm
    case cool
    case vintage
    case fade
    case mono
    case chrome

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .original: return "Gốc"
        case .vivid: return "Rực rỡ"
        case .warm: return "Ấm áp"
        case .cool: return "Mát lạnh"
        case .vintage: return "Phim cổ"
        case .fade: return "Nhẹ nhàng"
        case .mono: return "Đen trắng"
        case .chrome: return "Tương phản"
        }
    }
}

// MARK: - CoreImage Filter Engine (Reusable Metal-backed CIContext)

final class CoreImageFilterEngine: @unchecked Sendable {
    static let shared = CoreImageFilterEngine()

    private let context: CIContext

    private init() {
        self.context = CIContext(options: [
            .useSoftwareRenderer: false,
            .cacheIntermediates: false,
        ])
    }

    /// Normalizes `UIImage` orientation to `.up` and caps dimensions so CoreImage rendering
    /// stays fast and well within the 150 MB RAM ceiling.
    func normalizedImage(from data: Data, maxDimension: CGFloat = 1440) -> UIImage? {
        guard let raw = UIImage(data: data) else { return nil }
        return resizeAndNormalizeOrientation(raw, maxDimension: maxDimension)
    }

    func resizeAndNormalizeOrientation(_ image: UIImage, maxDimension: CGFloat) -> UIImage {
        let size = image.size
        let longest = max(size.width, size.height)
        let targetSize: CGSize
        if longest > maxDimension && longest > 0 {
            let ratio = maxDimension / longest
            targetSize = CGSize(width: floor(size.width * ratio), height: floor(size.height * ratio))
        } else {
            targetSize = size
        }

        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1.0
        let renderer = UIGraphicsImageRenderer(size: targetSize, format: format)
        return renderer.image { _ in
            image.draw(in: CGRect(origin: .zero, size: targetSize))
        }
    }

    /// Applies a preset color filter plus optional brightness/contrast adjustments off the main thread.
    func applyFilter(
        to image: UIImage,
        preset: PhotoColorFilterPreset,
        brightness: Double = 0.0,
        contrast: Double = 1.0
    ) -> UIImage {
        let needsColorControls = abs(brightness) > 0.005 || abs(contrast - 1.0) > 0.005
        if preset == .original && !needsColorControls {
            return image
        }

        guard let cgSource = image.cgImage else { return image }
        var output = CIImage(cgImage: cgSource)

        switch preset {
        case .original:
            break

        case .vivid:
            let filter = CIFilter.colorControls()
            filter.inputImage = output
            filter.saturation = 1.35
            filter.contrast = 1.12
            if let result = filter.outputImage { output = result }

        case .warm:
            let filter = CIFilter.temperatureAndTint()
            filter.inputImage = output
            filter.neutral = CIVector(x: 6500, y: 0)
            filter.targetNeutral = CIVector(x: 5000, y: 12)
            if let result = filter.outputImage { output = result }

        case .cool:
            let filter = CIFilter.temperatureAndTint()
            filter.inputImage = output
            filter.neutral = CIVector(x: 6500, y: 0)
            filter.targetNeutral = CIVector(x: 8200, y: -6)
            if let result = filter.outputImage { output = result }

        case .vintage:
            let filter = CIFilter.photoEffectTransfer()
            filter.inputImage = output
            if let result = filter.outputImage { output = result }

        case .fade:
            let filter = CIFilter.photoEffectFade()
            filter.inputImage = output
            if let result = filter.outputImage { output = result }

        case .mono:
            let filter = CIFilter.photoEffectNoir()
            filter.inputImage = output
            if let result = filter.outputImage { output = result }

        case .chrome:
            let filter = CIFilter.photoEffectChrome()
            filter.inputImage = output
            if let result = filter.outputImage { output = result }
        }

        if needsColorControls {
            let controls = CIFilter.colorControls()
            controls.inputImage = output
            controls.brightness = Float(brightness)
            controls.contrast = Float(contrast)
            if let result = controls.outputImage { output = result }
        }

        guard let rendered = context.createCGImage(output, from: output.extent) else {
            return image
        }
        return UIImage(cgImage: rendered, scale: 1.0, orientation: .up)
    }

    func renderFilteredUploadData(
        sourceData: Data,
        preset: PhotoColorFilterPreset,
        brightness: Double = 0.0,
        contrast: Double = 1.0
    ) -> Data? {
        guard let base = normalizedImage(from: sourceData, maxDimension: 1080) else {
            return sourceData
        }
        let filtered = applyFilter(
            to: base,
            preset: preset,
            brightness: brightness,
            contrast: contrast
        )
        guard let rawJpeg = filtered.jpegData(compressionQuality: 0.85) else {
            return sourceData
        }
        return LocalMediaProcessor.compressImageForUpload(data: rawJpeg, maxDimension: 1080) ?? rawJpeg
    }
}

// MARK: - Interactive CoreImage Photo Filter Editor Sheet

struct PhotoFilterEditorSheet: View {
    @Environment(\.dismiss) private var dismiss

    let sourceImageData: Data
    let onApply: (Data) -> Void

    @State private var basePreviewImage: UIImage?
    @State private var renderedPreview: UIImage?
    @State private var thumbnails: [PhotoColorFilterPreset: UIImage] = [:]
    @State private var selectedPreset: PhotoColorFilterPreset = .original
    @State private var brightness: Double = 0.0
    @State private var contrast: Double = 1.0
    @State private var isExporting: Bool = false
    @State private var previewTask: Task<Void, Never>?

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                ZStack {
                    Color.black
                    if let renderedPreview {
                        Image(uiImage: renderedPreview)
                            .resizable()
                            .scaledToFit()
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    } else {
                        MeyinLoadingView(tint: .white)
                    }
                }
                .frame(maxWidth: .infinity)
                .frame(minHeight: 280, maxHeight: 380)

                ScrollView {
                    VStack(spacing: 16) {
                        filterPresetsStrip
                        adjustmentsCard
                    }
                    .padding(16)
                }
                .background(AppPalette.background)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Chỉnh màu ảnh")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isExporting)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(isExporting ? "Đang lưu..." : "Áp dụng") {
                        Task { await exportAndDismiss() }
                    }
                    .fontWeight(.semibold)
                    .disabled(isExporting || basePreviewImage == nil)
                }
            }
            .task {
                await preparePreviewAndThumbnails()
            }
            .onChange(of: selectedPreset) { _ in
                updatePreview()
            }
            .onChange(of: brightness) { _ in
                updatePreview()
            }
            .onChange(of: contrast) { _ in
                updatePreview()
            }
            .onDisappear {
                previewTask?.cancel()
                previewTask = nil
            }
        }
    }

    private var filterPresetsStrip: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Bộ lọc màu (CoreImage)")
                .font(.caption.weight(.bold))
                .foregroundColor(AppPalette.textSecondary)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(PhotoColorFilterPreset.allCases) { preset in
                        let isSelected = preset == selectedPreset
                        Button {
                            HapticFeedback.light()
                            selectedPreset = preset
                        } label: {
                            VStack(spacing: 6) {
                                if let thumb = thumbnails[preset] {
                                    Image(uiImage: thumb)
                                        .resizable()
                                        .scaledToFill()
                                        .frame(width: 64, height: 64)
                                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                                .stroke(isSelected ? AppPalette.primary : AppPalette.border.opacity(0.45), lineWidth: isSelected ? 2.5 : 0.75)
                                        )
                                } else {
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(AppPalette.surfaceElevated)
                                        .frame(width: 64, height: 64)
                                }

                                Text(preset.displayName)
                                    .font(.caption2.weight(isSelected ? .bold : .medium))
                                    .foregroundColor(isSelected ? AppPalette.primary : AppPalette.textPrimary)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }

    private var adjustmentsCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Tinh chỉnh ánh sáng")
                    .font(.caption.weight(.bold))
                    .foregroundColor(AppPalette.textSecondary)
                Spacer()
                if abs(brightness) > 0.005 || abs(contrast - 1.0) > 0.005 || selectedPreset != .original {
                    Button("Đặt lại") {
                        HapticFeedback.light()
                        selectedPreset = .original
                        brightness = 0.0
                        contrast = 1.0
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.primary)
                }
            }

            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text("Độ sáng")
                        .font(.caption)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Text(String(format: "%+.0f%%", brightness * 100))
                        .font(.caption.monospacedDigit())
                        .foregroundColor(AppPalette.textSecondary)
                }
                Slider(value: $brightness, in: -0.25...0.25)
                    .tint(AppPalette.primary)
            }

            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text("Tương phản")
                        .font(.caption)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Text(String(format: "%.0f%%", contrast * 100))
                        .font(.caption.monospacedDigit())
                        .foregroundColor(AppPalette.textSecondary)
                }
                Slider(value: $contrast, in: 0.75...1.35)
                    .tint(AppPalette.primary)
            }
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }

    private func preparePreviewAndThumbnails() async {
        let data = sourceImageData
        let prepared: (preview: UIImage?, thumbs: [PhotoColorFilterPreset: UIImage]) = await Task.detached(priority: .userInitiated) {
            let engine = CoreImageFilterEngine.shared
            guard let preview = engine.normalizedImage(from: data, maxDimension: 960) else {
                return (nil, [:])
            }
            let mini = engine.resizeAndNormalizeOrientation(preview, maxDimension: 140)
            var thumbMap: [PhotoColorFilterPreset: UIImage] = [:]
            for preset in PhotoColorFilterPreset.allCases {
                thumbMap[preset] = engine.applyFilter(to: mini, preset: preset)
            }
            return (preview, thumbMap)
        }.value

        self.basePreviewImage = prepared.preview
        self.renderedPreview = prepared.preview
        self.thumbnails = prepared.thumbs
    }

    private func updatePreview() {
        guard let base = basePreviewImage else { return }
        previewTask?.cancel()
        let preset = selectedPreset
        let b = brightness
        let c = contrast
        previewTask = Task.detached(priority: .userInitiated) {
            let output = CoreImageFilterEngine.shared.applyFilter(
                to: base,
                preset: preset,
                brightness: b,
                contrast: c
            )
            guard !Task.isCancelled else { return }
            await MainActor.run {
                guard !Task.isCancelled else { return }
                self.renderedPreview = output
            }
        }
    }

    private func exportAndDismiss() async {
        guard !isExporting else { return }
        isExporting = true
        defer { isExporting = false }

        let data = sourceImageData
        let preset = selectedPreset
        let b = brightness
        let c = contrast

        let exported = await Task.detached(priority: .userInitiated) {
            CoreImageFilterEngine.shared.renderFilteredUploadData(
                sourceData: data,
                preset: preset,
                brightness: b,
                contrast: c
            )
        }.value

        HapticFeedback.success()
        onApply(exported ?? sourceImageData)
        dismiss()
    }
}
