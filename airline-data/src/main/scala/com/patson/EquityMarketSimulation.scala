package com.patson

import com.patson.data._

import java.util.concurrent.ThreadLocalRandom

object EquityMarketSimulation {
  def simulate(cycle: Int): Unit = {
    EquityMarketSource.loadAllListings().foreach { listing =>
      val valuation = EquityValuationSource.load(listing.airlineId, cycle + 1)
      val marketShock = BigDecimal(ThreadLocalRandom.current().nextDouble(-0.02, 0.02))
      EquityMarketSource.updateMarketPrice(listing.airlineId, valuation, cycle, marketShock)
    }
  }
}
