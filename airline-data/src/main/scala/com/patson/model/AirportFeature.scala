package com.patson.model

import com.patson.model.airplane.Model
import com.patson.model.airplane.Model.Type
import FlightType._
import com.patson.AviationHubSimulation
import com.patson.data.{AirportSource, CountrySource}
import com.patson.DemandGenerator.Demand
import com.patson.model.AirportFeatureType.{AVIATION_HUB, AirportFeatureType, DOMESTIC_AIRPORT, FINANCIAL_HUB, GATEWAY_AIRPORT, INTERNATIONAL_HUB, ISOLATED_TOWN, UNKNOWN, VACATION_HUB}
import com.patson.model.IsolatedTownFeature.HUB_RANGE_BRACKETS

import java.util.concurrent.ConcurrentHashMap


abstract class AirportFeature {
  val MAX_STRENGTH = 100
  def strength : Int
  //def airportId : Int
  def featureType : AirportFeatureType.Value
  val strengthFactor : Double = strength.toDouble / MAX_STRENGTH
  
  def demandAdjustment(rawDemand : Double, passengerType : PassengerType.Value, airportId : Int, fromAirport : Airport, toAirport : Airport, flightType : FlightType.Value, relationship : Int) : Double
  def airportBoosts : Option[(Airport, AirportBoostType.Value) => Double] = None

  lazy val getDescription = {
    featureType match {
      case INTERNATIONAL_HUB => "International Hub - Attracts more international passengers especially business travelers"
      case VACATION_HUB => "Vacation Hub - Attracts more tourist passengers"
      case FINANCIAL_HUB => "Financial Hub - Attracts more business passengers"
      case DOMESTIC_AIRPORT => "Domestic Airport"
      case ISOLATED_TOWN => s"Isolated Town - Increases demand flying to the nearest airports with at least 100000 pop within ${this.asInstanceOf[IsolatedTownFeature].boostRange}km. The higher the strength, the longer the range, and the more people live here, the more airports"
      case GATEWAY_AIRPORT => "Gateway Airport - Easier negotiation and more passengers with other gateway airports"
      case AVIATION_HUB => "Aviation Hub - Increases population and income"
      case UNKNOWN => "Unknown"
    }
  }
}

object AirportFeature {
  import AirportFeatureType._
  def apply(featureType : AirportFeatureType, strength : Int) : AirportFeature = {
    featureType match {
      case INTERNATIONAL_HUB => InternationalHubFeature(strength)  
      case VACATION_HUB => VacationHubFeature(strength)
      case FINANCIAL_HUB => FinancialHubFeature(strength)
      case DOMESTIC_AIRPORT => DomesticAirportFeature(strength)
      case GATEWAY_AIRPORT => GatewayAirportFeature()
      case ISOLATED_TOWN => IsolatedTownFeature(strength)
      case AVIATION_HUB => AviationHubFeature(strength)
    }
  }
}

sealed case class InternationalHubFeature(baseStrength : Int, boosts : List[AirportBoost] = List.empty) extends AirportFeature {
  val featureType = AirportFeatureType.INTERNATIONAL_HUB
  override def demandAdjustment(rawDemand : Double, passengerType : PassengerType.Value, airportId : Int, fromAirport : Airport, toAirport : Airport, flightType : FlightType, relationship : Int) : Double = {
    if (airportId == toAirport.id) { //only affect if as a destination
      val multiplier =
        if (passengerType == PassengerType.BUSINESS) { //more obvious for business travelers
          2  
        } else {
          0.5
        }
      if (flightType == SHORT_HAUL_INTERNATIONAL || flightType == MEDIUM_HAUL_INTERNATIONAL || flightType == SHORT_HAUL_INTERCONTINENTAL || flightType == MEDIUM_HAUL_INTERCONTINENTAL) {
        (rawDemand * (strengthFactor * 0.5) * multiplier).toInt //at MAX_STREGTH, add 1x for business traveler, 0.2x for tourists (short haul)   
      } else if (flightType == LONG_HAUL_INTERNATIONAL || flightType == LONG_HAUL_INTERCONTINENTAL || flightType == ULTRA_LONG_HAUL_INTERCONTINENTAL) {
        (rawDemand * (strengthFactor * 1) * multiplier).toInt //at MAX_STREGTH, add 2x for business traveler, 0.4x for tourists (long haul)
      } else {
        0
      }
    } else {
      0
    }
  }

  override lazy val strength = baseStrength + boosts.filter(_.boostType == AirportBoostType.INTERNATIONAL_HUB).map(_.value).sum.toInt
}

