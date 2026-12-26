package com.patson

import com.patson.data.{AirportSource, CountrySource, EventSource}
import com.patson.model.event.{EventType, Olympics}
import com.patson.model.{PassengerType, _}

import java.util
import java.util.concurrent.ThreadLocalRandom
import scala.collection.immutable.Map
import scala.collection.mutable
import scala.collection.mutable.ListBuffer
import scala.collection.parallel.CollectionConverters._
import scala.util.Random
import FlightType._


object DemandGenerator {
  def main(args : Array[String]) : Unit = {
    println("Loading airports")
    val airports = AirportSource.loadAllAirports(true, true)
    val airportsByIata = airports.map(a => (a.iata, a)).toMap
    println(s"Loaded ${airports.length} airports")
    val demand = computeDemand(0, airports)
    println(s"Demand chunks ${demand.length}. Demand total pax ${demand.map(_._3).sum}")


    val pairs : List[(String, String)] = List(
      "NRT" -> "HND" , "LHR" -> "BHX", "LHR" -> "CDG", "SIN" -> "KUL", "LHR" -> "EDI", "SGN" -> "DAD", "ICN" -> "CJU", "LHR" -> "FCO",
      "JFK" -> "LAX" , "JFK" -> "LHR", "IND" -> "SWF", "JFK" -> "OPO", "IND" -> "OPO", "BOM" -> "DEL"
    )

    pairs.foreach {
      case (a1, a2) =>
        var y = 0
        var j = 0
        var f = 0
        demand.foreach {
          case(group, toAirport, pax) =>
            if ((group.fromAirport.iata == a1 && toAirport.iata == a2) || (group.fromAirport.iata == a2 && toAirport.iata == a1)) {
              if (group.preference.preferredLinkClass == FIRST) {
                f += pax
              } else if (group.preference.preferredLinkClass == BUSINESS) {
                j += pax
              } else {
                y += pax
              }
            }
        }
        println(s"$a1 -> $a2 $y/$j/$f")
    }


  }
//  implicit val actorSystem = ActorSystem("rabbit-akka-stream")
//
//  import actorSystem.dispatcher
//
//  implicit val materializer = FlowMaterializer()
//  private[this] val FIRST_CLASS_INCOME_MIN = 15000
  private[this] val FIRST_CLASS_INCOME_MAX = 100_000
  private[this] val FIRST_CLASS_PERCENTAGE_MAX = Map(PassengerType.BUSINESS -> 0.08, PassengerType.TOURIST -> 0.02, PassengerType.OLYMPICS -> 0.03) //max 8% first (Business passenger), 2% first (Tourist)
  private[this] val BUSINESS_CLASS_INCOME_MAX = 100_000
  private[this] val BUSINESS_CLASS_PERCENTAGE_MAX = Map(PassengerType.BUSINESS -> 0.3, PassengerType.TOURIST -> 0.10, PassengerType.OLYMPICS -> 0.15) //max 30% business (Business passenger), 10% business (Tourist)

  private val DROP_DEMAND_THRESHOLDS = new Array[Int](FlightType.values.size)
//  FlightType.values.foreach {  flightType =>
//    val threshold = flightType match {
//      case SHORT_HAUL_DOMESTIC => 5
//      case MEDIUM_HAUL_DOMESTIC => 5
//      case LONG_HAUL_DOMESTIC => 5
//      case SHORT_HAUL_INTERNATIONAL | SHORT_HAUL_INTERCONTINENTAL => 5
//
//      case _ => 0
//    }
//    DROP_DEMAND_THRESHOLDS(flightType.id) = threshold
//  }

