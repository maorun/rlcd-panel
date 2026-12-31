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

    // MARK: Lost sensor

    private static func lostSnapshot() throws -> WidgetSnapshot {
        let tiles = [
            TelemetryTile(temperatureC: 20.0, humidityPct: 45),
            TelemetryTile(temperatureC: nil, humidityPct: nil),
            TelemetryTile(temperatureC: nil, humidityPct: nil),
        ] + Array(repeating: TelemetryTile(temperatureC: nil, humidityPct: nil), count: 8)
        let frame = TelemetryFrame(sequence: 1, cellPercent: nil, alerts: [], tiles: tiles)
        let config = try ConfigReply.parse(lines: ["slot1_mac=AA:BB:CC:DD:EE:01", "slot1_name=Bath"])
        return WidgetSnapshot.build(frame: frame, config: config, at: t0)
    }

    @Test func freshFrameWithClearBitShowsLostForConfiguredSlot() throws {
        let s = try Self.lostSnapshot()
        #expect(s.rooms.count == 2)
        #expect(s.rooms[1].name == "Bath")
        #expect(s.rooms[1].lost)
        #expect(s.temperatureText(s.rooms[1], now: Self.t0) == "LOST")
        #expect(s.humidityText(s.rooms[1], now: Self.t0) == "")
    }

    @Test func staleFrameKeepsDashesForLostRoom() throws {
        let s = try Self.lostSnapshot()
        let now = Self.t0.addingTimeInterval(36 * 60)
        #expect(s.temperatureText(s.rooms[1], now: now) == "--")
        #expect(s.humidityText(s.rooms[1], now: now) == "--")
    }

    @Test func setBitShowsValuesNotLost() throws {
        let s = try Self.lostSnapshot()
        #expect(!s.rooms[0].lost)
        #expect(s.temperatureText(s.rooms[0], now: Self.t0) == "20.0°C")
    }

    @Test func unconfiguredSlotWithClearBitGetsNoRoom() throws {
        let tiles = Array(repeating: TelemetryTile(temperatureC: nil, humidityPct: nil), count: 11)
        let frame = TelemetryFrame(sequence: 1, cellPercent: nil, alerts: [], tiles: tiles)
        let config = try ConfigReply.parse(lines: ["slot1_mac=AA:BB:CC:DD:EE:01"])
        #expect(WidgetSnapshot.build(frame: frame, config: nil, at: Self.t0).rooms.isEmpty)
        let rooms = WidgetSnapshot.build(frame: frame, config: config, at: Self.t0).rooms
        #expect(rooms.count == 1 && rooms[0].lost)
    }

    @Test func lostRoomsCountAgainstTheCap() throws {
        let lines = (1...10).map { "slot\($0)_mac=AA:BB:CC:DD:EE:\(String(format: "%02X", $0))" }
        let config = try ConfigReply.parse(lines: lines)
        let tiles = Array(repeating: TelemetryTile(temperatureC: nil, humidityPct: nil), count: 11)
        let frame = TelemetryFrame(sequence: 1, cellPercent: nil, alerts: [], tiles: tiles)
        #expect(WidgetSnapshot.build(frame: frame, config: config, at: Self.t0).rooms.count == WidgetSnapshot.maxRooms)
    }

    @Test func snapshotsDifferingOnlyInLostAreNotRedundant() {
        let a = WidgetSnapshot(frameTime: Self.t0, rooms: [WidgetRoom(name: "Bath", temperatureC: nil, humidityPct: nil)], alertNames: [])
        let b = WidgetSnapshot(frameTime: Self.t0.addingTimeInterval(5), rooms: [WidgetRoom(name: "Bath", temperatureC: nil, humidityPct: nil, lost: true)], alertNames: [])
        #expect(!b.isRedundant(after: a))
    }

    @Test func oldSnapshotWithoutLostFieldDecodes() throws {
        let json = #"{"frameTime":"2027-01-15T08:00:00Z","rooms":[{"name":"Office","temperatureC":21.5,"humidityPct":48}],"alertNames":[]}"#
        let s = try WidgetSnapshot.decode(Data(json.utf8))
        #expect(s.rooms[0].lost == false)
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

    // MARK: Battery forecast

    private static func snapshot(forecastIn days: Double?) -> WidgetSnapshot {
        WidgetSnapshot(
            frameTime: t0, rooms: [], alertNames: [],
            batteryForecast: days.map { WidgetBatteryForecast(name: "Bath", date: t0.addingTimeInterval($0 * 86_400)) })
    }

    private static func dateText(_ date: Date) -> String { String(PanelClock.format(date: date)!.prefix(10)) }

    @Test func batteryLineShowsDateIn10Days() {
        let s = Self.snapshot(forecastIn: 10)
        #expect(s.batteryLine(now: Self.t0) == "Battery: Bath \(Self.dateText(Self.t0.addingTimeInterval(10 * 86_400)))")
    }

    @Test func batteryLineHidesDateIn40Days() {
        #expect(Self.snapshot(forecastIn: 40).batteryLine(now: Self.t0) == nil)
        #expect(Self.snapshot(forecastIn: 30).batteryLine(now: Self.t0) != nil)
        #expect(Self.snapshot(forecastIn: -5).batteryLine(now: Self.t0) == nil)
        #expect(Self.snapshot(forecastIn: 31).batteryLine(now: Self.t0) == nil)
        #expect(Self.snapshot(forecastIn: -1).batteryLine(now: Self.t0) != nil)
        #expect(Self.snapshot(forecastIn: -2).batteryLine(now: Self.t0) == nil)
    }

    @Test func batteryLineIsNilWithoutForecast() {
        #expect(Self.snapshot(forecastIn: nil).batteryLine(now: Self.t0) == nil)
    }

    @Test func oldSnapshotWithoutForecastFieldDecodes() throws {
        let old = Data(#"{"alertNames":[],"frameTime":"2027-01-15T08:00:00Z","rooms":[]}"#.utf8)
        let decoded = try WidgetSnapshot.decode(old)
        #expect(decoded.batteryForecast == nil)
        #expect(decoded.batteryLine(now: Self.t0) == nil)
    }

    @Test func forecastRoundTripAndRedundancy() throws {
        let s = Self.snapshot(forecastIn: 10)
        #expect(try WidgetSnapshot.decode(s.encoded()) == s)
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("widget-fc-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = WidgetSnapshotStore(directory: dir)
        try store.write(s)
        #expect(store.read() == s)
        // A changed forecast is no redundant write.
        #expect(!Self.snapshot(forecastIn: 11).isRedundant(after: s))
        #expect(Self.snapshot(forecastIn: 10).isRedundant(after: s))
    }

    @Test func replacingForecastKeepsTheOtherFields() {
        let s = Self.sample()
        let f = WidgetBatteryForecast(name: "Bath", date: Self.t0)
        let r = s.replacingForecast(f)
        #expect(r.batteryForecast == f && r.rooms == s.rooms && r.alertNames == s.alertNames && r.cellPercent == s.cellPercent)
        #expect(r.replacingForecast(nil).batteryForecast == nil)
    }

    @Test func buildNamesTheForecastSensor() {
        let frame = TelemetryFrame(sequence: 1, cellPercent: nil, alerts: AlertMask(rawValue: 0), tiles: [])
        let date = Self.t0.addingTimeInterval(86_400)
        let s = WidgetSnapshot.build(frame: frame, config: nil, at: Self.t0, forecast: (sensor: 2, date: date))
        #expect(s.batteryForecast == WidgetBatteryForecast(name: "s2", date: date))
    }
}
