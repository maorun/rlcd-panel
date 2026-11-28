import Foundation
import Testing
@testable import RlcdProtocol

struct WidgetSnapshotTests {
    private static let t0 = Date(timeIntervalSince1970: 1_800_000_000)

    private static func sample(at time: Date = t0) -> WidgetSnapshot {
        WidgetSnapshot(
            frameTime: time,
            rooms: [
                WidgetRoom(name: "Office", temperatureC: 21.5, humidityPct: 48),
                WidgetRoom(name: "Bath", temperatureC: nil, humidityPct: nil),
            ],
            alertNames: ["HUMIDITY", "VENTILATE"],
            cellPercent: 80
        )
    }

    @Test func codingRoundTripKeepsEveryField() throws {
        let snapshot = Self.sample()
        let decoded = try WidgetSnapshot.decode(snapshot.encoded())
        #expect(decoded == snapshot)
    }

    @Test func codingIsStable() throws {
        #expect(try Self.sample().encoded() == Self.sample().encoded())
    }

    @Test func decodeThrowsForBadData() {
        #expect(throws: (any Error).self) { try WidgetSnapshot.decode(Data("not json".utf8)) }
        #expect(throws: (any Error).self) { try WidgetSnapshot.decode(Data("{}".utf8)) }
    }

    @Test func ageRuleCutsOffAfterThirtyFiveMinutes() {
        let s = Self.sample()
        #expect(!s.isStale(now: Self.t0))
        #expect(!s.isStale(now: Self.t0.addingTimeInterval(35 * 60)))
        #expect(s.isStale(now: Self.t0.addingTimeInterval(35 * 60 + 1)))
        #expect(!s.isStale(now: Self.t0.addingTimeInterval(-120)))
    }

    @Test func freshSnapshotShowsValuesAndAlerts() {
        let s = Self.sample()
        let now = Self.t0.addingTimeInterval(5 * 60)
        #expect(s.temperatureText(s.rooms[0], now: now) == "21.5°C")
        #expect(s.humidityText(s.rooms[0], now: now) == "48%")
        #expect(s.visibleAlerts(now: now) == ["HUMIDITY", "VENTILATE"])
        #expect(s.ageText(now: now) == "5 min")
    }

    @Test func staleSnapshotShowsDashes() {
        let s = Self.sample()
        let now = Self.t0.addingTimeInterval(36 * 60)
        #expect(s.temperatureText(s.rooms[0], now: now) == "--")
        #expect(s.humidityText(s.rooms[0], now: now) == "--")
        #expect(s.visibleAlerts(now: now).isEmpty)
    }

    @Test func roomWithoutValueShowsDashes() {
        let s = Self.sample()
        #expect(s.temperatureText(s.rooms[1], now: Self.t0) == "--")
        #expect(s.humidityText(s.rooms[1], now: Self.t0) == "--")
    }

    @Test func ageTextUsesMinutesThenHours() {
        let s = Self.sample()
        #expect(s.ageText(now: Self.t0.addingTimeInterval(30)) == "")
        #expect(s.ageText(now: Self.t0.addingTimeInterval(59 * 60)) == "59 min")
        #expect(s.ageText(now: Self.t0.addingTimeInterval(3 * 3600 + 60)) == "3 h")
    }

    @Test func buildTakesValidTilesWithConfigNames() throws {
        let tiles = [
            TelemetryTile(temperatureC: 20.0, humidityPct: 45),
            TelemetryTile(temperatureC: 18.5, humidityPct: 60.5),
            TelemetryTile(temperatureC: nil, humidityPct: nil),
            TelemetryTile(temperatureC: 17.0, humidityPct: 55),
        ] + Array(repeating: TelemetryTile(temperatureC: nil, humidityPct: nil), count: 8)
        let frame = TelemetryFrame(sequence: 1, cellPercent: 70, alerts: [.humidity, .heat], tiles: tiles)
        let config = try ConfigReply.parse(lines: ["onboard_name=Office", "slot1_mac=AA:BB:CC:DD:EE:01", "slot1_name=Bath"])
        let snapshot = WidgetSnapshot.build(frame: frame, config: config, at: Self.t0)
        #expect(snapshot.rooms.map(\.name) == ["Office", "Bath", ClimateCompare.name(sensor: 3, config: config)])
        #expect(snapshot.rooms.map(\.temperatureC) == [20.0, 18.5, 17.0])
        #expect(snapshot.rooms.map(\.humidityPct) == [45, 60.5, 55])
        #expect(snapshot.alertNames == ["HUMIDITY", "HEAT"])
        #expect(snapshot.cellPercent == 70)
        #expect(snapshot.frameTime == Self.t0)
    }

