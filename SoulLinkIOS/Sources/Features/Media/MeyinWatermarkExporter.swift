import AVFoundation
import Foundation
import QuartzCore
import UIKit

enum MeyinWatermarkError: LocalizedError {
    case missingVideoTrack
    case exportSessionUnavailable
    case exportFailed(String)
    case cancelled

    var errorDescription: String? {
        switch self {
        case .missingVideoTrack:
            return "Không tìm thấy luồng hình ảnh trong video."
        case .exportSessionUnavailable:
            return "Không thể khởi tạo bộ xuất video có logo."
        case let .exportFailed(reason):
            return "Lỗi chèn logo vào video: \(reason)"
        case .cancelled:
            return "Đã hủy chèn logo vào video."
        }
    }
}

/// Xuất video kèm watermark logo chữ "Y" xoay của Meyin bằng `AVAssetExportSession`
/// + `AVMutableVideoComposition` + `AVVideoCompositionCoreAnimationTool`.
final class MeyinWatermarkExporter {
    private static let pinkColor = UIColor(red: 1.0, green: 95.0 / 255.0, blue: 162.0 / 255.0, alpha: 1.0)
    private static let purpleColor = UIColor(red: 139.0 / 255.0, green: 92.0 / 255.0, blue: 246.0 / 255.0, alpha: 1.0)
    private static let cornerSwitchSeconds: Double = 4.0
    private static let watermarkOpacity: Float = 0.82

    private var activeExportSession: AVAssetExportSession?
    private let lock = NSLock()

    func cancel() {
        lock.lock()
        let session = activeExportSession
        activeExportSession = nil
        lock.unlock()
        session?.cancelExport()
    }

    func exportVideoWithWatermark(
        inputURL: URL,
        outputURL: URL,
        authorHandle: String,
        jumpOppositeCorner: Bool = true,
        onProgress: @escaping @Sendable (Double) -> Void
    ) async throws {
        let asset = AVURLAsset(url: inputURL)
        let duration = try await asset.load(.duration)
        let durationSeconds = max(CMTimeGetSeconds(duration), 0.1)

        let videoTracks = try await asset.loadTracks(withMediaType: .video)
        guard let sourceVideoTrack = videoTracks.first else {
            throw MeyinWatermarkError.missingVideoTrack
        }

        let naturalSize = try await sourceVideoTrack.load(.naturalSize)
        let preferredTransform = try await sourceVideoTrack.load(.preferredTransform)
        let nominalFrameRate = try await sourceVideoTrack.load(.nominalFrameRate)
        let renderSize = Self.resolvedRenderSize(naturalSize: naturalSize, transform: preferredTransform)

        let composition = AVMutableComposition()
        guard let compVideoTrack = composition.addMutableTrack(
            withMediaType: .video,
            preferredTrackID: kCMPersistentTrackID_Invalid
        ) else {
            throw MeyinWatermarkError.exportSessionUnavailable
        }

        let timeRange = CMTimeRange(start: .zero, duration: duration)
        try compVideoTrack.insertTimeRange(timeRange, of: sourceVideoTrack, at: .zero)

        let audioTracks = try await asset.loadTracks(withMediaType: .audio)
        if let sourceAudioTrack = audioTracks.first,
           let compAudioTrack = composition.addMutableTrack(
               withMediaType: .audio,
               preferredTrackID: kCMPersistentTrackID_Invalid
           ) {
            try? compAudioTrack.insertTimeRange(timeRange, of: sourceAudioTrack, at: .zero)
        }

        let videoComposition = Self.buildVideoComposition(
            compVideoTrack: compVideoTrack,
            naturalSize: naturalSize,
            preferredTransform: preferredTransform,
            renderSize: renderSize,
            duration: duration,
            durationSeconds: durationSeconds,
            nominalFrameRate: nominalFrameRate,
            authorHandle: authorHandle,
            jumpOppositeCorner: jumpOppositeCorner
        )

        if FileManager.default.fileExists(atPath: outputURL.path) {
            try? FileManager.default.removeItem(at: outputURL)
        }

        guard let exportSession = AVAssetExportSession(
            asset: composition,
            presetName: AVAssetExportPresetHighestQuality
        ) else {
            throw MeyinWatermarkError.exportSessionUnavailable
        }

        exportSession.outputURL = outputURL
        exportSession.outputFileType = .mp4
        exportSession.videoComposition = videoComposition
        exportSession.shouldOptimizeForNetworkUse = true

        lock.lock()
        activeExportSession = exportSession
        lock.unlock()

        let progressTask = Task.detached(priority: .utility) {
            while !Task.isCancelled {
                let p = Double(exportSession.progress)
                onProgress(min(max(p, 0.0), 0.99))
                if exportSession.status == .completed ||
                    exportSession.status == .failed ||
                    exportSession.status == .cancelled {
                    break
                }
                try? await Task.sleep(nanoseconds: 100_000_000)
            }
        }

        defer {
            progressTask.cancel()
            lock.lock()
            if activeExportSession === exportSession {
                activeExportSession = nil
            }
            lock.unlock()
        }

        await exportSession.export()

        switch exportSession.status {
        case .completed:
            onProgress(1.0)
        case .cancelled:
            try? FileManager.default.removeItem(at: outputURL)
            throw MeyinWatermarkError.cancelled
        default:
            try? FileManager.default.removeItem(at: outputURL)
            let msg = exportSession.error?.localizedDescription ?? "Không rõ nguyên nhân"
            throw MeyinWatermarkError.exportFailed(msg)
        }
    }

