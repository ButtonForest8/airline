package com.patson.model

import com.patson.model.airplane._
import org.scalatest.FunSuite

class AirplaneSellValueSpec extends FunSuite {
  private val model = Model(name = "Test aircraft", capacity = 100, fuelBurn = 1, speed = 1, range = 1, price = 100_000_000,
    lifespan = 20, constructionTime = 1, manufacturer = Manufacturer("Test", "US"), runwayRequirement = 1)

  /** an airplane as addAirplane creates it: value is the list price, purchaseRate records the discount */
  private def boughtNew(price : Int) = Airplane(model = model, owner = Airline("Test airline"), constructedCycle = 0, purchasedCycle = 0,
    condition = Airplane.MAX_CONDITION, depreciationRate = 0, value = model.price, purchaseRate = price.toDouble / model.price)

  private def sellValue(airplane : Airplane) = Computation.calculateAirplaneSellValue(airplane)

  test("selling a newly bought airplane loses money at any discount") {
    List(100_000_000, 80_000_000, 30_000_000, 1_000_000).foreach { price =>
      assert(sellValue(boughtNew(price)) < price)
    }
  }

  test("selling still loses money after depreciation") {
    val airplane = boughtNew(30_000_000).copy(value = 60_000_000)
    assert(sellValue(airplane) < airplane.carryingValue)
  }

  test("replacing with a discounted airplane and then selling loses money") {
    val old = boughtNew(100_000_000).copy(value = 50_000_000)
    val discounted = model.copy(price = 30_000_000)
    val replaced = old.renew(10, discounted)
    assert(sellValue(replaced) < discounted.price)
  }

  test("buying a used airplane and then selling it loses money at any dealer ratio") {
    List(1.2, 1.0, 0.8).foreach { dealerRatio =>
      val listed = boughtNew(30_000_000).copy(value = 40_000_000, dealerRatio = dealerRatio)
      val bought = listed.asUsedPurchase
      assert(bought.value == listed.value)
      assert(bought.carryingValue == listed.dealerValue)
      assert(sellValue(bought) < listed.dealerValue)
    }
  }

  test("selling a premium-priced airplane pays no more than the market value") {
    val airplane = boughtNew(120_000_000)
    assert(sellValue(airplane) == 80_000_000)
  }

  test("a leased airplane has no sale value") {
    val leased = boughtNew(100_000_000).copy(lease = Some(null.asInstanceOf[AircraftLease]))
    assert(sellValue(leased) == 0)
  }
}
