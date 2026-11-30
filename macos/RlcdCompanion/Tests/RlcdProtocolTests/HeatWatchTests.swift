import Testing
@testable import RlcdProtocol

@Suite struct HeatWatchTests {
    @Test func firstMaskGivesNoTile() {
        var watch = HeatWatch()
        #expect(watch.update(mask: 0b101).isEmpty)
        // The first read stored the mask: an equal mask gives no tile, a new bit gives its tile.
        #expect(watch.update(mask: 0b101).isEmpty)
        #expect(watch.update(mask: 0b111) == [1])
    }

    @Test func risingBitGivesItsTileOnce() {
        var watch = HeatWatch()
        _ = watch.update(mask: 0)
        #expect(watch.update(mask: 0b100_0001) == [0, 6])
        #expect(watch.update(mask: 0b100_0001).isEmpty)
    }

    @Test func fallingBitAndEqualMaskGiveNoTile() {
        var watch = HeatWatch()
        _ = watch.update(mask: 0b11)
        #expect(watch.update(mask: 0b11).isEmpty)
        #expect(watch.update(mask: 0b01).isEmpty)
        #expect(watch.update(mask: 0b11) == [1])
    }

    @Test func nilMaskKeepsTheStoredMask() {
        var watch = HeatWatch()
        #expect(watch.update(mask: nil).isEmpty)
        _ = watch.update(mask: 0b01)
        #expect(watch.update(mask: nil).isEmpty)
        #expect(watch.update(mask: 0b01).isEmpty)
        #expect(watch.update(mask: 0b11) == [1])
    }

    @Test func nilMaskBeforeTheFirstReadKeepsTheFirstReadAsBaseline() {
        var watch = HeatWatch()
        _ = watch.update(mask: nil)
        #expect(watch.update(mask: 0b10).isEmpty)
    }

    @Test func bitAboveTileTenIsIgnored() {
        var watch = HeatWatch()
        _ = watch.update(mask: 0)
        #expect(watch.update(mask: 1 << 11).isEmpty)
    }

    @Test func bodyUsesTheRoomName() {
        #expect(HeatWatch.notificationBody(tile: 0, config: nil) == "Heat: Onboard")
        #expect(HeatWatch.notificationBody(tile: 3, config: nil) == "Heat: Slot 3")
    }
}