    // MARK: - Composition & CoreAnimation Layer Builder

    private static func resolvedRenderSize(naturalSize: CGSize, transform: CGAffineTransform) -> CGSize {
        let transformed = naturalSize.applying(transform)
        let width = max(abs(transformed.width), 2.0)
        let height = max(abs(transformed.height), 2.0)
        let evenW = floor(width / 2.0) * 2.0
        let evenH = floor(height / 2.0) * 2.0
        return CGSize(width: evenW, height: evenH)
    }

    private static func buildVideoComposition(
        compVideoTrack: AVMutableCompositionTrack,
        naturalSize: CGSize,
        preferredTransform: CGAffineTransform,
        renderSize: CGSize,
        duration: CMTime,
        durationSeconds: Double,
        nominalFrameRate: Float,
        authorHandle: String,
        jumpOppositeCorner: Bool
    ) -> AVMutableVideoComposition {
        let instruction = AVMutableVideoCompositionInstruction()
        instruction.timeRange = CMTimeRange(start: .zero, duration: duration)

        let transformedRect = CGRect(origin: .zero, size: naturalSize).applying(preferredTransform)
        let normalizedTransform = preferredTransform.concatenating(
            CGAffineTransform(translationX: -transformedRect.origin.x, y: -transformedRect.origin.y)
        )
        let layerInstruction = AVMutableVideoCompositionLayerInstruction(assetTrack: compVideoTrack)
        layerInstruction.setTransform(normalizedTransform, at: .zero)
        instruction.layerInstructions = [layerInstruction]

        let parentLayer = CALayer()
        parentLayer.frame = CGRect(origin: .zero, size: renderSize)
        parentLayer.isGeometryFlipped = false

        let videoLayer = CALayer()
        videoLayer.frame = CGRect(origin: .zero, size: renderSize)
        parentLayer.addSublayer(videoLayer)

        let watermarkContainer = buildWatermarkContainerLayer(
            renderSize: renderSize,
            durationSeconds: durationSeconds,
            authorHandle: authorHandle,
            jumpOppositeCorner: jumpOppositeCorner
        )
        parentLayer.addSublayer(watermarkContainer)

        let videoComposition = AVMutableVideoComposition()
        videoComposition.renderSize = renderSize
        let fps: Int32 = (nominalFrameRate.isFinite && nominalFrameRate > 1.0)
            ? min(Int32(nominalFrameRate.rounded()), 60)
            : 30
        videoComposition.frameDuration = CMTime(value: 1, timescale: fps)
        videoComposition.instructions = [instruction]
        videoComposition.animationTool = AVVideoCompositionCoreAnimationTool(
            postProcessingAsVideoLayer: videoLayer,
            in: parentLayer
        )
        return videoComposition
    }

