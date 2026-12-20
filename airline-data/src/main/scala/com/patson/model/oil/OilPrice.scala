package com.patson.model.oil

case class OilPrice(price : Double, cycle : Int)

object OilPrice {
  val DEFAULT_PRICE: Double = 85
  val MIN_PRICE: Double = 25
  val MAX_PRICE: Double = 280
}