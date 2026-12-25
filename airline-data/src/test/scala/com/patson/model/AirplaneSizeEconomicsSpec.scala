package com.patson.model

import com.patson.{AirplaneSimulation, LinkSimulation}
import com.patson.model.airplane.{Airplane, AirplaneMaintenanceUtil, LeasePricing, LinkAssignments, Model, ModelDiscount}
import org.scalatest.{BeforeAndAfterAll, Matchers, WordSpec}

/**
  * Guards the balance between airplane sizes, by running the actual link cost computation on every model.
  * All at the standard price, economy only, before overhead and tax. Financing cost is only in the leased and debt margins.
  */
class AirplaneSizeEconomicsSpec extends WordSpec with Matchers with BeforeAndAfterAll {
  override def beforeAll() : Unit = AirplaneMaintenanceUtil.setTestFactor(Some(1))
  //suites run at the same time and all use the same factor, so do not reset it: that would make the others use the fleet in the real database

  case class Outcome(model : Model, distance : Int, margin : Double, roi : Double, profit : Int, revenue : Int, depreciation : Int) {
    private val sofr = 0.04
    private val borrowingRate = 0.08
    private val lessorPrice = Math.round(model.price * (1 - ModelDiscount.MAX_VOLUME_DISCOUNT))

    /** average over the lease; the first years are worse, as the interest is front-loaded */
    val leasedMargin : Double =
      (profit + depreciation - LeasePricing.weeklyRent(lessorPrice, LeasePricing.TERMS.max, sofr)).toDouble / revenue
    /** a single one bought entirely with borrowed money, in the first year */
    val debtMargin : Double = (profit - model.price * borrowingRate / 52) / revenue
  }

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
  def fly(model : Model, distance : Int, loadFactor : Double) : Option[Outcome] =
    fly(model, distance, loadFactor, if (distance <= 700) FlightType.SHORT_HAUL_DOMESTIC else if (distance < 5000) FlightType.MEDIUM_HAUL_INTERNATIONAL else FlightType.LONG_HAUL_INTERCONTINENTAL)

  def fly(model : Model, distance : Int, loadFactor : Double, flightType : FlightType.Value) : Option[Outcome] = {
    val frequency = Computation.calculateMaxFrequency(model, distance)
    if (frequency == 0) {
      None
    } else {
      val airline = Airline.fromId(1)
      airline.setMaintenanceQuality(Airline.MAX_MAINTENANCE_QUALITY)
      val capacity = model.capacity * frequency
      val price = Pricing.computeStandardPriceForAllClass(distance, flightType)
      val link = Link(airport(1, airportSize(model)), airport(2, airportSize(model)), airline, price, distance, LinkClassValues.getInstance(capacity, 0, 0),
        rawQuality = 60, Computation.calculateDuration(model, distance), frequency, flightType)
      val airplane = Airplane(model, airline, constructedCycle = 0, purchasedCycle = 0, Airplane.MAX_CONDITION, depreciationRate = 0, value = model.price)
      airplane.setTestUtilizationRate(1)
      link.setTestingAssignedAirplanes(Map(AirplaneSimulation.decayAirplanesByAirline(Map(airplane -> LinkAssignments(Map())), airline).head -> frequency))
      link.addSoldSeats(LinkClassValues.getInstance((capacity * loadFactor).toInt, 0, 0))
      val result = LinkSimulation.computeFlightLinkConsumptionDetail(link, 0)
      Some(Outcome(model, distance, result.profit.toDouble / result.revenue, result.profit.toDouble * 52 / model.price, result.profit, result.revenue, result.depreciation))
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
          margin should (be >= 0.15 and be <= 0.28)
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

  "airplanes that are not paid for in cash".must {
    val financing = List[(String, Outcome => Double)](("leased", _.leasedMargin), ("debt", _.debtMargin))
    def check(loadFactor : Double, min : Double, max : Double) = financing.foreach { case (name, margin) =>
      medianByBand(loadFactor)(margin).filter(_._1._1 > 45).foreach { case (band, value) =>
        println(f"$name ${loadFactor * 100}%.0f%% LF $band margin $value%.3f")
        withClue(s"$name $band: ") { value should (be >= min and be <= max) }
      }
    }
    "make good money with every seat sold" in check(1, 0.10, 0.21)
    "make a modest profit at 92% load factor" in check(0.92, 0.04, 0.17)
    "roughly break even or better at 85% load factor" in check(0.85, -0.03, 0.12)
    "lose money at 70% load factor" in check(0.7, -0.20, -0.02)
    "not lose money on a full long haul flight, for any leasable wide body" in {
      Model.models.filter(model => LeasePricing.isLeasable(model) && model.capacity > 250).foreach { model =>
        withClue(s"$model: ") { fly(model, 8759, 1).get.leasedMargin should be > 0.08 }
      }
    }
  }

  "margins by distance".must {
    //the median of many models evens out the jumps from rounding down to whole flights per week. International fares throughout, as domestic ones are cheaper
    def medianLeasedMargin(min : Int, max : Int, distance : Int) =
      median(modelsBetween(min, max).filter(_.range >= distance).flatMap(fly(_, distance, 1, FlightType.SHORT_HAUL_INTERNATIONAL)).map(_.leasedMargin))

    "not dip between short and medium haul" in {
      List((46, 110), (111, 160), (161, 200)).foreach { case (min, max) =>
        val margins = List(350, 500, 700, 850, 1000, 1350, 1700, 2000).map(distance => (distance, medianLeasedMargin(min, max, distance)))
        println(s"$min-$max seats leased margin by distance ${margins.map { case (distance, margin) => f"$distance: $margin%.3f" }.mkString(", ")}")
        margins.tail.foldLeft(margins.head._2) { case (best, (distance, margin)) =>
          withClue(s"$min-$max seats at $distance km: ") { margin should be >= best - 0.04 }
          Math.max(best, margin)
        }
      }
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
        val outcome = fly(Model.modelByName(name), 600, 0.85).get
        println(f"$name 600 km margin ${outcome.margin}%.3f leased ${outcome.leasedMargin}%.3f")
        outcome.leasedMargin should be < 0.0
      }
    }
  }

  "price scaling".must {
    "leave supersonic and small airplanes alone" in {
      val base = Model.modelByName("Airbus A320")
      Model.scalePrice(base.copy(capacity = 45)).price shouldBe base.price
      val concorde = Model.modelByName("Concorde")
      Model.scalePrice(concorde) shouldBe concorde
    }
    "never make a bigger airplane cheaper than a smaller one with the same listed price per seat" in {
      def scaled(capacity : Int) = Model.scalePrice(Model.modelByName("Airbus A320").copy(capacity = capacity, price = capacity * 500000)).price
      (10 to 900 by 10).map(scaled).sliding(2).foreach { case Seq(smaller, bigger) => bigger should be > smaller }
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
