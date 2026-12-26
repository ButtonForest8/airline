package com.patson.model.oil

import com.patson.OilSimulation
import com.patson.model.economy.OilMarket
import org.scalatest.Matchers
import org.scalatest.WordSpecLike

import scala.util.Random

class JetFuelSwapCurveSpec extends WordSpecLike with Matchers {
  private def steady(price: Double) = JetFuelSpot(price, price)
  private def prices(spot: JetFuelSpot) = JetFuelSwapCurve.curve(spot).map(_.price)

  "The jet fuel swap curve" should {
    "slope down when fuel is expensive" in {
      val quotes = prices(steady(140))
      quotes shouldBe quotes.sorted.reverse
      quotes.head should be < 140.0
      quotes.last should be < 95.0
    }

    "slope up when fuel is cheap" in {
      val quotes = prices(steady(50))
      quotes shouldBe quotes.sorted
      quotes.head should be > 50.0
      quotes.last should be > 80.0
    }

    "stay nearly flat at the long-run price" in {
      prices(steady(OilPrice.DEFAULT_PRICE)).foreach { price =>
        price should be > OilPrice.DEFAULT_PRICE
        price should be <= OilPrice.DEFAULT_PRICE + 2
      }
    }

    "price in a move that is still under way" in {
      JetFuelSwapCurve.quotePrice(JetFuelSpot(155, 85), 10) should be > JetFuelSwapCurve.quotePrice(steady(155), 10)
    }

    "cost more during a shortage, but less the longer the contract" in {
      val shortage = JetFuelSpot(130, 130, OilMarket(135, 0.12))
      JetFuelSwapCurve.quotePrice(shortage, 25) should be > JetFuelSwapCurve.quotePrice(steady(130), 25)
      JetFuelSwapCurve.quotePrice(shortage, 200) should be < 105.0
    }

    "quote the same price for a contract as the curve shows" in {
      val spot = JetFuelSpot(120, 110)
      JetFuelSwapCurve.curve(spot).foreach { point =>
        OilContract.getOilContract(null, spot, 1000, 1, point.maturityWeeks).contractPrice shouldBe point.price
      }
    }

    "handle a maturity outside the allowed range" in {
      JetFuelSwapCurve.quotePrice(steady(100), 0) shouldBe 100.01
      JetFuelSwapCurve.quotePrice(steady(100), -5) shouldBe 100.01
      JetFuelSwapCurve.quotePrice(steady(100), Int.MaxValue) shouldBe JetFuelSwapCurve.quotePrice(steady(100), OilContract.MAX_DURATION)
    }

    "match the average simulated spot price" in {
      val random = new Random(4242L)
      for (spot <- List(steady(50), steady(85), steady(140), JetFuelSpot(155, 85)); weeks <- List(10, 50, 200)) {
        val runs = 4000
        val average = (1 to runs).map { _ =>
          var current = spot
          var total = 0.0
          for (_ <- 0 until weeks) {
            total += current.price
            current = JetFuelSpot(OilSimulation.computeNextPrice(current.price, current.price - current.previousPrice, OilMarket.NORMAL, random), current.price)
          }
          total / weeks
        }.sum / runs
        JetFuelSwapCurve.quotePrice(spot, weeks) shouldBe average +- 2.5
      }
    }
  }
}
