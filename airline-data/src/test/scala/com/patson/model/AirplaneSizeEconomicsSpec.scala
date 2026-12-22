package com.patson.model

import com.patson.model.airplane.Model
import org.scalatest.{Matchers, WordSpec}

class AirplaneSizeEconomicsSpec extends WordSpec with Matchers {
  private def model(name : String) = Model.modelByName(name)
  private def burnPerSeat(name : String) = model(name).fuelBurn.toDouble / model(name).capacity

  "fuel burn".must {
    "be left alone for small and supersonic airplanes" in {
      model("Bombardier CRJ200").fuelBurn shouldBe 95
      val concorde = Model.models.find(_.airplaneType == Model.Type.SUPERSONIC).get
      Model.scaleFuelBurn(concorde) shouldBe concorde
    }
    "be scaled down for bigger airplanes" in {
      burnPerSeat("Airbus A320") shouldBe 2.59 +- 0.02
      burnPerSeat("Airbus A380-800") shouldBe 2.56 +- 0.02
    }
    "never make a bigger airplane burn less in total than a smaller one with the same base burn per seat" in {
      def scaled(capacity : Int) = Model.scaleFuelBurn(model("Airbus A320").copy(capacity = capacity, fuelBurn = capacity * 4)).fuelBurn
      (50 to 900 by 10).map(scaled).sliding(2).foreach { case Seq(smaller, bigger) => bigger should be > smaller }
    }
  }

  "slot fee".must {
    "not cost an A320 more per seat than a CRJ200 by a wide margin" in {
      val airport = Airport("", "", "Test", 0, 0, "", "", "", size = 5, baseIncome = 0, basePopulation = 0)
      airport.initAirlineBases(List.empty)
      val airline = Airline.fromId(1)
      def perSeat(name : String) = airport.slotFee(model(name), airline).toDouble / model(name).capacity
      perSeat("Airbus A320") should be <= perSeat("Bombardier CRJ200") * 1.2
    }
  }
}
