import SwiftUI
import WidgetKit

struct DoffZuckCoupleTimelineEntry: TimelineEntry {
    let date: Date
    let snapshot: SharedCoupleWidgetSnapshot
}

struct DoffZuckCoupleTimelineProvider: TimelineProvider {
    func placeholder(in context: Context) -> DoffZuckCoupleTimelineEntry {
        DoffZuckCoupleTimelineEntry(
            date: Date(),
            snapshot: SharedCoupleWidgetSnapshot(
                isPaired: true,
                coupleStatus: "ACTIVE",
                loveStartDate: nil,
                loveDaysCount: 365,
                frozenDays: nil,
                myDisplayName: "Bạn",
                partnerName: "Người thương",
                myInitials: "B",
                partnerInitials: "N",
                displayHeadline: "365 ngày bên nhau",
                milestoneBadgeText: "🎂 365 ngày",
                milestoneEmoji: "🎂",
                milestoneTitle: "1 Năm Kỷ Niệm",
                milestoneDays: 365,
                nextMilestoneDays: 500,
                daysToNextMilestone: 135,
                updatedAt: ""
            )
        )
    }

    func getSnapshot(in context: Context, completion: @escaping (DoffZuckCoupleTimelineEntry) -> Void) {
        let loaded = CoupleWidgetSharedStore.load() ?? .emptyPlaceholder
        completion(DoffZuckCoupleTimelineEntry(date: Date(), snapshot: loaded))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<DoffZuckCoupleTimelineEntry>) -> Void) {
        let now = Date()
        let loaded = CoupleWidgetSharedStore.load() ?? .emptyPlaceholder
        let entry = DoffZuckCoupleTimelineEntry(date: now, snapshot: loaded)
        let nextRefresh = Calendar.current.date(byAdding: .hour, value: 1, to: now) ?? now.addingTimeInterval(3600)
        completion(Timeline(entries: [entry], policy: .after(nextRefresh)))
    }
}

