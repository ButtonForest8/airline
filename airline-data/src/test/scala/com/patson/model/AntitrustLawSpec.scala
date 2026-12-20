package com.patson.model

import org.scalatest.FunSuite

class AntitrustLawSpec extends FunSuite {
  test("market share limits reflect country economic size") {
    assert(AntitrustLaw.maximumMarketShare(Country("XX", "Small", 2_000_000, 10_000, 5)) == 1.0)
    assert(AntitrustLaw.maximumMarketShare(Country("NO", "Norway", 5_000_000, 80_000, 10)) == 0.8)
    assert(AntitrustLaw.maximumMarketShare(Country("US", "United States", 300_000_000, 80_000, 10)) == 0.5)
  }

  test("the early airline exemption and non-expanding changes bypass antitrust checks") {
    val country = Country("US", "United States", 300_000_000, 80_000, 10)
    val marketShare = Some(CountryMarketShare("US", Map(1 -> 100L)))

    assert(AntitrustLaw.restrictionReason(country, 19, 1, 100L, marketShare).isEmpty)
    assert(AntitrustLaw.restrictionReason(country, 20, 1, 0L, marketShare).isEmpty)
  }

  test("projected share cannot exceed the local limit once the exemption ends") {
    val country = Country("US", "United States", 300_000_000, 80_000, 10)
    val marketShare = Some(CountryMarketShare("US", Map(1 -> 40L, 2 -> 60L)))

    assert(AntitrustLaw.restrictionReason(country, 20, 1, 20L, marketShare).isEmpty)
    assert(AntitrustLaw.restrictionReason(country, 20, 1, 21L, marketShare).isDefined)
  }
}
