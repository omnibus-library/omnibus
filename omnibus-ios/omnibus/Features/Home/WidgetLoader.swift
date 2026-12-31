//  WidgetLoader.swift
//  One Home widget's load, cache first. It shows the first value a read yields
//  (the replica's, usually) and replaces it as better ones arrive; a read that
//  then fails leaves what is shown, so a widget fails only with nothing to show
//  and never reaches another widget.

import Foundation
import Observation

/// Where one widget's data stands.
enum WidgetState<T> {
    case loading
    case loaded(T)
    case failed

    var isLoading: Bool { if case .loading = self { true } else { false } }
    var isFailed: Bool { if case .failed = self { true } else { false } }
    var isLoaded: Bool { if case .loaded = self { true } else { false } }
}

extension WidgetState: Equatable where T: Equatable {}
extension WidgetState: Sendable where T: Sendable {}

/// The shape every Home feed answers in: the replica's value, then the server's.
typealias HomeStream<T: Sendable> = AsyncThrowingStream<CacheRead<T>, Error>

@Observable @MainActor
final class WidgetLoader<T: Sendable> {
    private(set) var state: WidgetState<T>

    private let makeStream: () -> HomeStream<T>
    @ObservationIgnored private var task: Task<Void, Never>?

    init(cached: T? = nil, stream: @escaping () -> HomeStream<T>) {
        state = cached.map { WidgetState<T>.loaded($0) } ?? .loading
        makeStream = stream
    }

    /// Loads, unless a load is already in flight. A widget that failed shows loading again meanwhile.
    func run() {
        guard task == nil else { return }
        if state.isFailed { state = .loading }
        let stream = makeStream()
        task = Task { [weak self] in
            await self?.consume(stream)
            self?.task = nil
        }
    }

    /// Returns once the load in flight, if any, has ended.
    func finished() async {
        await task?.value
    }

    private func consume(_ stream: HomeStream<T>) async {
        do {
            for try await read in stream { state = .loaded(read.value) }
            if state.isLoading { state = .failed }
        } catch {
            if !state.isLoaded { state = .failed }
        }
    }
}
