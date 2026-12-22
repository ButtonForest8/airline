package com.patson.model

import com.patson.{AirplaneSimulation, LinkSimulation}
import com.patson.model.airplane.{Airplane, AirplaneMaintenanceUtil, LinkAssignments, Model}
import org.scalatest.{BeforeAndAfterAll, Matchers, WordSpec}

/**
  * Guards the balance between airplane sizes, by running the actual link cost computation on every model.
  * All at the standard price, economy only, before interest, overhead and tax.
  */
class AirplaneSizeEconomicsSpec extends WordSpec with Matchers with BeforeAndAfterAll {
  override def beforeAll() : Unit = AirplaneMaintenanceUtil.setTestFactor(Some(1))
  override def afterAll() : Unit = AirplaneMaintenanceUtil.setTestFactor(None)

  case class Outcome(model : Model, distance : Int, margin : Double, roi : Double, profit : Int)

  private val subsonicModels = Model.models.filter(_.airplaneType != Model.Type.SUPERSONIC)
  //lower and upper seat count
  private val sizeBands = List((0, 20), (21, 45), (46, 70), (71, 110), (111, 160), (161, 200), (201, 250), (251, 350), (351, 450), (451, 900))

  private def median(values : Seq[Double]) = values.sorted.apply(values.size / 2)

  private def airport(id : Int, size : Int) = {
    val airport = Airport.fromId(id).copy(size = size, baseIncome = Country.HIGH_INCOME_THRESHOLD, basePopulation = 1)
    airport.initAirlineBases(List.empty)
    airport
  }

  private def airportSize(model : Model) = if (model.capacity <= 70) 3 else if (model.capacity <= 110) 4 else if (model.capacity <= 250) 5 else 6

  /** one airplane flying the route as often as it can */
  def fly(model : Model, distance : Int, loadFactor : Double) : Option[Outcome] = {
    val frequency = Computation.calculateMaxFrequency(model, distance)
    if (frequency == 0) {
      None
    } else {
      val airline = Airline.fromId(1)
      airline.setMaintenanceQuality(Airline.MAX_MAINTENANCE_QUALITY)
      val flightType = if (distance <= 700) FlightType.SHORT_HAUL_DOMESTIC else if (distance < 5000) FlightType.MEDIUM_HAUL_INTERNATIONAL else FlightType.LONG_HAUL_INTERCONTINENTAL
      val capacity = model.capacity * frequency
      val price = Pricing.computeStandardPriceForAllClass(distance, flightType)
      val link = Link(airport(1, airportSize(model)), airport(2, airportSize(model)), airline, price, distance, LinkClassValues.getInstance(capacity, 0, 0),
        rawQuality = 60, Computation.calculateDuration(model, distance), frequency, flightType)
      val airplane = Airplane(model, airline, constructedCycle = 0, purchasedCycle = 0, Airplane.MAX_CONDITION, depreciationRate = 0, value = model.price)
      airplane.setTestUtilizationRate(1)
      link.setTestingAssignedAirplanes(Map(AirplaneSimulation.decayAirplanesByAirline(Map(airplane -> LinkAssignments(Map())), airline).head -> frequency))
      link.addSoldSeats(LinkClassValues.getInstance((capacity * loadFactor).toInt, 0, 0))
      val result = LinkSimulation.computeFlightLinkConsumptionDetail(link, 0)
      Some(Outcome(model, distance, result.profit.toDouble / result.revenue, result.profit.toDouble * 52 / model.price, result.profit))
    }
  }

  /** the kind of routes an airplane of this size is meant for */
  private def naturalDistances(model : Model) : List[Int] = {
    val distances = model.capacity match {
      case c if c <= 20 => List(200, 300, 500)
      case c if c <= 60 => List(300, 500, 800)
      case c if c <= 110 => List(500, 1000, 1800)
      case c if c <= 200 => List(800, 1500, 3000)
      case c if c <= 250 => List(1000, 2500, 5000)
      case _ => List(3000, 6000, 9000)
    }
    distances.filter(_ <= model.range) match {
      case Nil => List(model.range)
      case inRange => inRange
    }
  }

