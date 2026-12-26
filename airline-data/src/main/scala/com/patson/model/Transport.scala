package com.patson.model

abstract class Transport extends IdObject{
  var id : Int
  val from, to : Airport
  val airline: Airline
  val distance : Int
  var capacity: LinkClassValues
  val duration : Int
  var frequency : Int
  val frequencyByClass : LinkClass => Int
  val transportType : TransportType.Value
  val price: LinkClassValues
  val flightType : FlightType.Value
  var availableSeats : LinkClassValues = capacity.copy()
  var minorDelayCount : Int
  var majorDelayCount : Int
  var cancellationCount : Int

  @volatile var soldSeats : LinkClassValues = LinkClassValues.getInstance()
  @volatile var cancelledSeats :  LinkClassValues = LinkClassValues.getInstance()
  //by level of the link class, 0 if not computed yet. A plain array as every passenger group looks this up for every link. Threads could compute the same price twice, which is harmless
  private[this] val standardPriceByLevel = new Array[Int](LinkClass.values.map(_.level).max + 1)


  def computedQuality() : Int
  def getTotalCapacity : Int = {
    capacity.total
  }

  def getTotalAvailableSeats : Int = {
    availableSeats.total
  }

  def getTotalSoldSeats : Int = {
    soldSeats.total
  }


  def addSoldSeats(soldSeats : LinkClassValues) = {
    this.soldSeats = this.soldSeats + soldSeats;
    this.availableSeats = this.availableSeats - soldSeats;
  }

  def addSoldSeatsByClass(linkClass : LinkClass, soldSeats : Int) = {
    val soldSeatsClassValues = LinkClassValues.getInstanceByMap(Map(linkClass -> soldSeats))
    addSoldSeats(soldSeatsClassValues)
  }

  def addCancelledSeats(cancelledSeats : LinkClassValues) = {
    this.cancelledSeats = this.cancelledSeats + cancelledSeats;
    this.availableSeats = this.availableSeats - cancelledSeats;
  }

  def standardPrice(linkClass : LinkClass) : Int = {
    var price = standardPriceByLevel(linkClass.level)
    if (price == 0) {
      price = Pricing.computeStandardPrice(distance, flightType, linkClass)
      standardPriceByLevel(linkClass.level) = price
    }
    price
  }

  import FlightType._
  /**
    * Find the class with seats available, at or below the requested link class
    *
    * Returns null if there is none. Not an Option as this is called for every link by every passenger group
    */
  def availableClassAtOrBelow(targetLinkClass : LinkClass) : LinkClass = {
    val seats = availableSeats
    if (seats(targetLinkClass) > 0) {
      return targetLinkClass
    }
    if (targetLinkClass.level > ECONOMY.level) {
      val classDiff = flightType match {
        case SHORT_HAUL_DOMESTIC | SHORT_HAUL_INTERCONTINENTAL | SHORT_HAUL_INTERNATIONAL => targetLinkClass.level - 1//accept all classes
        case _ => 1
      }
      val lowestAcceptableLevel = targetLinkClass.level - classDiff
      var level = targetLinkClass.level - 1

      while (level >= lowestAcceptableLevel) {
        val lowerClass = LinkClass.fromLevel(level)
        if (seats(lowerClass) > 0) {
          return lowerClass
        }
        level -= 1
      }
    }
    null
  }
}

object TransportType extends Enumeration {
  type TransportType = Value
  val FLIGHT, GENERIC_TRANSIT, HIGH_SPEED_RAIL = Value
}


