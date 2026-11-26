import Foundation

// Canonical implementations for CameraSessionPreviewView, InAppCameraSheetView,
// PhotoFilterEditorSheet, FullScreenVideoPlayerSheet, VideoExportQualityPreset,
// NativeVideoExporter, ProtectedVideoLoader, and PlayerItemMonitor live in:
//   - Sources/Features/Media/InAppCameraView.swift
//   - Sources/Features/Media/CoreImageFilterEngine.swift
//   - Sources/Features/Media/VideoPipelineEngine.swift
//
// This file is kept only for backwards type compatibility so XcodeGen builds
// never encounter duplicate symbol redeclarations.
internal typealias CapturedMedia = InAppCapturedMedia