  val MIN_DISTANCE = 50
  val DIMINISHED_DEMAND_THRESHOLD = 400 //distance within this range will be diminished
  
//  val defaultTotalWorldPower = {
//    AirportSource.loadAllAirports(false).filter { _.iata != ""  }.map { _.power }.sum
//  }
//  mainFlow
//  
//  def mainFlow() = {
//    Await.ready(computeDemand(), Duration.Inf)
//    
//    actorSystem.shutdown()
//  }
  /**
    * @param servedAirportIds if defined, leave out the demand from or to any other airport, as nobody can travel there. That is most of the demand.
    *                         Event demand is always complete, as the statistics of the Olympics include passengers without any route
    */
  def computeDemand(cycle: Int, airports : List[Airport], servedAirportIds : Option[collection.Set[Int]] = None) : List[(PassengerGroup, Airport, Int)] = {
    val servedAirports = servedAirportIds match {
      case Some(airportIds) => airports.filter(airport => airportIds.contains(airport.id))
      case None => airports
    }
    val allDemands = computeBaseDemand(servedAirports) ++ generateEventDemand(cycle, airports)

    //for each city generate different preferences. Not in parallel, as the ids of the preferences come from a shared counter
    val allDemandsWithPreferences = allDemands.map {
      case (fromAirport, toAirportsWithDemand) => (fromAirport, toAirportsWithDemand, getFlightPreferencePoolOnAirport(fromAirport))
    }

    allDemandsWithPreferences.par.map {
      case (fromAirport, toAirportsWithDemand, flightPreferencesPool) => splitDemand(fromAirport, toAirportsWithDemand, flightPreferencesPool)
    }.toList.flatten
  }

  /**
    * Everything that the plain demand depends on, apart from data that cannot change while the game is running
    */
  private[this] case class PlainDemandInput(airports : List[(Int, String, Double, Double, String, String, Int, Int, Long, List[AirportFeature])], countryRelationships : Map[(String, String), Int])
  @volatile private[this] var lastPlainDemand : Option[(PlainDemandInput, Map[Int, Long])] = None

  /**
    * Total direct demand from and to each airport, ignoring anything that players built (assets, bases) and aviation hubs
    *
    * This goes through every pair of airports, so the last result is kept until any of the airports or country relationships change
    */
  def computePlainDemandByAirport(sourceAirports : List[Airport]) : Map[Airport, Long] = {
    val airports = sourceAirports.map { airport =>
      val clone = airport.copy()
      clone.initAssets(List.empty)
      clone.initFeatures(airport.features.filter(_.featureType != AirportFeatureType.AVIATION_HUB))
      clone.initAirlineBases(List.empty)
      clone
    }

    val input = PlainDemandInput(airports.map { airport =>
      (airport.id, airport.iata, airport.latitude, airport.longitude, airport.countryCode, airport.zone, airport.size, airport.baseIncome, airport.basePopulation, airport.getFeatures())
    }, CountrySource.getCountryMutualRelationships())

    val demandByAirportId = lastPlainDemand match {
      case Some((lastInput, lastResult)) if lastInput == input => lastResult
      case _ =>
        val result = computePlainDemandByAirportId(airports)
        lastPlainDemand = Some((input, result))
        result
    }
    sourceAirports.flatMap(airport => demandByAirportId.get(airport.id).map(demand => (airport, demand))).toMap
  }

  private[this] def computePlainDemandByAirportId(airports : List[Airport]) : Map[Int, Long] = {
    val result = mutable.HashMap[Int, Long]()
    computeBaseDemand(airports).foreach {
      case (fromAirport, toAirportsWithDemand) => toAirportsWithDemand.foreach {
        case (toAirport, (_, demand)) =>
          val pax = LinkClass.values.map(demand(_)).filter(_ > 0).sum
          result.put(fromAirport.id, result.getOrElse(fromAirport.id, 0L) + pax)
          result.put(toAirport.id, result.getOrElse(toAirport.id, 0L) + pax)
      }
    }
    result.toMap
  }