struct DoffZuckCoupleWidgetEntryView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.colorScheme) private var colorScheme

    let entry: DoffZuckCoupleTimelineEntry

    private var accentColor: Color {
        Color(red: 0.90, green: 0.16, blue: 0.42)
    }

    private var cardBackgroundColor: Color {
        colorScheme == .dark
            ? Color(red: 0.08, green: 0.08, blue: 0.11)
            : Color(red: 0.99, green: 0.96, blue: 0.97)
    }

    private var secondarySurfaceColor: Color {
        colorScheme == .dark
            ? Color.white.opacity(0.08)
            : accentColor.opacity(0.10)
    }

    private var primaryTextColor: Color {
        colorScheme == .dark ? .white : Color(red: 0.11, green: 0.11, blue: 0.14)
    }

    private var mutedTextColor: Color {
        colorScheme == .dark ? Color.white.opacity(0.68) : Color(red: 0.42, green: 0.42, blue: 0.47)
    }

    var body: some View {
        let snap = entry.snapshot
        Group {
            if !snap.isPaired {
                unpairedView
            } else if family == .systemSmall {
                smallPairedView(snap)
            } else {
                mediumPairedView(snap)
            }
        }
        .widgetURL(URL(string: "doffzuck://couple"))
        .doffZuckWidgetBackground(cardBackgroundColor)
    }

    private var unpairedView: some View {
        VStack(spacing: 8) {
            Image(systemName: "heart.circle.fill")
                .font(.system(size: 32))
                .foregroundColor(accentColor)
            Text("DoffZuck Couple")
                .font(.caption.weight(.bold))
                .foregroundColor(primaryTextColor)
            Text("Chạm để ghép đôi & đếm ngày yêu")
                .font(.caption2)
                .foregroundColor(mutedTextColor)
                .multilineTextAlignment(.center)
                .lineLimit(2)
        }
        .padding(14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func smallPairedView(_ snap: SharedCoupleWidgetSnapshot) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: -8) {
                initialsBadge(snap.myInitials, size: 28)
                initialsBadge(snap.partnerInitials, size: 28, isPartner: true)
                Spacer()
                Text(snap.milestoneEmoji ?? "❤️")
                    .font(.subheadline)
            }

            Spacer(minLength: 2)

            Text("\(snap.effectiveDays)")
                .font(.system(size: 34, weight: .heavy, design: .rounded))
                .foregroundColor(accentColor)
                .minimumScaleFactor(0.65)
                .lineLimit(1)

            Text("NGÀY YÊU")
                .font(.system(size: 10, weight: .bold))
                .foregroundColor(mutedTextColor)

            if let daysToNext = snap.daysToNextMilestone, let nextTarget = snap.nextMilestoneDays {
                Text("Còn \(daysToNext)d · mốc \(nextTarget)")
                    .font(.system(size: 10, weight: .semibold))
                    .foregroundColor(primaryTextColor)
                    .lineLimit(1)
            } else {
                Text("\(snap.myDisplayName) & \(snap.partnerName ?? "Người thương")")
                    .font(.system(size: 10, weight: .medium))
                    .foregroundColor(primaryTextColor)
                    .lineLimit(1)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    private func mediumPairedView(_ snap: SharedCoupleWidgetSnapshot) -> some View {
        HStack(spacing: 14) {
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 8) {
                    initialsBadge(snap.myInitials, size: 34)
                    Image(systemName: snap.coupleStatus.uppercased() == "MARRIED" ? "heart.circle.fill" : "heart.fill")
                        .font(.caption.bold())
                        .foregroundColor(accentColor)
                    initialsBadge(snap.partnerInitials, size: 34, isPartner: true)
                }

                Text("\(snap.myDisplayName) & \(snap.partnerName ?? "Người thương")")
                    .font(.caption.weight(.bold))
                    .foregroundColor(primaryTextColor)
                    .lineLimit(1)

                if let badge = snap.milestoneBadgeText ?? snap.milestoneTitle, !badge.isEmpty {
                    Text("\(snap.milestoneEmoji ?? "✨") \(badge)")
                        .font(.caption2.weight(.semibold))
                        .foregroundColor(accentColor)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(secondarySurfaceColor)
                        .clipShape(Capsule())
                        .lineLimit(1)
                } else {
                    Text(snap.displayHeadline)
                        .font(.caption2)
                        .foregroundColor(mutedTextColor)
                        .lineLimit(1)
                }

                if let daysToNext = snap.daysToNextMilestone, let nextTarget = snap.nextMilestoneDays {
                    Text("Còn \(daysToNext) ngày tới mốc \(nextTarget) ngày")
                        .font(.caption2.weight(.medium))
                        .foregroundColor(mutedTextColor)
                        .lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            VStack(spacing: 2) {
                Text("\(snap.effectiveDays)")
                    .font(.system(size: 38, weight: .heavy, design: .rounded))
                    .foregroundColor(accentColor)
                    .minimumScaleFactor(0.6)
                    .lineLimit(1)
                Text("NGÀY YÊU")
                    .font(.system(size: 10, weight: .bold))
                    .foregroundColor(mutedTextColor)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 12)
            .background(secondarySurfaceColor)
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .padding(16)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func initialsBadge(_ text: String, size: CGFloat, isPartner: Bool = false) -> some View {
        ZStack {
            Circle()
                .fill(isPartner ? accentColor.opacity(0.22) : secondarySurfaceColor)
                .frame(width: size, height: size)
            Circle()
                .stroke(cardBackgroundColor, lineWidth: 1.5)
                .frame(width: size, height: size)
            Text(text)
                .font(.system(size: size * 0.36, weight: .bold, design: .rounded))
                .foregroundColor(accentColor)
                .lineLimit(1)
        }
    }
}

private extension View {
    @ViewBuilder
    func doffZuckWidgetBackground(_ color: Color) -> some View {
        if #available(iOS 17.0, *) {
            self.containerBackground(for: .widget) {
                color
            }
        } else {
            self.background(color)
        }
    }
}

struct DoffZuckCoupleWidget: Widget {
    let kind: String = "DoffZuckCoupleWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: DoffZuckCoupleTimelineProvider()) { entry in
            DoffZuckCoupleWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("Đếm ngày yêu DoffZuck")
        .description("Theo dõi số ngày yêu và cột mốc kỷ niệm Couple ngay trên màn hình chính.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

@main
struct DoffZuckWidgetBundle: WidgetBundle {
    var body: some Widget {
        DoffZuckCoupleWidget()
    }
}
