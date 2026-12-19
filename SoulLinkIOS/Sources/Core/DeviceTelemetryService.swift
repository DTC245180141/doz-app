import Foundation
import UIKit

/// Thu thập thông số phần cứng & phát hiện môi trường Simulator chạy ngầm 100%,
/// gửi qua `SoulLinkEngine.submitDeviceTelemetry(input:)` không ảnh hưởng UI.
@MainActor
enum DeviceTelemetryService {
    static func collectAndSendInBackground(engine: SoulLinkEngine) {
        let authCtx = engine.getTelemetryAuthContext()
        let userId = authCtx.userId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let machineId = DeviceLayoutMetrics.shared.machineIdentifier
        let modelName = UIDevice.current.model
        let osVer = UIDevice.current.systemVersion
        let osMajor = Int32(osVer.split(separator: ".").first.flatMap { Int($0) } ?? 16)
        let totalRamMb = Int64(ProcessInfo.processInfo.physicalMemory / (1024 * 1024))
        let cpuCores = Int32(max(1, ProcessInfo.processInfo.processorCount))
        let screen = UIScreen.main
        let nativeBounds = screen.nativeBounds
        let maxFps = screen.maximumFramesPerSecond
        let screenInfo = "\(Int(nativeBounds.width))x\(Int(nativeBounds.height))@\(maxFps).0Hz"

        #if targetEnvironment(simulator)
        let isSim = true
        let simScore: Int32 = 100
        let cpuAbi = "x86_64/arm64-sim"
        #else
        let isSim = false
        let simScore: Int32 = 0
        let cpuAbi = "arm64"
        #endif

        let input = DeviceTelemetryInput(
            userId: (userId?.isEmpty == false) ? userId : nil,
            manufacturer: "Apple",
            model: machineId.isEmpty ? modelName : machineId,
            brand: "Apple",
            deviceCode: machineId.isEmpty ? modelName : machineId,
            board: "AppleSilicon",
            hardware: machineId.isEmpty ? "iPhone" : machineId,
            osVersion: "iOS \(osVer)",
            sdkInt: osMajor,
            securityPatch: osVer,
            totalRamMb: totalRamMb,
            cpuCores: cpuCores,
            cpuAbi: cpuAbi,
            screenInfo: screenInfo,
            isEmulator: isSim,
            emulatorScore: simScore
        )

        Task.detached(priority: .background) {
            _ = try? await engine.submitDeviceTelemetry(input: input)
        }
    }
}