sealed case class VacationHubFeature(baseStrength : Int, boosts : List[AirportBoost] = List.empty) extends AirportFeature {
  val featureType = AirportFeatureType.VACATION_HUB
  override def demandAdjustment(rawDemand : Double, passengerType : PassengerType.Value, airportId : Int, fromAirport : Airport, toAirport : Airport, flightType : FlightType.Value, relationship : Int) : Double = {
    if (toAirport.id == airportId && passengerType == PassengerType.TOURIST) { //only affect if as a destination and tourists
      val goFactor = { //out of how many people, will there be 1 going to this spot per year
        if (flightType == SHORT_HAUL_DOMESTIC) {
          50
        } else if (flightType == LONG_HAUL_DOMESTIC || flightType == MEDIUM_HAUL_DOMESTIC) {
          150  
        } else if (flightType == SHORT_HAUL_INTERNATIONAL) {
          100
        } else {
          250
        }
      }
      (fromAirport.population / goFactor / 52 * fromAirport.income / 50000  * strengthFactor).toInt //assume in a city of 50k income out of goFactor people, 1 will visit this spot at full strength (10)
    } else {
      0
    }
  }

  override lazy val strength = baseStrength + boosts.filter(_.boostType == AirportBoostType.VACATION_HUB).map(_.value).sum.toInt
}

sealed case class FinancialHubFeature(baseStrength : Int, boosts : List[AirportBoost] = List.empty) extends AirportFeature {
  val featureType = AirportFeatureType.FINANCIAL_HUB
  override def demandAdjustment(rawDemand : Double, passengerType : PassengerType.Value, airportId : Int, fromAirport : Airport, toAirport : Airport, flightType : FlightType.Value, relationship : Int) : Double = {
    if (toAirport.id == airportId && passengerType == PassengerType.BUSINESS) { //only affect if as a destination and tourists
      val goFactor = 500 //out of how many people, will there be 1 going to this spot per year

      (fromAirport.population / goFactor / 52 * fromAirport.income / 50000  * strengthFactor).toInt //assume in a city of 50k income out of goFactor people, 1 will visit this spot
    } else {
      0
    }
  }
  override lazy val strength = baseStrength + boosts.filter(_.boostType == AirportBoostType.FINANCIAL_HUB).map(_.value).sum.toInt
}

sealed case class DomesticAirportFeature(strength : Int) extends AirportFeature {
  val featureType = AirportFeatureType.DOMESTIC_AIRPORT
  override def demandAdjustment(rawDemand : Double, passengerType : PassengerType.Value, airportId : Int, fromAirport : Airport, toAirport : Airport, flightType : FlightType.Value, relationship : Int) : Double = {
    if (FlightType.getCategory(flightType) == FlightCategory.DOMESTIC) {
       (rawDemand * (strengthFactor)).toInt // * 2 demand 
    } else {
       (-1 * rawDemand * (strengthFactor)).toInt //remove all demand if it's a purely domestic one (stregth 10)
    }
  }
}

object GatewayAirportFeature {
  val MAX_WEEKLY_TRIPS_PER_PERSON = 0.05 //to one partner, for each passenger type

  private lazy val gateways : List[Airport] = AirportSource.loadAllAirports(loadFeatures = true).filter(airport => airport.basePopulation > 0 && isGateway(airport))
  private lazy val countryRelationships = CountrySource.getCountryMutualRelationships()
  private val partnersByGateway = new ConcurrentHashMap[(Double, Double, String, Int), Set[String]]()

