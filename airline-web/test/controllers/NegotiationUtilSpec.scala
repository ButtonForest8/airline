package controllers

import com.patson.model.FlightType
import com.patson.model.FlightType._
import org.specs2.mutable.Specification

class NegotiationUtilSpec extends Specification {
  /** Difficulty from the number of flights alone on a new route, before discounts */
  private def frequencyDifficulty(baseLevel : Int, flightType : FlightType.Value, frequency : Int) : Double = {
    val excess = Math.max(0, frequency - NegotiationUtil.getMaxFrequencyByFlightType(baseLevel, flightType))
    excess * NegotiationUtil.getRequirementMultiplier(flightType) + frequency.toDouble / NegotiationUtil.ADDED_FLIGHTS_PER_DIFFICULTY
  }

  private def bestOdds(difficulty : Double) = NegotiationUtil.computeOdds(difficulty, NegotiationUtil.MAX_LOBBYING_POINTS).values.max

  "NegotiationUtil" should {
    "let the smallest base open a domestic route with two flights a day" in {
      frequencyDifficulty(1, SHORT_HAUL_DOMESTIC, 14) must be_<(4.0)
      bestOdds(frequencyDifficulty(1, SHORT_HAUL_DOMESTIC, 14)) must beCloseTo(1.0, 0.001)
    }
    "make 20 weekly flights possible but uncertain from the smallest base" in {
      bestOdds(frequencyDifficulty(1, SHORT_HAUL_DOMESTIC, 20)) must beBetween(0.2, 0.7)
    }
    "still need a bigger base for many flights" in {
      bestOdds(frequencyDifficulty(1, SHORT_HAUL_DOMESTIC, 28)) must_== 0.0
      bestOdds(frequencyDifficulty(6, SHORT_HAUL_DOMESTIC, 28)) must be_>(0.3)
    }
    "allow more flights at every base level, and the most on short domestic routes" in {
      (1 to 15).foreach { level =>
        NegotiationUtil.getMaxFrequencyByFlightType(level + 1, SHORT_HAUL_DOMESTIC) must be_>(NegotiationUtil.getMaxFrequencyByFlightType(level, SHORT_HAUL_DOMESTIC))
        NegotiationUtil.getMaxFrequencyByFlightType(level, SHORT_HAUL_DOMESTIC) must be_>(NegotiationUtil.getMaxFrequencyByFlightType(level, SHORT_HAUL_INTERNATIONAL))
        NegotiationUtil.getMaxFrequencyByFlightType(level, SHORT_HAUL_INTERNATIONAL) must be_>(NegotiationUtil.getMaxFrequencyByFlightType(level, LONG_HAUL_INTERCONTINENTAL))
      }
      ok
    }
  }
}
