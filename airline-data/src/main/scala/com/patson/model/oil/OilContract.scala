package com.patson.model.oil

import com.patson.model.Airline
import com.patson.model.IdObject

case class OilContract(airline : Airline, contractPrice : Double, volume : Int, startCycle : Int, contractDuration : Int, var id : Int = 0) extends IdObject {
  val endCycle = startCycle + contractDuration
  def contractTerminationPenalty(currentCycle : Int) = ((endCycle - currentCycle) * volume.toLong * 5) //$5 penalty per barrel left
  val contractCost : Long = volume.toLong * 3 * contractDuration 
}

object OilContract {
  val MAX_CONTRACTS_ALLOWED = 5
  val MAX_VOLUME_FACTOR = 1.2
  val MAX_DURATION = 200
  val MIN_DURATION = 10
  
  
  def getOilContract(airline : Airline, marketPrice : Double, volume : Int, currentCycle : Int, contractDuration : Int) : OilContract = {
    val contractPrice = JetFuelSwapCurve.quotePrice(marketPrice, contractDuration)
    OilContract(airline, contractPrice, volume, currentCycle, contractDuration)
  }
}
