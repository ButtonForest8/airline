package models

import com.patson.model.Airline

case class PendingAction(airline : Airline, category : PendingActionCategory.Value, params : Map[String, String] = Map.empty)

object PendingActionCategory extends Enumeration {
  type AlertCategory = Value
  val ALLIANCE_PENDING_APPLICATION = Value
  val PAYMENTS_OVERDUE = Value
  val BANKRUPTCY_PROTECTION = Value
}




