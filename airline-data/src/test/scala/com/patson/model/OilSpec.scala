package com.patson.model

import scala.collection.mutable.Map
import org.scalatest.BeforeAndAfterAll
import org.scalatest.Finders
import org.scalatest.Matchers
import org.scalatest.WordSpecLike
import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.testkit.ImplicitSender
import org.apache.pekko.testkit.TestKit
import com.patson.Util
import scala.collection.mutable.ListBuffer
import com.patson.OilSimulation
import com.patson.model.economy.OilMarket
import com.patson.model.oil.OilPrice
import scala.util.Random
 
class OilSpec(_system: ActorSystem) extends TestKit(_system) with ImplicitSender
  with WordSpecLike with Matchers with BeforeAndAfterAll {
 
  def this() = this(ActorSystem("MySpec"))
 
  override def afterAll {
    TestKit.shutdownActorSystem(system)
  }

  import FlightType._
  //200 km = 150
  //1000 km = 150 + 100 = 250  (800 * 0.125) 
  //2000 km = 250 + 100 = 350  (1000 * 0.1)
  //10000 km = 350 + 400 = 750 (8000 * 0.05)
  "compute oil price".must {
    "keep market prices within realistic bounds".in {
      val prices = ListBuffer[Double]()
      for (i <- 0 until 10000) {
        val nextPrice = OilSimulation.getNextPrice(prices.toList)
        assert(nextPrice >= OilSimulation.MIN_PRICE && nextPrice <= OilSimulation.MAX_PRICE)
        prices += nextPrice
      }
      assert(prices.min >= 25)
      assert(prices.max <= 280)
    }

    "follow the world economy and stay within its bounds".in {
      val shortage = OilMarket(140, 0.12)
      var price = OilPrice.DEFAULT_PRICE
      var velocity = 0.0
      for (_ <- 0 until 12) {
        val nextPrice = OilSimulation.computeNextPrice(price, velocity, 0, shortage)
        velocity = nextPrice - price
        price = nextPrice
      }
      price should be > 125.0
      OilSimulation.computeNextPrice(30, -40, -10, OilMarket.NORMAL) shouldBe OilSimulation.MIN_PRICE
      OilSimulation.computeNextPrice(270, 60, 10, OilMarket(300, 0.12)) shouldBe OilSimulation.MAX_PRICE
    }
    
    "keep the long-run market near its benchmark".in {
      val prices = ListBuffer[Double]()
      for (i <- 0 until 10000) {
        val nextPrice = OilSimulation.getNextPrice(prices.toList)
        prices += nextPrice
      }
      val priceAverage = prices.sum / prices.length
      assert(priceAverage >= OilPrice.DEFAULT_PRICE - 8)
      assert(priceAverage <= OilPrice.DEFAULT_PRICE + 15)
    }

    "keep black-swan prices rare in the normal weekly distribution".in {
      val random = new Random(8706L)
      var price = OilPrice.DEFAULT_PRICE
      var velocity = 0.0
      var lowPriceCycles = 0
      var highPriceCycles = 0
      val cycles = 100000

      for (_ <- 0 until cycles) {
        val nextPrice = OilSimulation.computeNextPrice(price, velocity, OilMarket.NORMAL, random)
        velocity = nextPrice - price
        price = nextPrice
        if (price <= 30) lowPriceCycles += 1
        if (price >= 200) highPriceCycles += 1
      }

      lowPriceCycles.toDouble / cycles should be < 0.01
      highPriceCycles.toDouble / cycles should be < 0.01
    }
    
  }
}
