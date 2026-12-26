package com.patson

import java.math.MathContext

import com.patson.data._
import com.patson.model.bank.LoanInterestRate

import scala.util.Random

object LoanInterestRateSimulation {

  val PREVIOUS_RATE_ENTRIES_TO_CONSIDER = 20

  def simulate(cycle: Int) : Unit = {
    val fromCycle = cycle - PREVIOUS_RATE_ENTRIES_TO_CONSIDER //last 20 weeks have influence on the rate calculation
    val rates = BankSource.loadLoanInterestRatesFromCycle(fromCycle).sortBy(_.cycle).map(_.annualRate)
    val nextRate = getNextRate(rates, WorldEconomySource.loadForCycle(cycle).interestRateTarget)
    if (!rates.isEmpty) {
      println(s"Interest rate simulation [previous rate : ${rates.last}, new rate : $nextRate]")
    }

    BankSource.saveLoanInterestRate(LoanInterestRate(nextRate, cycle))
    //purge 200 turns ago
    BankSource.deleteLoanInterestRatesUpToCycle(cycle - 200)
  }

  val toBigDecimal : Double => BigDecimal =  (in: Double) => {
    BigDecimal.valueOf(in).setScale(4)
  }
  
  /** @param target the rate that central banks are aiming at. They act more often while they are far from it */
  def getNextRate(previousRates : List[BigDecimal], target : BigDecimal = DEFAULT_ANNUAL_RATE) : BigDecimal = {
    if (previousRates.isEmpty) {
      return DEFAULT_ANNUAL_RATE
    }
    if (previousRates.last < MIN_RATE || previousRates.last > MAX_RATE) {
      return BigDecimal(DEFAULT_ANNUAL_RATE).setScale(4, BigDecimal.RoundingMode.HALF_UP)
    }
    //check when was the last time a rate changed
    var walker = previousRates.last
    var cycleCount = 0
    val previousChangedRate = previousRates.reverse.find { rate =>
      cycleCount += 1
      if (rate != walker) { //found it
        true
      } else {
        walker = rate
        false
      }
    }

    //cycle count contains either the last change, or the max of the list length - both can be used for the next logic

    //the closer a change has been made the less likely it will change again
    val shouldChange =
      if (cycleCount > 10 || (cycleCount > 3 && (target - previousRates.last).abs > FAR_FROM_TARGET)) { //50% if > 10
        Random.nextBoolean()
      } else if (cycleCount > 5) { //otherwise 1/3
        Random.nextInt(3) == 2
      } else { //low chance
        Random.nextInt(20) <= cycleCount
      }

    if (shouldChange) { //now find out about the velocity
      val previousDelta : BigDecimal = previousChangedRate match {
        case Some(lastChangedRate) =>
          previousRates.last - lastChangedRate
        case None => 0
      }
      simulateNextRate(previousRates.last, previousDelta, target)
    } else { //same rate as previous one
      previousRates.last
    }
  }

  val DEFAULT_ANNUAL_RATE : Double = 0.045
  val MAX_DELTA : BigDecimal = 0.0025
  val FAR_FROM_TARGET : BigDecimal = 0.01
  val RATE_STEP : BigDecimal= 0.0005
  val MIN_RATE : BigDecimal= 0.005
  val MAX_RATE: BigDecimal = BigDecimal(0.10)
  val BOUNDARY_ZONE_FACTOR : BigDecimal = 0.25 //top 25% and bottom 25% are considered outside of boundary
  val BOUNDARY_ZONE_DELTA_ADJUSTMENT = 0.0005
  val HIGH_RATE_THRESHOLD = MAX_RATE - (MAX_RATE - MIN_RATE) * BOUNDARY_ZONE_FACTOR
  val LOW_RATE_THRESHOLD = MIN_RATE + (MAX_RATE - MIN_RATE) * BOUNDARY_ZONE_FACTOR

  def simulateNextRate(previousRate : BigDecimal, previousDelta : BigDecimal, target : BigDecimal = DEFAULT_ANNUAL_RATE) : BigDecimal = {
     var newDelta = (Random.nextInt((MAX_DELTA / RATE_STEP).toInt) + 1) * RATE_STEP

     if (Random.nextBoolean()) {
       newDelta *= -1 //could either go up or down
     }

     //now adjust it based on previous delta - if it was dropping, then it's more likely to just drop more

     newDelta += (target - previousRate) * 0.1 + previousDelta * 0.2
     newDelta = newDelta.max(MAX_DELTA * -1).min(MAX_DELTA)

     var newRate = previousRate + newDelta
     if (newRate > MAX_RATE) {
       newRate = MAX_RATE
     } else if (newRate < MIN_RATE) {
       newRate = MIN_RATE
     }
     newRate.setScale(4, BigDecimal.RoundingMode.HALF_UP)
  }
}