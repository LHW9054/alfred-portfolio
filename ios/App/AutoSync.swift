import Foundation
import Network
import BackgroundTasks

/// 앱을 열지 않아도 대기 기록을 맥으로 보내기
///  1) 와이파이에 붙는 순간 (앱이 살아 있는 동안)
///  2) iOS 가 틈날 때 깨워 주는 백그라운드 새로고침 (대기 기록이 있을 때만 예약)
enum AutoSync {
    static let taskId = "local.alfred.ios.flush"
    private static let monitor = NWPathMonitor()
    private static var lastWifi = false

    static func start() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: taskId, using: nil) { task in
            guard let task = task as? BGAppRefreshTask else { return }
            let job = Task { @MainActor in
                let ok = await Outbox.shared.flush()
                if !ok { scheduleIfNeeded() }
                task.setTaskCompleted(success: ok)
            }
            task.expirationHandler = { job.cancel() }
        }
        monitor.pathUpdateHandler = { path in
            let wifi = path.status == .satisfied && path.usesInterfaceType(.wifi)
            defer { lastWifi = wifi }
            guard wifi, !lastWifi else { return }
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(2))   // 연결 직후 주소가 잡힐 때까지 잠깐
                if !Outbox.shared.pending.isEmpty { await Outbox.shared.flush() }
            }
        }
        monitor.start(queue: DispatchQueue(label: "alfred.path"))
    }

    /// 대기 기록이 남아 있으면 15분 뒤쯤 다시 깨워 달라고 예약
    @MainActor static func scheduleIfNeeded() {
        guard !Outbox.shared.pending.isEmpty else { return }
        let r = BGAppRefreshTaskRequest(identifier: taskId)
        r.earliestBeginDate = Date().addingTimeInterval(15 * 60)
        try? BGTaskScheduler.shared.submit(r)
    }
}
