import Foundation

struct SharedCoupleWidgetSnapshot: Codable, Equatable {
    let isPaired: Bool
    let coupleStatus: String
    let loveStartDate: String?
    let loveDaysCount: Int64
    let frozenDays: Int64?
    let myDisplayName: String
    let partnerName: String?
    let myInitials: String
    let partnerInitials: String
    let displayHeadline: String
    let milestoneBadgeText: String?
    let milestoneEmoji: String?
    let milestoneTitle: String?
    let milestoneDays: Int64?
    let nextMilestoneDays: Int64?
    let daysToNextMilestone: Int64?
    let updatedAt: String

    var effectiveDays: Int64 {
        max(0, frozenDays ?? loveDaysCount)
    }

    static let emptyPlaceholder = SharedCoupleWidgetSnapshot(
        isPaired: false,
        coupleStatus: "NONE",
        loveStartDate: nil,
        loveDaysCount: 0,
        frozenDays: nil,
        myDisplayName: "Bạn",
        partnerName: nil,
        myInitials: "MY",
        partnerInitials: "♥",
        displayHeadline: "Chưa ghép đôi",
        milestoneBadgeText: nil,
        milestoneEmoji: "❤️",
        milestoneTitle: nil,
        milestoneDays: nil,
        nextMilestoneDays: 100,
        daysToNextMilestone: nil,
        updatedAt: ""
    )
}

enum CoupleWidgetSharedStore {
    static let appGroupId = "group.com.doffzuck.ios"
    private static let snapshotDefaultsKey = "doffzuck.couple_widget_snapshot_v1"

    static func save(_ snapshot: SharedCoupleWidgetSnapshot) {
        guard let defaults = UserDefaults(suiteName: appGroupId),
              let data = try? JSONEncoder().encode(snapshot) else {
            return
        }
        defaults.set(data, forKey: snapshotDefaultsKey)
    }

    static func load() -> SharedCoupleWidgetSnapshot? {
        guard let defaults = UserDefaults(suiteName: appGroupId),
              let data = defaults.data(forKey: snapshotDefaultsKey),
              let decoded = try? JSONDecoder().decode(SharedCoupleWidgetSnapshot.self, from: data) else {
            return nil
        }
        return decoded
    }

    static func clear() {
        guard let defaults = UserDefaults(suiteName: appGroupId) else {
            return
        }
        defaults.removeObject(forKey: snapshotDefaultsKey)
    }
}
