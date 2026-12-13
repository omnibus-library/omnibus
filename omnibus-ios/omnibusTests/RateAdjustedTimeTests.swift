//  RateAdjustedTimeTests.swift
//  Rate-adjusted time math behind the player's "left" labels and stats.
//
//  `Format.atRate` converts book-time seconds into the wall-clock time a
//  listener at a given playback rate actually experiences. Two consumers
//  depend on it staying exact: the player's scrubber-row readouts (elapsed
//  and both remaining labels), and the session tracker's per-tick accrual
//  (the periodic observer fires in media time, so each 0.5s tick is divided
//  by the rate before it counts toward listening stats).

import Testing

@testable import omnibus

@Suite("Rate-adjusted time")
struct RateAdjustedTimeTests {
    @Test("divides remaining seconds by the playback rate")
    func dividesByRate() {
        #expect(Format.atRate(600, rate: 2.0) == 300)
        #expect(Format.atRate(600, rate: 0.5) == 1200)
        #expect(Format.atRate(600, rate: 1.0) == 600)
    }

    @Test("falls back to the unscaled value for invalid rates")
    func fallsBackForInvalidRates() {
        #expect(Format.atRate(600, rate: 0) == 600)
        #expect(Format.atRate(600, rate: -1) == 600)
        #expect(Format.atRate(600, rate: .nan) == 600)
        #expect(Format.atRate(600, rate: .infinity) == 600)
    }
}