    private static func buildWatermarkContainerLayer(
        renderSize: CGSize,
        durationSeconds: Double,
        authorHandle: String,
        jumpOppositeCorner: Bool
    ) -> CALayer {
        // Logo chiếm ~12% chiều rộng video (trong khoảng 10–14%)
        let logoSize = min(max(renderSize.width * 0.12, 64.0), 220.0)
        let fontSize = min(max(logoSize * 0.21, 13.0), 34.0)
        let labelHeight = fontSize + 10.0
        let cleanHandle = sanitizeHandle(authorHandle)

        let boxWidth = max(logoSize * 1.45, CGFloat(cleanHandle.count) * fontSize * 0.62 + 16.0)
        let boxHeight = logoSize + 4.0 + labelHeight

        let container = CALayer()
        container.bounds = CGRect(x: 0, y: 0, width: boxWidth, height: boxHeight)
        container.opacity = watermarkOpacity

        // 1. Vòng sáng xoay mượt quanh chữ Y
        let ringLayer = CALayer()
        ringLayer.bounds = CGRect(x: 0, y: 0, width: logoSize, height: logoSize)
        ringLayer.position = CGPoint(x: boxWidth * 0.5, y: labelHeight + 4.0 + logoSize * 0.5)
        ringLayer.contents = renderRingImage(size: logoSize)?.cgImage
        ringLayer.add(makeRotationAnimation(secondsPerTurn: 4.5), forKey: "meyinRingSpin")
        container.addSublayer(ringLayer)

        // 2. Logo chữ Y gradient hồng–tím xoay chậm mượt
        let yLayer = CALayer()
        yLayer.bounds = CGRect(x: 0, y: 0, width: logoSize, height: logoSize)
        yLayer.position = ringLayer.position
        yLayer.contents = renderYLogoImage(size: logoSize)?.cgImage
        yLayer.add(makeRotationAnimation(secondsPerTurn: 9.0), forKey: "meyinYSpin")
        container.addSublayer(yLayer)

        // 3. Tên @handle tác giả giữ thẳng phía dưới logo
        let textLayer = CATextLayer()
        textLayer.frame = CGRect(x: 0, y: 0, width: boxWidth, height: labelHeight)
        textLayer.string = cleanHandle
        textLayer.font = UIFont.boldSystemFont(ofSize: fontSize)
        textLayer.fontSize = fontSize
        textLayer.alignmentMode = .center
        textLayer.foregroundColor = UIColor.white.cgColor
        textLayer.shadowColor = UIColor.black.cgColor
        textLayer.shadowOpacity = 0.85
        textLayer.shadowRadius = 3.0
        textLayer.shadowOffset = CGSize(width: 0, height: -1)
        textLayer.contentsScale = 2.0
        container.addSublayer(textLayer)

        // 4. Chọn ngẫu nhiên góc xuất phát (cách mép ~4.5% khung hình) & nhảy góc đối diện mỗi 4 giây
        let corners = randomOppositeCornerPair(
            renderSize: renderSize,
            boxSize: CGSize(width: boxWidth, height: boxHeight)
        )
        container.position = corners.first

        if jumpOppositeCorner && durationSeconds > cornerSwitchSeconds {
            let steps = Int(ceil(durationSeconds / cornerSwitchSeconds)) + 1
            var positions: [NSValue] = []
            var keyTimes: [NSNumber] = []
            for i in 0..<steps {
                let point = (i % 2 == 0) ? corners.first : corners.second
                positions.append(NSValue(cgPoint: point))
                let t = min(Double(i) * cornerSwitchSeconds / durationSeconds, 1.0)
                keyTimes.append(NSNumber(value: t))
            }
            let posAnim = CAKeyframeAnimation(keyPath: "position")
            posAnim.values = positions
            posAnim.keyTimes = keyTimes
            posAnim.calculationMode = .discrete
            posAnim.duration = durationSeconds
            posAnim.beginTime = AVCoreAnimationBeginTimeAtZero
            posAnim.isRemovedOnCompletion = false
            posAnim.fillMode = .forwards
            container.add(posAnim, forKey: "meyinCornerJump")
        }

        return container
    }

    private static func makeRotationAnimation(secondsPerTurn: Double) -> CABasicAnimation {
        let spin = CABasicAnimation(keyPath: "transform.rotation.z")
        spin.fromValue = 0.0
        spin.toValue = Double.pi * 2.0
        spin.duration = secondsPerTurn
        spin.repeatCount = .infinity
        spin.beginTime = AVCoreAnimationBeginTimeAtZero
        spin.isRemovedOnCompletion = false
        return spin
    }

    private static func randomOppositeCornerPair(
        renderSize: CGSize,
        boxSize: CGSize
    ) -> (first: CGPoint, second: CGPoint) {
        let marginX = renderSize.width * 0.045
        let marginY = renderSize.height * 0.045
        let halfW = boxSize.width * 0.5
        let halfH = boxSize.height * 0.5

        let leftX = marginX + halfW
        let rightX = renderSize.width - marginX - halfW
        let bottomY = marginY + halfH
        let topY = renderSize.height - marginY - halfH

        let topLeft = CGPoint(x: leftX, y: topY)
        let topRight = CGPoint(x: rightX, y: topY)
        let bottomLeft = CGPoint(x: leftX, y: bottomY)
        let bottomRight = CGPoint(x: rightX, y: bottomY)

        switch Int.random(in: 0..<4) {
        case 0:
            return (topLeft, bottomRight)
        case 1:
            return (topRight, bottomLeft)
        case 2:
            return (bottomLeft, topRight)
        default:
            return (bottomRight, topLeft)
        }
    }

