package com.patson

import com.patson.model.airplane._
import org.scalatest.{Matchers, WordSpecLike}

class AirplaneModelSimulationSpec extends WordSpecLike with Matchers {
  private val model = Model.models.find(_.name == "Bombardier Q400").get
  private val threshold = AirplaneModelSimulation.getModelLowDemandDiscountThreshold(model)

  private def priceDiscount(airplaneCount : Int) : Option[Double] =
    AirplaneModelSimulation.getModelDiscountsByLowDemand(model, airplaneCount).find(_.discountType == DiscountType.PRICE).map(_.discount)

  "getModelDiscountsByLowDemand".must {
    "give at most 20% off, to a model nobody flies".in {
      priceDiscount(0).get shouldBe 0.20 +- 0.0001
    }
    "shrink the discount as more are flying".in {
      priceDiscount(threshold / 2).get shouldBe 0.10 +- 0.0001
    }
    "give nothing to a popular model".in {
      AirplaneModelSimulation.getModelDiscountsByLowDemand(model, threshold) shouldBe empty
    }
  }
}
