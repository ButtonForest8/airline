package com.patson.model.oil

import org.scalatest.Matchers
import org.scalatest.WordSpecLike

class JetFuelSwapCurveSpec extends WordSpecLike with Matchers {
  "The jet fuel swap curve" should {
    "quote from simulated spot and increase transparently with maturity" in {
      val spotPrice = 85.0
      val points = JetFuelSwapCurve.curve(spotPrice)

      points.map(_.maturityWeeks) shouldBe JetFuelSwapCurve.STANDARD_MATURITIES_WEEKS
      points.head.price shouldBe 85.31
      points.last.price shouldBe 91.25
      points.map(_.price).sliding(2).filter(_.size == 2).foreach { pair =>
        pair(1) should be > pair(0)
      }
      JetFuelSwapCurve.quotePrice(spotPrice, 100) shouldBe
        points.find(_.maturityWeeks == 100).get.price
    }
  }
}
