import Foundation
import Testing
@testable import RlcdProtocol

@Suite struct CalibrationDueTests {
    private let base = "LATCH vent=000 dry=000 batlow=000 stale=000 wall=000 window=000 rxlow=000 drift=000 heat=000 stuck=000"

    @Test func parsesSetBits() throws {
        let m = try LatchMetrics.parse(line: base + " cal=402")
        #expect(m.calibrationDue == 0x402)
        #expect(m.hasCalibrationDue(sensor: 1))
        #expect(m.hasCalibrationDue(sensor: 10))
        #expect(!m.hasCalibrationDue(sensor: 0))
        #expect(!m.hasCalibrationDue(sensor: 11))
        #expect(!m.hasCalibrationDue(sensor: -1))
    }

    @Test func parsesZeroMask() throws {
        let m = try LatchMetrics.parse(line: base + " cal=000")
        #expect(m.calibrationDue == 0)
        #expect((0...10).allSatisfy { !m.hasCalibrationDue(sensor: $0) })
    }

    @Test func missingFieldGivesNil() throws {
        let m = try LatchMetrics.parse(line: base)
        #expect(m.calibrationDue == nil)
        #expect(!m.hasCalibrationDue(sensor: 1))
    }

    @Test func rejectsBadValues() {
        for bad in [base + " cal=zzz", base + " cal=800", base + " cal=00", base + " cal=0x1", base + " cal="] {
            #expect(throws: ParseError.badLine(bad)) { try LatchMetrics.parse(line: bad) }
        }
    }

    @Test func rowTextForSetBit() throws {
        let m = try LatchMetrics.parse(line: base + " cal=004")
        #expect(SensorHealth.calibrationDueText(latch: m, slot: 2) == "Calibration due")
        #expect(SensorHealth.calibrationDueText(latch: m, slot: 1) == nil)
        #expect(SensorHealth.calibrationDueText(latch: nil, slot: 2) == nil)
        let none = try LatchMetrics.parse(line: base)
        #expect(SensorHealth.calibrationDueText(latch: none, slot: 2) == nil)
    }
}
