package com.patson.model.event

import com.patson.model._

abstract class Event(val eventType : EventType.Value, val startCycle : Int, val duration : Int, var id : Int = 0) {
  val isActive = (currentCycle : Int) => startCycle + duration > currentCycle
}

/**
  * A one-off event recorded when a high speed rail finishes construction. It has no duration (never active), it's only for history
  */
case class HighSpeedRailCompletion(override val startCycle : Int, fromAirport : Airport, toAirport : Airport, airline : Airline, var completionId : Int = 0) extends Event(EventType.HIGH_SPEED_RAIL_COMPLETION, startCycle, duration = 0, completionId)

object EventType extends Enumeration {
    type EventType = Value
    //0 was the Olympics, which the world economy has replaced. Older games may still have such events
    val HIGH_SPEED_RAIL_COMPLETION = Value(1)
}