  def isGateway(airport : Airport) : Boolean = airport.getFeatures().exists(_.featureType == AirportFeatureType.GATEWAY_AIRPORT)

  /** Extra demand between two gateways if they had enough people for it, mostly for tiny island nations */
  private def getFullBonus(fromPower : Long, toPower : Long, flightType : FlightType.Value) : Double = {
    val base = (fromPower + toPower) / 20000

    if (base >= 1) {
      val distanceMultiplier = {
        if (flightType == FlightType.SHORT_HAUL_INTERNATIONAL) {
          6
        } else if (flightType ==  FlightType.SHORT_HAUL_INTERCONTINENTAL ||
          flightType ==  FlightType.MEDIUM_HAUL_INTERNATIONAL
        ) {
          3
        } else {
          0.25
        }
      }
      Math.log(base) * distanceMultiplier
    } else {
      0
    }
  }

  /** With how many other gateways the airport gets the bonus: 1 below 1,000 people, 26 at 5,000 and all of them from about 16,000 */
  def getPartnerCount(population : Long) : Int = {
    val thousands = Math.min(population, 100_000) / 1000.0
    1 + (thousands * thousands).toInt
  }

  /** IATA codes of the gateways that a small one gets the bonus with: those with the highest bonus, so big ones nearby */
  private def isPartner(airport : Airport, other : Airport) : Boolean = {
    val count = getPartnerCount(airport.population)
    count >= gateways.size || partnersByGateway.computeIfAbsent((airport.latitude, airport.longitude, airport.countryCode, count), _ =>
      gateways
        .filter(gateway => gateway.countryCode != airport.countryCode && countryRelationships.getOrElse((airport.countryCode, gateway.countryCode), 0) >= 0)
        .sortBy(gateway => (-getFullBonus(airport.basePower, gateway.basePower, Computation.getFlightType(airport, gateway)), Computation.calculateDistance(airport, gateway)))
        .take(count).map(_.iata).toSet
    ).contains(other.iata)
  }

  def getBonus(fromAirport : Airport, toAirport : Airport, flightType : FlightType.Value) : Double = {
    if (isPartner(fromAirport, toAirport) && isPartner(toAirport, fromAirport)) {
      val limit = 2 + Math.min(fromAirport.population, toAirport.population) * MAX_WEEKLY_TRIPS_PER_PERSON
      Math.min(getFullBonus(fromAirport.power, toAirport.power, flightType), limit)
    } else {
      0
    }
  }
}

sealed case class GatewayAirportFeature() extends AirportFeature {
  val featureType = AirportFeatureType.GATEWAY_AIRPORT
  def strength = 0
  override def demandAdjustment(rawDemand : Double, passengerType : PassengerType.Value, airportId : Int, fromAirport : Airport, toAirport : Airport, flightType : FlightType.Value, relationship : Int) : Double = {
    if (airportId != fromAirport.id) {
      0
    } else if (relationship < 0) {
      0
    } else if (FlightType.getCategory(flightType) == FlightCategory.DOMESTIC) {
      0
    } else if (GatewayAirportFeature.isGateway(fromAirport) && GatewayAirportFeature.isGateway(toAirport)) {
      GatewayAirportFeature.getBonus(fromAirport, toAirport, flightType)
    } else {
      0
    }
  }
}

object IsolatedTownFeature {
  val ISOLATION_MAX_POP = 50000 //MAX pop to be consider isolated. Otherwise it has the right mass to be alone
  val HUB_MIN_POP = 100000 //Not considered as isolated if there's a HUB within HUB_RANGE
  val HUB_RANGE_BRACKETS = Array(300, 500, 1000, 2000) //if couldn't find a major airport within

  val POP_PER_HUB = 300 //the bonus only goes to the nearest hub, and one more for every 300 people. Some villages have almost a hundred in range
  val MAX_WEEKLY_TRIPS_PER_PERSON = 0.05 //to one hub, for each passenger type