    @Test func buildKeepsAtMostSixRooms() {
        let tiles = (0..<11).map { TelemetryTile(temperatureC: Double($0), humidityPct: 50) }
        let frame = TelemetryFrame(sequence: 1, cellPercent: nil, alerts: [], tiles: tiles)
        let snapshot = WidgetSnapshot.build(frame: frame, config: nil, at: Self.t0)
        #expect(snapshot.rooms.count == WidgetSnapshot.maxRooms)
        #expect(snapshot.cellPercent == nil)
    }

    @Test func storeRoundTripAndMissingFile() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("widget-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = WidgetSnapshotStore(directory: dir)
        #expect(store.read() == nil)
        try store.write(Self.sample())
        #expect(store.read() == Self.sample())
        try Data("broken".utf8).write(to: dir.appendingPathComponent(WidgetSnapshot.fileName))
        #expect(store.read() == nil)
    }

    @Test func staleDateIsTheFirstStaleMoment() {
        let s = Self.sample()
        #expect(s.staleDate == Self.t0.addingTimeInterval(WidgetSnapshot.maxAgeSeconds + 1))
        #expect(!s.isStale(now: s.staleDate.addingTimeInterval(-1)))
        #expect(s.isStale(now: s.staleDate))
    }

    @Test func unchangedSnapshotIsRedundantForOneMinuteOnly() {
        let first = Self.sample()
        #expect(!first.isRedundant(after: nil))
        #expect(Self.sample(at: Self.t0.addingTimeInterval(59)).isRedundant(after: first))
        #expect(!Self.sample(at: Self.t0.addingTimeInterval(60)).isRedundant(after: first))
        #expect(Self.sample(at: Self.t0).isRedundant(after: first))
        #expect(!Self.sample(at: Self.t0.addingTimeInterval(-5)).isRedundant(after: first))
    }

    @Test func changedContentIsNeverRedundant() {
        let first = Self.sample()
        let later = Self.t0.addingTimeInterval(10)
        let warmer = WidgetSnapshot(frameTime: later, rooms: [WidgetRoom(name: "Office", temperatureC: 22.0, humidityPct: 48)], alertNames: first.alertNames, cellPercent: first.cellPercent)
        let alerted = WidgetSnapshot(frameTime: later, rooms: first.rooms, alertNames: ["FREEZER"], cellPercent: first.cellPercent)
        let cell = WidgetSnapshot(frameTime: later, rooms: first.rooms, alertNames: first.alertNames, cellPercent: 79)
        let renamed = WidgetSnapshot(frameTime: later, rooms: [WidgetRoom(name: "Study", temperatureC: 21.5, humidityPct: 48), first.rooms[1]], alertNames: first.alertNames, cellPercent: first.cellPercent)
        #expect(!renamed.isRedundant(after: first))
        #expect(!warmer.isRedundant(after: first))
        #expect(!alerted.isRedundant(after: first))
        #expect(!cell.isRedundant(after: first))
    }

    @Test func buildSkipsTileWithoutTemperatureEvenWithHumidity() {
        let tiles = [
            TelemetryTile(temperatureC: nil, humidityPct: 55),
            TelemetryTile(temperatureC: 19.0, humidityPct: 40),
        ]
        let frame = TelemetryFrame(sequence: 1, cellPercent: nil, alerts: [], tiles: tiles)
        let snapshot = WidgetSnapshot.build(frame: frame, config: nil, at: Self.t0)
        #expect(snapshot.rooms.count == 1)
        #expect(snapshot.rooms.first?.temperatureC == 19.0)
    }
}
