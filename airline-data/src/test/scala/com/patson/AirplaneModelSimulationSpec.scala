package com.patson

import com.patson.model.airplane._
import org.scalatest.{Matchers, WordSpecLike}

class AirplaneModelSimulationSpec extends WordSpecLike with Matchers {
  private val model = Model.models.find(_.name == "Bombardier Q400").get
  private val threshold = AirplaneModelSimulation.getModelLowDemandDiscountThreshold(model)

  /** price of a whole order, as the shop computes it */
  private def orderPrice(quantity : Int) : Long =
    model.applyDiscount(ModelDiscount.getVolumeDiscount(model.id, quantity).toList).price.toLong * quantity

  "getModelDiscountsByLowDemand".must {
    "speed up delivery of a model nobody flies, without lowering its price".in {
      AirplaneModelSimulation.getModelDiscountsByLowDemand(model, 0).map(_.discountType) shouldBe List(DiscountType.CONSTRUCTION_TIME)
    }
    "give nothing to a popular model".in {
      AirplaneModelSimulation.getModelDiscountsByLowDemand(model, threshold) shouldBe empty
    }
  }

  "volume discount".must {
    "not apply to a single airplane".in {
      ModelDiscount.getVolumeDiscount(model.id, 1) shouldBe None
      orderPrice(1) shouldBe model.price
    }
    "grow with the order up to 20%".in {
      ModelDiscount.volumeDiscount(10) shouldBe 0.036 +- 0.0001
      ModelDiscount.volumeDiscount(51) shouldBe 0.2 +- 0.0001
      ModelDiscount.volumeDiscount(500) shouldBe 0.2 +- 0.0001
    }
    "never make a bigger order cheaper than a smaller one".in {
      (1 to 200).map(orderPrice).sliding(2).foreach { case Seq(smaller, bigger) => bigger should be > smaller }
    }
  }
}