  private lazy val hubs : List[Airport] = AirportSource.loadAllAirports().filter(_.basePopulation >= HUB_MIN_POP)
  private val nearestHubsByTown = new ConcurrentHashMap[(Double, Double, String, Int, Int), Set[String]]()

  /** IATA codes of the hubs in range that people from the town go to: the nearest ones, those in their own country first */
  private def getNearestHubs(town : Airport, range : Int) : Set[String] = {
    val count = 1 + (town.population / POP_PER_HUB).toInt
    nearestHubsByTown.computeIfAbsent((town.latitude, town.longitude, town.countryCode, range, count), _ =>
      hubs.filter(hub => hub.iata != town.iata && Computation.calculateDistance(town, hub) <= range).sortBy(hub => (hub.countryCode != town.countryCode, Computation.calculateDistance(town, hub))).take(count).map(_.iata).toSet
    )
  }

  /** The bonus is meant for a town of some size, so a village only gets the part that it has people for, and only to its nearest hubs */
  def limitBonus(bonus : Double, town : Airport, hub : Airport, range : Int) : Double = {
    if (getNearestHubs(town, range).contains(hub.iata)) Math.min(bonus, 2 + town.population * MAX_WEEKLY_TRIPS_PER_PERSON) else 0
  }
}

sealed case class IsolatedTownFeature(strength : Int) extends AirportFeature {
  val featureType = AirportFeatureType.ISOLATED_TOWN
  val boostRange =
    if (strength < HUB_RANGE_BRACKETS.size) { //up to 4
      HUB_RANGE_BRACKETS(strength)
    } else {
      HUB_RANGE_BRACKETS.last + 1000
    }

  import IsolatedTownFeature._
  override def demandAdjustment(rawDemand : Double, passengerType : PassengerType.Value, airportId : Int, fromAirport : Airport, toAirport : Airport, flightType : FlightType.Value, relationship : Int) : Double = {
    if (toAirport.population >= HUB_MIN_POP) {
      val distance = Computation.calculateDistance(fromAirport, toAirport)
      if (distance <= boostRange) {
        val bonus = if (rawDemand < 0.01) { //up to 30
          5 + rawDemand / 0.01 * 25
        } else if (rawDemand <= 0.1) { //up to 60
          30 + rawDemand / 0.1 * 30
        } else if (rawDemand <= 0.5) { //up to 100
          60 + rawDemand / 0.5 * 40
        } else if (rawDemand <= 2) { //up to 150
          100 + rawDemand / 2 * 50
        } else if (rawDemand <= 5) { //up to 200
          150 + rawDemand / 5 * 50
        } else if (rawDemand <= 10) { //up to 250
          200 + rawDemand / 10 * 50
        } else {
          250 + rawDemand * 3
        }
        limitBonus(bonus, fromAirport, toAirport, boostRange)
      } else {
        0
      }
    } else {
      0
    }
  }
}

sealed case class AviationHubFeature(strength : Int) extends AirportFeature {
  val featureType = AirportFeatureType.AVIATION_HUB
  val POPULATION_BOOST_PER_LEVEL = 20_000
  val INCOME_BOOST_PER_LEVEL = 100
  override def demandAdjustment(rawDemand : Double, passengerType : PassengerType.Value, airportId : Int, fromAirport : Airport, toAirport : Airport, flightType : FlightType.Value, relationship : Int) : Double = {
    0
  }

  override val airportBoosts : Option[(Airport, AirportBoostType.Value) => Double] = Some {
    case (airport, AirportBoostType.POPULATION) => strength * POPULATION_BOOST_PER_LEVEL //max 2m pop bonus
    case (airport, AirportBoostType.INCOME) => strength * INCOME_BOOST_PER_LEVEL //max 10,000 extra income
    case _ => 0
  }
}


object AirportFeatureType extends Enumeration {
    type AirportFeatureType = Value
    val INTERNATIONAL_HUB, VACATION_HUB, FINANCIAL_HUB, DOMESTIC_AIRPORT, ISOLATED_TOWN, GATEWAY_AIRPORT, AVIATION_HUB, UNKNOWN = Value
}
