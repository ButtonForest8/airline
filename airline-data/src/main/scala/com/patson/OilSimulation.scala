package com.patson

import com.patson.data._
import com.patson.model.economy.OilMarket
import com.patson.model.oil.OilPrice
import scala.util.Random

object OilSimulation {
  def simulate(cycle: Int) : Unit = {
    val fromCycle = cycle - 10
    val prices = OilSource.loadOilPricesFromCycle(fromCycle).sortBy(_.cycle).map(_.price)
    val nextPrice = getNextPrice(prices, WorldEconomySource.loadForCycle(cycle).oilMarket)
    OilSource.saveOilPrice(OilPrice(nextPrice, cycle))
    //purge 200 turns ago
    OilSource.deleteOilPricesUpToCycle(cycle - 200)
    
    
    //expire contracts
    val expiringContracts = OilSource.loadAllOilContracts().filter(contract => contract.startCycle + contract.contractDuration <= cycle)
    expiringContracts.foreach(OilSource.deleteOilContract(_))
    
  }
  
  def getPriceVelocity(price1 : Double, price2 : Double) = {
    price2 - price1      
  }
  
  def getPriceAccelaration(price1 : Double, price2 : Double, price3 : Double) = {
    getPriceVelocity(price2, price3) - getPriceVelocity(price1, price2)
  }
  
  
  
  def getNextPrice(prices : List[Double], market : OilMarket = OilMarket.NORMAL) = {
    if (prices.length == 0) {
      OilPrice.DEFAULT_PRICE
    } else if (prices.length == 1) {
      //computeNextPrice(prices(0), 0, 0)  
      computeNextPrice(prices(0), 0, market)
//    } else if (prices.length == 2) {
//      computeNextPrice(prices(1), getPriceVelocity(prices(0), prices(1)), 0)
    } else {
      val lastIndex = prices.length - 1
      //computeNextPrice(prices(lastIndex), getPriceVelocity(prices(lastIndex - 1), prices(lastIndex)), getPriceAccelaration(prices(lastIndex - 2), prices(lastIndex - 1), prices(lastIndex)))
      computeNextPrice(prices(lastIndex), getPriceVelocity(prices(lastIndex - 1), prices(lastIndex)), market)
    }
  }
  
//  val MAX_ACCELERATION = 3
//  val MAX_ACCELERATION_DELTA = 1
  val MIN_PRICE = OilPrice.MIN_PRICE
  val MAX_PRICE = OilPrice.MAX_PRICE
  val LONG_RUN_PRICE = OilPrice.DEFAULT_PRICE
  val MAX_WEEKLY_CHANGE = 45.0
  val MOMENTUM_FACTOR = 0.50
  val WEEKLY_NOISE_STANDARD_DEVIATION = 1.5
  val HIGH_PRICE_THRESHOLD = 180.0
  val LOW_PRICE_THRESHOLD = 45.0

  def computeNextPrice(previousPrice: Double, previousVelocity: Double, market: OilMarket = OilMarket.NORMAL, random: Random = Random): Double =
    computeNextPrice(previousPrice, previousVelocity, random.nextGaussian() * WEEKLY_NOISE_STANDARD_DEVIATION, market)

  /** Sudden shortages and gluts come from the world economy, which moves the price that the market is heading for */
  private[patson] def computeNextPrice(previousPrice: Double, previousVelocity: Double, noise: Double, market: OilMarket): Double = {
    val meanReversion = (market.targetPrice - previousPrice) * market.reversion
    val marketVelocity = previousVelocity * MOMENTUM_FACTOR + meanReversion + noise
    val boundedVelocity = Math.max(-MAX_WEEKLY_CHANGE, Math.min(MAX_WEEKLY_CHANGE, marketVelocity))
    val newPrice = Math.max(MIN_PRICE, Math.min(MAX_PRICE, previousPrice + boundedVelocity))

    BigDecimal(newPrice).setScale(2, BigDecimal.RoundingMode.HALF_UP).toDouble
  }
}