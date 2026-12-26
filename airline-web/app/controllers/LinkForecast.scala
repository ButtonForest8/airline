package controllers

import com.patson.LinkSimulation
import com.patson.model._
import com.patson.model.airplane._
import com.patson.util.AirplaneOwnershipInfo
import play.api.libs.json._

/**
  * What a planned route would bring in an average week. The amounts come from LinkSimulation itself, so that they
  * match the weekly result of the route once it flies with that many passengers. Nothing here is saved.
  */
object LinkForecast {
  val LOAD_PERCENTAGES = List(70, 85, 100)
  val LEASE_TERM = 5 * LeasePricing.WEEKS_PER_YEAR

  case class Week(loadPercentage : Int, result : LinkConsumptionDetails, delayCompensation : Int, extraOvertime : Long) {
    val leaseInterest : Int = result.leaseInterest.getOrElse(0)
    /** after lease interest, as everywhere else a route's profit is shown */
    val profit : Long = result.profit.toLong - delayCompensation - leaseInterest - extraOvertime
  }

  case class Forecast(link : Link, weeks : List[Week], breakEvenPercentage : Option[Int])

  /**
    * @param plannedLink    airplanes still on order count as delivered
    * @param allAssignments what the airplanes fly at the moment, by airplane id
    * @param extraOvertime  overtime pay the route would add at its base
    * @param fareLevel      what passengers pay at the moment compared to the prices of the route, see WorldEconomy
    */
  def forecast(plannedLink : Link, allAssignments : Map[Int, LinkAssignments], ownershipInfo : AirplaneOwnershipInfo, extraOvertime : Long, fareLevel : Double) : Forecast = {
    val plannedAssignments = plannedLink.getAssignedAirplanes().toList.filter(_._2.frequency > 0)
    val assignmentsByAirplaneId : Map[Int, LinkAssignments] = plannedAssignments.map {
      case (airplane, assignment) =>
        val otherAssignments = allAssignments.get(airplane.id).map(_.assignments).getOrElse(Map.empty) - plannedLink.id
        (airplane.id, LinkAssignments(otherAssignments + (plannedLink.id -> assignment)))
    }.toMap
    val airplanes : Map[Airplane, LinkAssignment] = plannedAssignments.map {
      case (airplane, assignment) =>
        val flightMinutes = assignmentsByAirplaneId(airplane.id).assignments.values.map(_.flightMinutes).sum
        (airplane.copy(isReady = true, depreciationRate = depreciationRate(airplane.model, flightMinutes)), assignment)
    }.toMap

    //the simulation charges maintenance by the variety of the fleet, which this route could increase
    val currentFactor = AirplaneMaintenanceUtil.getMaintenanceFactor(plannedLink.airline.id)
    val plannedFactor = AirplaneMaintenanceUtil.computeMaintenanceFactor(AirplaneOwnershipInfo(ownershipInfo.airplanes ++ airplanes.keys))

    def week(loadPercentage : Int) : Week = {
      val link = plannedLink.copy()
      link.setAssignedAirplanes(airplanes)
      link.addSoldSeats(LinkClassValues.getInstance(
        link.capacity(ECONOMY) * loadPercentage / 100,
        link.capacity(BUSINESS) * loadPercentage / 100,
        link.capacity(FIRST) * loadPercentage / 100))
      val (result, _) = LinkSimulation.computeLinkAndLoungeConsumptionDetail(link, 0, assignmentsByAirplaneId, List.empty, fareLevel)
      val maintenanceCost = (result.maintenanceCost / currentFactor * plannedFactor).toInt
      val adjustedResult = result.copy(maintenanceCost = maintenanceCost, profit = result.profit + result.maintenanceCost - maintenanceCost)
      Week(loadPercentage, adjustedResult, expectedDelayCompensation(link), extraOvertime)
    }

    val link = plannedLink.copy()
    link.setAssignedAirplanes(airplanes)
    Forecast(link, LOAD_PERCENTAGES.map(week), (1 to 100).find(week(_).profit >= 0))
  }

  /** same as AirplaneSimulation, which wears an airplane down faster the more it flies */
  private def depreciationRate(model : Model, flightMinutes : Int) : Int = {
    val utilizationRate = Math.min(1.0, flightMinutes.toDouble / Airplane.MAX_FLIGHT_MINUTES)
    val baseDecayRate = Airplane.MAX_CONDITION.toDouble / model.lifespan
    com.patson.AirplaneSimulation.computeDepreciationRate(model, baseDecayRate / 3 + baseDecayRate * (2.0 / 3) * utilizationRate)
  }

  /** delays are drawn at random every week, see LinkSimulation.simulateLinkError. This is their average cost */
  private def expectedDelayCompensation(link : Link) : Int = {
    import LinkSimulation._
    val inServiceAirplanes = link.inServiceAirplanes.keys.toList
    if (inServiceAirplanes.isEmpty || link.frequency == 0) {
      0
    } else {
      //flights are divided evenly over the airplanes
      val flightsPerAirplane = link.frequency.toDouble / inServiceAirplanes.size
      var cancellations, majorDelays, minorDelays = 0.0
      inServiceAirplanes.foreach { airplane =>
        val wear = (Airplane.MAX_CONDITION - airplane.condition) / Airplane.MAX_CONDITION * flightsPerAirplane
        val (cancellation, major, minor) =
          if (airplane.condition > Airplane.CRITICAL_CONDITION) (cancellationNormalThreshold, majorDelayNormalThreshold, minorDelayNormalThreshold)
          else (cancellationCriticalThreshold, majorDelayCriticalThreshold, minorDelayCriticalThreshold)
        cancellations += cancellation * wear
        majorDelays += (major - cancellation) * wear
        minorDelays += (minor - major) * wear
      }

      def costOfOne(setCount : Link => Unit) : Int = {
        val delayedLink = link.copy()
        delayedLink.setAssignedAirplanes(link.getAssignedAirplanes())
        delayedLink.addSoldSeats(link.soldSeats)
        setCount(delayedLink)
        Computation.computeCompensation(delayedLink)
      }

      (cancellations * costOfOne(_.cancellationCount = 1) +
        majorDelays * costOfOne(_.majorDelayCount = 1) +
        minorDelays * costOfOne(_.minorDelayCount = 1)).toInt
    }
  }

  implicit object WeekWrites extends Writes[Week] {
    def writes(week : Week) : JsValue = Json.obj(
      "loadPercentage" -> week.loadPercentage,
      "revenue" -> week.result.revenue,
      "fuelCost" -> week.result.fuelCost,
      "crewCost" -> week.result.crewCost,
      "airportFees" -> week.result.airportFees,
      "inflightCost" -> week.result.inflightCost,
      "maintenanceCost" -> week.result.maintenanceCost,
      "loungeCost" -> week.result.loungeCost,
      "delayCompensation" -> week.delayCompensation,
      "depreciation" -> week.result.depreciation,
      "leaseInterest" -> week.leaseInterest,
      "extraOvertime" -> week.extraOvertime,
      "profit" -> week.profit)
  }

  implicit object ForecastWrites extends Writes[Forecast] {
    def writes(forecast : Forecast) : JsValue = Json.obj(
      "frequency" -> forecast.link.frequency,
      "seats" -> forecast.link.capacity.total,
      "weeks" -> forecast.weeks,
      "breakEvenPercentage" -> forecast.breakEvenPercentage)
  }
}