  private def medianByBand(loadFactor : Double)(value : Outcome => Double) : List[((Int, Int), Double)] = sizeBands.map { case (min, max) =>
    val outcomes = subsonicModels.filter(model => model.capacity >= min && model.capacity <= max).flatMap(model => naturalDistances(model).flatMap(fly(model, _, loadFactor)))
    ((min, max), median(outcomes.map(value)))
  }

  private def modelsBetween(min : Int, max : Int) = subsonicModels.filter(model => model.capacity >= min && model.capacity <= max)

  "margins on suitable routes".must {
    "be healthy but not excessive at a typical 85% load factor" in {
      medianByBand(0.85)(_.margin).foreach { case (band, margin) =>
        println(f"85%% LF $band margin $margin%.3f")
        withClue(s"$band: ") {
          margin should be >= 0.06
          margin should be <= (if (band._2 <= 20) 0.35 else 0.20)
        }
      }
    }
    "be good, but not those of a software company, with every seat sold" in {
      medianByBand(1)(_.margin).filter(_._1._1 > 45).foreach { case (band, margin) =>
        println(f"100%% LF $band margin $margin%.3f")
        withClue(s"$band: ") {
          margin should (be >= 0.15 and be <= 0.26)
        }
      }
    }
    "be slightly negative to break even at 70% load factor" in {
      medianByBand(0.7)(_.margin).filter(_._1._1 > 45).foreach { case (band, margin) =>
        println(f"70%% LF $band margin $margin%.3f")
        withClue(s"$band: ") {
          margin should (be >= -0.10 and be <= 0.06)
        }
      }
    }
    "be negative for everything above commuter size at half load" in {
      medianByBand(0.5)(_.margin).filter(_._1._1 > 45).foreach { case (band, margin) => withClue(s"$band: ") { margin should be < 0.0 } }
    }
  }

  "return on the airplane price".must {
    "be similar for all sizes from regional jets to big narrow bodies on the same route" in {
      List(1500, 2500).foreach { distance =>
        val rois = List((46, 70), (71, 110), (111, 160), (161, 200), (201, 250)).map { case (min, max) =>
          median(modelsBetween(min, max).flatMap(fly(_, distance, 0.85)).map(_.roi))
        }
        println(s"$distance km ROI ${rois.map(roi => f"$roi%.3f")}")
        rois.max should be <= rois.min * 1.7
      }
    }
    "stay positive for wide bodies on long routes" in {
      medianByBand(0.85)(_.roi).filter(_._1._1 > 250).foreach { case (band, roi) => withClue(s"$band: ") { roi should be > 0.015 } }
    }
  }

  "bigger airplanes".must {
    "make more money per airplane on a busy medium haul route" in {
      val profits = List("Bombardier CRJ200", "Bombardier CRJ900", "Airbus A320", "Airbus A321neo").map(name => fly(Model.modelByName(name), 2000, 0.85).get.profit)
      profits shouldBe profits.sorted
    }
    "remain a poor choice on very short routes" in {
      List("Boeing 787-9 Dreamliner", "Airbus A330-300", "Boeing 747-400", "Airbus A380-800").foreach { name =>
        fly(Model.modelByName(name), 600, 0.85).get.margin should be < 0.0
      }
    }
  }

  "fuel burn scaling".must {
    "leave supersonic airplanes alone" in {
      val concorde = Model.modelByName("Concorde")
      Model.scaleFuelBurn(concorde) shouldBe concorde
    }
    "never make a bigger airplane burn less in total than a smaller one with the same listed burn per seat" in {
      def scaled(capacity : Int) = Model.scaleFuelBurn(Model.modelByName("Airbus A320").copy(capacity = capacity, fuelBurn = capacity * 4)).fuelBurn
      (10 to 900 by 10).map(scaled).sliding(2).foreach { case Seq(smaller, bigger) => bigger should be > smaller }
    }
  }
}
