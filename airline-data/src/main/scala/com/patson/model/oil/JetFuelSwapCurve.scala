package com.patson.model.oil

case class JetFuelSwapCurvePoint(maturityWeeks: Int, price: Double)

object JetFuelSwapCurve {
  val CARRY_RATE_PER_WEEK = 0.00025
  val RISK_SPREAD_PER_WEEK = 0.01
  val STANDARD_MATURITIES_WEEKS = List(10, 25, 50, 100, 150, 200)

  def quotePrice(spotPrice: Double, maturityWeeks: Int): Double = {
    val price = spotPrice * (1 + CARRY_RATE_PER_WEEK * maturityWeeks) +
      RISK_SPREAD_PER_WEEK * maturityWeeks
    BigDecimal(price).setScale(2, BigDecimal.RoundingMode.HALF_UP).toDouble
  }

  def curve(spotPrice: Double): List[JetFuelSwapCurvePoint] = {
    STANDARD_MATURITIES_WEEKS.map { maturityWeeks =>
      JetFuelSwapCurvePoint(maturityWeeks, quotePrice(spotPrice, maturityWeeks))
    }
  }
}
