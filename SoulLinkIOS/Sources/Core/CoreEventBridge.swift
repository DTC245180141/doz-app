import Combine
import Foundation

/// UniFFI `CoreEventListener` bridge that receives push events from Rust Core's
/// background `soullink-evt` thread and forwards every `CoreEvent` onto `@MainActor`
/// in strict FIFO order via `DispatchQueue.main.async`.
final class CoreEventBridge: CoreEventListener, @unchecked Sendable {
    private let subject = PassthroughSubject<CoreEvent, Never>()
    private let lock = NSLock()
    private var mainActorHandler: (@MainActor (CoreEvent) -> Void)?

    /// Combine stream of `CoreEvent` values delivered on `@MainActor` in emission order.
    var eventsPublisher: AnyPublisher<CoreEvent, Never> {
        subject.eraseToAnyPublisher()
    }

    init(onEvent: (@MainActor (CoreEvent) -> Void)? = nil) {
        self.mainActorHandler = onEvent
    }

    func setHandler(_ onEvent: (@MainActor (CoreEvent) -> Void)?) {
        lock.lock()
        self.mainActorHandler = onEvent
        lock.unlock()
    }

    func onCoreEvent(event: CoreEvent) {
        lock.lock()
        let currentHandler = self.mainActorHandler
        lock.unlock()

        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            MainActor.assumeIsolated {
                // Update EngineManager's @Published state before broadcasting to ViewModels
                currentHandler?(event)
                self.subject.send(event)
            }
        }
    }
}