    private static func sanitizeHandle(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "@", with: "")
        if trimmed.isEmpty {
            return "Meyin"
        }
        return "@" + String(trimmed.prefix(24))
    }

    // MARK: - Crisp Vector Rendering (Matches MeyinBranding.swift)

    private static func renderRingImage(size: CGFloat) -> UIImage? {
        let canvasSize = CGSize(width: size, height: size)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 2.0
        format.opaque = false

        let renderer = UIGraphicsImageRenderer(size: canvasSize, format: format)
        return renderer.image { ctx in
            let cg = ctx.cgContext
            let center = CGPoint(x: size * 0.5, y: size * 0.5)
            let ringStroke = max(2.2, size * 0.095)
            let radius = max(1.0, size * 0.5 - ringStroke - 1.0)

            // Vòng nền mờ cố định
            cg.setStrokeColor(purpleColor.withAlphaComponent(0.22).cgColor)
            cg.setLineWidth(ringStroke * 0.7)
            cg.addArc(center: center, radius: radius, startAngle: 0, endAngle: CGFloat.pi * 2, clockwise: false)
            cg.strokePath()

            // Cung sáng hồng -> tím -> trắng
            let arcPath = CGMutablePath()
            arcPath.addArc(
                center: center,
                radius: radius,
                startAngle: 0,
                endAngle: CGFloat.pi * 1.62,
                clockwise: false
            )
            cg.addPath(arcPath)
            cg.setLineWidth(ringStroke)
            cg.setLineCap(.round)
            cg.replacePathWithStrokedPath()
            cg.clip()

            let colors = [
                pinkColor.withAlphaComponent(0.35).cgColor,
                pinkColor.cgColor,
                purpleColor.cgColor,
                UIColor.white.withAlphaComponent(0.9).cgColor,
            ] as CFArray
            let space = CGColorSpaceCreateDeviceRGB()
            if let gradient = CGGradient(colorsSpace: space, colors: colors, locations: [0.0, 0.35, 0.72, 1.0]) {
                cg.drawLinearGradient(
                    gradient,
                    start: CGPoint(x: 0, y: 0),
                    end: CGPoint(x: size, y: size),
                    options: []
                )
            }
        }
    }

    private static func renderYLogoImage(size: CGFloat) -> UIImage? {
        let canvasSize = CGSize(width: size, height: size)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 2.0
        format.opaque = false

        let renderer = UIGraphicsImageRenderer(size: canvasSize, format: format)
        return renderer.image { ctx in
            let cg = ctx.cgContext
            let w = size
            let h = size
            let centerX = w * 0.5
            let yTop = h * 0.28
            let yMid = h * 0.53
            let yBottom = h * 0.74
            let yLeft = w * 0.30
            let yRight = w * 0.70
            let yStroke = max(2.4, w * 0.125)

            let path = CGMutablePath()
            path.move(to: CGPoint(x: yLeft, y: yTop))
            path.addQuadCurve(
                to: CGPoint(x: centerX, y: yMid),
                control: CGPoint(x: w * 0.36, y: h * 0.45)
            )
            path.addLine(to: CGPoint(x: centerX, y: yBottom))
            path.move(to: CGPoint(x: yRight, y: yTop))
            path.addQuadCurve(
                to: CGPoint(x: centerX, y: yMid),
                control: CGPoint(x: w * 0.64, y: h * 0.45)
            )

            // Hào quang nhẹ sau chữ Y
            cg.saveGState()
            cg.addPath(path)
            cg.setStrokeColor(pinkColor.withAlphaComponent(0.28).cgColor)
            cg.setLineWidth(yStroke * 1.65)
            cg.setLineCap(.round)
            cg.setLineJoin(.round)
            cg.strokePath()
            cg.restoreGState()

            // Nét chính gradient hồng–tím bo tròn
            cg.saveGState()
            cg.addPath(path)
            cg.setLineWidth(yStroke)
            cg.setLineCap(.round)
            cg.setLineJoin(.round)
            cg.replacePathWithStrokedPath()
            cg.clip()

            let colors = [pinkColor.cgColor, purpleColor.cgColor] as CFArray
            let space = CGColorSpaceCreateDeviceRGB()
            if let gradient = CGGradient(colorsSpace: space, colors: colors, locations: [0.0, 1.0]) {
                cg.drawLinearGradient(
                    gradient,
                    start: CGPoint(x: yLeft, y: yTop),
                    end: CGPoint(x: yRight, y: yBottom),
                    options: []
                )
            }
            cg.restoreGState()
        }
    }
}