  private[this] def computeBaseDemand(allAirports : List[Airport]) : List[(Airport, List[(Airport, (PassengerType.Value, LinkClassValues))])] = {
    val countryRelationships = CountrySource.getCountryMutualRelationships()
    val airports = allAirports.filter(_.population != 0) //there is no demand from or to the others
    airports.par.map { fromAirport =>
      val demandList = ListBuffer[(Airport, (PassengerType.Value, LinkClassValues))]()
      airports.foreach { toAirport =>
        val relationship = countryRelationships.getOrElse((fromAirport.countryCode, toAirport.countryCode), 0)
        val distance = Computation.calculateDistance(fromAirport, toAirport)
        val businessDemand = computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.BUSINESS, distance)
        val touristDemand = computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.TOURIST, distance)

        if (businessDemand.total > 0) {
          demandList.append((toAirport, (PassengerType.BUSINESS, businessDemand)))
        }
        if (touristDemand.total > 0) {
          demandList.append((toAirport, (PassengerType.TOURIST, touristDemand)))
        }
      }
      (fromAirport, demandList.toList)
    }.toList
  }

  private[this] val BASE_DEMAND_CHUNK_SIZE = 10

  /**
    * Split the demand from an airport into small chunks, each with a random preference
    */
  private[this] def splitDemand(fromAirport : Airport, toAirportsWithDemand : List[(Airport, (PassengerType.Value, LinkClassValues))], flightPreferencesPool : FlightPreferencePool) : List[(PassengerGroup, Airport, Int)] = {
    val chunks = ListBuffer[(PassengerGroup, Airport, Int)]()
    //there are millions of chunks but only a few groups, so share the instances
    val passengerGroupsByType = PassengerType.values.toList.map(passengerType => (passengerType, new util.IdentityHashMap[FlightPreference, PassengerGroup]())).toMap

    toAirportsWithDemand.foreach {
      case (toAirport, (passengerType, demand)) =>
        val passengerGroups = passengerGroupsByType(passengerType)
        LinkClass.values.foreach { linkClass =>
          if (demand(linkClass) > 0) {
            val preferences = flightPreferencesPool.getApplicablePreferences(linkClass, fromAirport, toAirport)
            val random = ThreadLocalRandom.current()
            var remainingDemand = demand(linkClass)
            while (remainingDemand > 0) {
              val chunkSize = Math.min(remainingDemand, BASE_DEMAND_CHUNK_SIZE + random.nextInt(BASE_DEMAND_CHUNK_SIZE))
              val preference = preferences(random.nextInt(preferences.length))
              var passengerGroup = passengerGroups.get(preference)
              if (passengerGroup == null) {
                passengerGroup = PassengerGroup(fromAirport, preference, passengerType)
                passengerGroups.put(preference, passengerGroup)
              }
              chunks.append((passengerGroup, toAirport, chunkSize))
              remainingDemand -= chunkSize
            }
          }
        }
    }
    chunks.toList
  }

  def computeDemandBetweenAirports(fromAirport : Airport, toAirport : Airport, relationship : Int, passengerType : PassengerType.Value) : LinkClassValues = {
    computeDemandBetweenAirports(fromAirport, toAirport, relationship, passengerType, Computation.calculateDistance(fromAirport, toAirport))
  }

  private[this] def computeDemandBetweenAirports(fromAirport : Airport, toAirport : Airport, relationship : Int, passengerType : PassengerType.Value, distance : Int) : LinkClassValues = {
    if (fromAirport == toAirport || fromAirport.population == 0 || toAirport.population == 0 || distance <= MIN_DISTANCE) {
      LinkClassValues.getInstance(0, 0, 0)
    } else {
      val flightType = Computation.getFlightType(fromAirport, toAirport, distance)

      //assumption - 1 passenger each week from airport with 1 million pop and 50k income will want to travel to an airport with 1 million pop at income level 25 for business
      //             0.3 passenger in same condition for sightseeing (very low as it should be mainly driven by feature)
      //we are using income level for to airport as destination income difference should have less impact on demand compared to origination airport (and income level is log(income))
      val toAirportIncomeLevel = toAirport.incomeLevel

      val lowIncomeThreshold = Country.LOW_INCOME_THRESHOLD + 10_000 //due to a bug in v2, we need to increase this a bit to avoid demand collapse in low income countries

      val fromAirportAdjustedIncome : Double = if (fromAirport.income > Country.HIGH_INCOME_THRESHOLD) { //to make high income airport a little bit less overpowered
        Country.HIGH_INCOME_THRESHOLD + (fromAirport.income - Country.HIGH_INCOME_THRESHOLD) / 3
      } else if (fromAirport.income < lowIncomeThreshold) { //to make low income airport a bit stronger
        val delta = lowIncomeThreshold - fromAirport.income
        lowIncomeThreshold - delta * 0.3 //so a 0 income country will be boosted to 21000, a 10000 income country will be boosted to 24000
      } else {
        fromAirport.income
      }
        
      val fromAirportAdjustedPower = fromAirportAdjustedIncome * fromAirport.population

      val ADJUST_FACTOR = 0.35

      var baseDemand: Double = (fromAirportAdjustedPower.doubleValue() / 1000000 / 50000) * (toAirport.population.doubleValue() / 1000000 * toAirportIncomeLevel / 10) * (passengerType match {
        case PassengerType.BUSINESS => 6
        case PassengerType.TOURIST | PassengerType.OLYMPICS =>
          if (fromAirport.incomeLevel > 25) {
            1 + (fromAirport.incomeLevel - 25) / 10
          } else {
            1
          }
      }) * ADJUST_FACTOR

      if (fromAirport.countryCode != toAirport.countryCode) {
        val multiplier = {
            if (relationship <= -3) 0
            else if (relationship == -2) 0.1
            else if (relationship == -1) 0.2
            else if (relationship == 0) 0.5
            else if (relationship == 1) 0.8
            else if (relationship == 2) 1.2
            else if (relationship == 3) 2
            else 3
            //take note that we cannot add domestic here, otherwise it buffs domestic traffic with charms too much...
        }
        baseDemand = baseDemand * multiplier //keep using baseDemand here, otherwise it would change too many existing calculations later on
      }

      var adjustedDemand = baseDemand
      //adjustment : extra bonus to tourist supply for rich airports, up to double at every 20 income level increment

      //bonus for domestic and short-haul flight
      adjustedDemand = adjustedDemand * (flightType match {
        case SHORT_HAUL_DOMESTIC => 10
        case SHORT_HAUL_INTERNATIONAL | SHORT_HAUL_INTERCONTINENTAL => 2.5
        case MEDIUM_HAUL_DOMESTIC  => 8
        case LONG_HAUL_DOMESTIC  => 6.5
        case MEDIUM_HAUL_INTERNATIONAL | MEDIUM_HAUL_INTERCONTINENTAL => 1.0
        case LONG_HAUL_INTERNATIONAL | LONG_HAUL_INTERCONTINENTAL => 0.35
        case ULTRA_LONG_HAUL_INTERCONTINENTAL => 0.25
      })
      
      
      //adjustments : these zones do not have good ground transport
      if (fromAirport.zone == toAirport.zone) {
        if (fromAirport.zone == "AF") {
          adjustedDemand +=  baseDemand * 2
        } else if (fromAirport.zone == "SA") {
          adjustedDemand +=  baseDemand * 1
        } else if (fromAirport.zone == "OC" || fromAirport.zone == "NA") {
          adjustedDemand +=  baseDemand * 0.5
        }
      }
      
      //adjustments : China has very extensive highspeed rail network
      if (fromAirport.countryCode == "CN" && toAirport.countryCode == "CN") {
        adjustedDemand *= 0.6
      }

      //adjust by features
      fromAirport.getFeatures().foreach { feature =>
        val adjustment = feature.demandAdjustment(baseDemand, passengerType, fromAirport.id, fromAirport, toAirport, flightType, relationship)
        adjustedDemand += adjustment
      }
      toAirport.getFeatures().foreach { feature => 
        val adjustment = feature.demandAdjustment(baseDemand, passengerType, toAirport.id, fromAirport, toAirport, flightType, relationship)
        adjustedDemand += adjustment
      }

      if (adjustedDemand >= 100 && distance < DIMINISHED_DEMAND_THRESHOLD) { //diminished demand for ultra short routes
        adjustedDemand = 100 + (adjustedDemand - 100) * (distance - MIN_DISTANCE) / (DIMINISHED_DEMAND_THRESHOLD - MIN_DISTANCE)
      }

      //the formula is far too low for some places, so use real traffic there. Never lowers the demand
      RealRouteDemand.weeklyDemand(fromAirport, toAirport, passengerType).foreach { realDemand =>
        adjustedDemand = Math.max(adjustedDemand, realDemand)
      }
      
      //compute demand composition. depends on from airport income
      val income = fromAirport.income

      var firstClassPercentage : Double =
        if (flightType != SHORT_HAUL_DOMESTIC) {
          if (income >= FIRST_CLASS_INCOME_MAX) {
            FIRST_CLASS_PERCENTAGE_MAX(passengerType) 
          } else { 
            FIRST_CLASS_PERCENTAGE_MAX(passengerType) * income / FIRST_CLASS_INCOME_MAX
          }
        } else {
         0 
        }
      var businessClassPercentage : Double = {
        if (income >= BUSINESS_CLASS_INCOME_MAX) {
          BUSINESS_CLASS_PERCENTAGE_MAX(passengerType)
        } else {
          BUSINESS_CLASS_PERCENTAGE_MAX(passengerType) * income / BUSINESS_CLASS_INCOME_MAX
        }
      }

      if (flightType == SHORT_HAUL_DOMESTIC) {
        firstClassPercentage *= 0.5
        businessClassPercentage *= 0.5
      } else if (flightType == SHORT_HAUL_INTERNATIONAL || flightType == SHORT_HAUL_INTERCONTINENTAL) {
        firstClassPercentage *= 0.75
        businessClassPercentage *= 0.75
      }

      var firstClassDemand = (adjustedDemand * firstClassPercentage).toInt
      var businessClassDemand = (adjustedDemand * businessClassPercentage).toInt
      val economyClassDemand = adjustedDemand.toInt - firstClassDemand - businessClassDemand
      
      //add extra business and first class demand from lounge for major airports
      if (fromAirport.size >= Lounge.LOUNGE_PASSENGER_AIRPORT_SIZE_REQUIREMENT && toAirport.size >= Lounge.LOUNGE_PASSENGER_AIRPORT_SIZE_REQUIREMENT) { 
        firstClassDemand = (firstClassDemand * 2.5).toInt
        businessClassDemand = (businessClassDemand * 2.5).toInt
      }

      val demand = LinkClassValues.getInstance(economyClassDemand, businessClassDemand, firstClassDemand)

      //drop tiny demand to speed up sim
//      if (demand.total < DROP_DEMAND_THRESHOLDS(flightType.id)) {
//        LinkClassValues.getInstance(0, 0, 0)
//      } else {
//        demand
//      }

      demand

    }
  }


  def generateEventDemand(cycle : Int, airports : List[Airport]) : List[(Airport, List[(Airport, (PassengerType.Value, LinkClassValues))])] = {
    val eventDemand = ListBuffer[(Airport, List[(Airport, (PassengerType.Value, LinkClassValues))])]()
    EventSource.loadEvents().filter(_.isActive(cycle)).foreach { event =>
      event match {
        case olympics : Olympics => eventDemand.appendAll(generateOlympicsDemand(cycle, olympics, airports))
        case _ => //
      }

    }
    eventDemand.toList
  }


  val OLYMPICS_DEMAND_BASE = 50000
  def generateOlympicsDemand(cycle: Int, olympics : Olympics, airports : List[Airport]) : List[(Airport, List[(Airport, (PassengerType.Value, LinkClassValues))])]  = {
    if (olympics.currentYear(cycle) == 4) { //only has special demand on 4th year
      val week = (cycle - olympics.startCycle) % Olympics.WEEKS_PER_YEAR //which week is this
      val demandMultiplier = Olympics.getDemandMultiplier(week)
      Olympics.getSelectedAirport(olympics.id) match {
        case Some(selectedAirport) => generateOlympicsDemand(cycle, demandMultiplier, Olympics.getAffectedAirport(olympics.id, selectedAirport), airports)
        case None => List.empty
      }
    } else {
      List.empty
    }

  }

  def generateOlympicsDemand(cycle: Int, demandMultiplier : Int, olympicsAirports : List[Airport], allAirports : List[Airport]) : List[(Airport, List[(Airport, (PassengerType.Value, LinkClassValues))])]  = {
    val totalDemand = OLYMPICS_DEMAND_BASE * demandMultiplier

    val countryRelationships = CountrySource.getCountryMutualRelationships()
    //use existing logic, just scale the total back to totalDemand at the end
    val unscaledDemands = ListBuffer[(Airport, List[(Airport, (PassengerType.Value, LinkClassValues))])]()
    val otherAirports = allAirports.filter(airport => !olympicsAirports.map(_.id).contains(airport.id))

    otherAirports.foreach { airport =>
      val unscaledDemandsOfThisFromAirport = ListBuffer[(Airport, (PassengerType.Value, LinkClassValues))]()
      val fromAirport = airport
      olympicsAirports.foreach {  olympicsAirport =>
        val toAirport = olympicsAirport
        val relationship = countryRelationships.getOrElse((fromAirport.countryCode, toAirport.countryCode), 0)
        val computedDemand = computeDemandBetweenAirports(fromAirport, toAirport, relationship, PassengerType.OLYMPICS)
        if (computedDemand.total > 0) {
          unscaledDemandsOfThisFromAirport.append((toAirport, (PassengerType.OLYMPICS, computedDemand)))
        }
      }
      unscaledDemands.append((fromAirport, unscaledDemandsOfThisFromAirport.toList))
    }

    //now scale all the demands based on the totalDemand
    val unscaledTotalDemands = unscaledDemands.map {
      case (toAirport, unscaledDemandsOfThisToAirport) => unscaledDemandsOfThisToAirport.map {
        case (fromAirport, (passengerType, demand)) => demand.total
      }.sum
    }.sum
    val multiplier = totalDemand.toDouble / unscaledTotalDemands
    println(s"olympics scale multiplier is $multiplier")
    val scaledDemands = unscaledDemands.map {
      case (toAirport, unscaledDemandsOfThisToAirport) =>
        (toAirport, unscaledDemandsOfThisToAirport.map {
          case (fromAirport, (passengerType, unscaledDemand)) =>
            (fromAirport, (passengerType, unscaledDemand * multiplier))
        })
    }.toList

    scaledDemands

  }
  
  def getFlightPreferencePoolOnAirport(homeAirport : Airport) : FlightPreferencePool = {
    val flightPreferences = ListBuffer[(FlightPreference, Int)]()
    //ECONOMY prefs
//    flightPreferences.append((SimplePreference(homeAirport, 0.7, ECONOMY), 1)) //someone that does not care much
//    flightPreferences.append((SimplePreference(homeAirport, 0.9, ECONOMY), 1))
    
    val budgetTravelerMultiplier =
      if (homeAirport.income < Country.LOW_INCOME_THRESHOLD / 2) {
        3
      } else if (homeAirport.income < Country.LOW_INCOME_THRESHOLD) {
    	  2
  	  } else {
        1
      }
    
    for (i <- 0 until budgetTravelerMultiplier) {
      flightPreferences.append((SimplePreference(homeAirport, 1.2, ECONOMY), 2))
      flightPreferences.append((SimplePreference(homeAirport, 1.3, ECONOMY), 2)) //quite sensitive to price
      flightPreferences.append((SimplePreference(homeAirport, 1.4, ECONOMY), 1)) //very sensitive to price
      flightPreferences.append((SimplePreference(homeAirport, 1.5, ECONOMY), 1)) //very sensitive to price
    }
    
    flightPreferences.append((SpeedPreference(homeAirport, ECONOMY), 2))
    flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, ECONOMY, loungeLevelRequired = 0), 4))
    flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, ECONOMY, loungeLevelRequired = 0), 4))
    flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, ECONOMY, loungeLevelRequired = 0, loyaltyRatio = 1.1), 2))
    flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, ECONOMY, loungeLevelRequired = 0, loyaltyRatio = 1.2), 1))
    
    
    //BUSINESS prefs
    for (i <- 0 until 2) { //bit more randomness - set variation per group
      flightPreferences.append((SpeedPreference(homeAirport, BUSINESS), 3))
      flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, BUSINESS, loungeLevelRequired = 0), 2))
      flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, BUSINESS, loungeLevelRequired = 0, loyaltyRatio = 1), 2))
      flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, BUSINESS, loungeLevelRequired = 1, loyaltyRatio = 1.1), 1))
      flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, BUSINESS, loungeLevelRequired = 2, loyaltyRatio = 1.1), 1))
      flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, BUSINESS, loungeLevelRequired = 3, loyaltyRatio = 1.2), 1))
    }
    
    //FIRST prefs 
    flightPreferences.append((SpeedPreference(homeAirport, FIRST), 1))
    flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, FIRST, loungeLevelRequired = 0, loyaltyRatio = 1), 2))
    flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, FIRST, loungeLevelRequired = 1, loyaltyRatio = 1.1), 1))
    flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, FIRST, loungeLevelRequired = 2, loyaltyRatio = 1.1), 1))
    flightPreferences.append((AppealPreference.getAppealPreferenceWithId(homeAirport, FIRST, loungeLevelRequired = 3, loyaltyRatio = 1.2), 1))
    
    
    new FlightPreferencePool(flightPreferences.toList)
  }
  
  sealed case class Demand(businessDemand : LinkClassValues, touristDemand : LinkClassValues)
}
