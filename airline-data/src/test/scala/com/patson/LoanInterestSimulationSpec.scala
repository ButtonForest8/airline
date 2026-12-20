package com.patson

import org.scalatest.{Matchers, WordSpecLike}
import com.patson.LoanInterestRateSimulation._

class LoanInterestSimulationSpec extends WordSpecLike with Matchers {

  "getNextRate".must {
    "Return the default rate if there's no previous rates".in {
       val nextRate = LoanInterestRateSimulation.getNextRate(List.empty[BigDecimal])
       assert(nextRate == DEFAULT_ANNUAL_RATE)
    }
    "reset legacy rates outside the simulated SOFR range".in {
      LoanInterestRateSimulation.getNextRate(List(BigDecimal(0.20))) shouldBe BigDecimal(DEFAULT_ANNUAL_RATE).setScale(4)
    }
    "Always return a rate within boundary if there's only one rate".in {
      for (i <- 0 until 10000) {
        val nextRate = LoanInterestRateSimulation.getNextRate(List(DEFAULT_ANNUAL_RATE))
        assert(nextRate >= DEFAULT_ANNUAL_RATE - MAX_DELTA)
        assert(nextRate <= DEFAULT_ANNUAL_RATE + MAX_DELTA)
      }
    }
    "Always return a rate within boundary".in {
      var previousRates = List[BigDecimal]()
      for (i <- 0 until 10000) {
        val nextRate = LoanInterestRateSimulation.getNextRate(previousRates)
        assert(nextRate >= MIN_RATE)
        assert(nextRate <= MAX_RATE)

        if (previousRates.length >= PREVIOUS_RATE_ENTRIES_TO_CONSIDER) {
          previousRates = previousRates.drop(1)
        }
        previousRates = previousRates :+ nextRate
      }
    }
    "mean revert around a plausible simulated SOFR".in {
      var previousRates = List[BigDecimal]()
      var rateTotal = BigDecimal(0)
      val runCount = 10000
      for (i <- 0 until runCount) {
        val nextRate = LoanInterestRateSimulation.getNextRate(previousRates)
        rateTotal += nextRate

        if (previousRates.length >= PREVIOUS_RATE_ENTRIES_TO_CONSIDER) {
          previousRates = previousRates.drop(1)
        }
        previousRates = previousRates :+ nextRate
      }

      val averageRate = rateTotal.toDouble / runCount
      assert(averageRate >= 0.025)
      assert(averageRate <= 0.07)
    }

  }

}
