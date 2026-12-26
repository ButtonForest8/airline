package com.patson.model.oil

import com.patson.OilSimulation
import com.patson.model.economy.OilMarket

/** Current spot price, and last week's, since recent moves tend to continue for a few weeks */
case class JetFuelSpot(price: Double, previousPrice: Double, market: OilMarket = OilMarket.NORMAL)

case class JetFuelSwapCurvePoint(maturityWeeks: Int, price: Double)

/**
  * Prices a swap at the average spot price expected over its life, plus a risk spread. The market knows the state of the
  * world economy, but expects it to return to normal. The curve slopes down when fuel is expensive and up when it is cheap.
  */
object JetFuelSwapCurve {
  val RISK_SPREAD_PER_WEEK = 0.01
  val STANDARD_MATURITIES_WEEKS = List(10, 25, 50, 100, 150, 200)

  /** Spot path without noise. Starts at the current price, which is what a new swap first settles against */
  private def expectedSpotPrices(spot: JetFuelSpot): Iterator[Double] =
    Iterator.iterate(spot) { current =>
      JetFuelSpot(OilSimulation.computeNextPrice(current.price, current.price - current.previousPrice, noise = 0, current.market), current.price, current.market.fading)
    }.map(_.price)

  def quotePrice(spot: JetFuelSpot, maturityWeeks: Int): Double = {
    //quotes are requested while the player is still typing, so the maturity may be out of range
    val weeks = Math.max(1, Math.min(OilContract.MAX_DURATION, maturityWeeks))
    val price = expectedSpotPrices(spot).take(weeks).sum / weeks + RISK_SPREAD_PER_WEEK * weeks
    BigDecimal(price).setScale(2, BigDecimal.RoundingMode.HALF_UP).toDouble
  }

  def curve(spot: JetFuelSpot): List[JetFuelSwapCurvePoint] = {
    STANDARD_MATURITIES_WEEKS.map { maturityWeeks =>
      JetFuelSwapCurvePoint(maturityWeeks, quotePrice(spot, maturityWeeks))
    }
  }
}
