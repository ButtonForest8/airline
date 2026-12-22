package com.patson.model

object PassengerType extends Enumeration {
    val BUSINESS, TOURIST, OLYMPICS = Value
}

case class PassengerGroup(fromAirport : Airport, preference : FlightPreference, passengerType : PassengerType.Value) {
  override lazy val hashCode : Int = scala.runtime.ScalaRunTime._hashCode(this) //used as a map key millions of times per cycle
}

