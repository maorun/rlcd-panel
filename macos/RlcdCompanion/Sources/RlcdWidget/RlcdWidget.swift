import SwiftUI
import WidgetKit
import RlcdProtocol

/// One timeline entry: the snapshot read from the app group and the time it is shown for.
struct RoomsEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshot?
}

/// Reads the snapshot the app wrote. The widget starts no BLE scan and no network request.
struct RoomsProvider: TimelineProvider {
    /// The widget redraws at this gap, so the 35-minute cutoff shows without a new frame.
    private static let refreshSeconds: TimeInterval = 5 * 60

    func placeholder(in context: Context) -> RoomsEntry {
        RoomsEntry(date: Date(), snapshot: Self.sample(at: Date()))
    }

    func getSnapshot(in context: Context, completion: @escaping (RoomsEntry) -> Void) {
        let now = Date()
        completion(RoomsEntry(date: now, snapshot: context.isPreview ? Self.sample(at: now) : Self.load()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<RoomsEntry>) -> Void) {
        let now = Date()
        let snapshot = Self.load()
        var entries = [RoomsEntry(date: now, snapshot: snapshot)]
        // One extra entry at the cutoff, so the text turns to `--` on time.
        if let snapshot {
            let cutoff = snapshot.staleDate
            if cutoff > now { entries.append(RoomsEntry(date: cutoff, snapshot: snapshot)) }
        }
        completion(Timeline(entries: entries, policy: .after(now.addingTimeInterval(Self.refreshSeconds))))
    }

    private static func load() -> WidgetSnapshot? {
        WidgetSnapshotStore.appGroupStore()?.read()
    }

    private static func sample(at time: Date) -> WidgetSnapshot {
        WidgetSnapshot(
            frameTime: time,
            rooms: [
                WidgetRoom(name: "Living", temperatureC: 21.4, humidityPct: 48),
                WidgetRoom(name: "Bath", temperatureC: 23.1, humidityPct: 62),
                WidgetRoom(name: "Cellar", temperatureC: 16.8, humidityPct: 55),
            ],
            alertNames: []
        )
    }
}

struct RoomRow: View {
    let room: WidgetRoom
    let snapshot: WidgetSnapshot
    let now: Date

    var body: some View {
        HStack {
            Text(room.name).lineLimit(1)
            Spacer(minLength: 4)
            Text(snapshot.temperatureText(room, now: now)).monospacedDigit()
            Text(snapshot.humidityText(room, now: now)).monospacedDigit().foregroundStyle(.secondary)
        }
        .font(.caption)
    }
}

struct RoomsWidgetView: View {
    @Environment(\.widgetFamily) private var family
    let entry: RoomsEntry

    private var limit: Int { family == .systemSmall ? 3 : WidgetSnapshot.maxRooms }

    var body: some View {
        if let snapshot = entry.snapshot, !snapshot.rooms.isEmpty {
            VStack(alignment: .leading, spacing: 3) {
                ForEach(Array(snapshot.rooms.prefix(limit).enumerated()), id: \.offset) { _, room in
                    RoomRow(room: room, snapshot: snapshot, now: entry.date)
                }
                Spacer(minLength: 0)
                if let line = snapshot.batteryLine(now: entry.date) {
                    Text(line).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                }
                if let line = snapshot.calibrationLine(now: entry.date) {
                    Text(line).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                }
                footer(snapshot)
            }
        } else {
            VStack(alignment: .leading, spacing: 4) {
                Text("--").font(.title2)
                Text("Open RLCD Companion").font(.caption2).foregroundStyle(.secondary)
            }
        }
    }

    @ViewBuilder
    private func footer(_ snapshot: WidgetSnapshot) -> some View {
        let alerts = snapshot.visibleAlerts(now: entry.date)
        if !alerts.isEmpty {
            Text(alerts.joined(separator: ", ")).font(.caption2).foregroundStyle(.red).lineLimit(1)
        } else if snapshot.isStale(now: entry.date) {
            Text("Data older than 35 min").font(.caption2).foregroundStyle(.secondary)
        } else {
            let age = snapshot.ageText(now: entry.date)
            Text(age.isEmpty ? "now" : age).font(.caption2).foregroundStyle(.secondary)
        }
    }
}

struct RoomsWidget: Widget {
    static let kind = "RlcdRoomsWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: RoomsProvider()) { entry in
            RoomsWidgetView(entry: entry)
                .containerBackground(.fill.tertiary, for: .widget)
        }
        .configurationDisplayName("RLCD rooms")
        .description("Temperature and humidity of the rooms from the last panel broadcast.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

@main
struct RlcdWidgetBundle: WidgetBundle {
    var body: some Widget {
        RoomsWidget()
    }
}
