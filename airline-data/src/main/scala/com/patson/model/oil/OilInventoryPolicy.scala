package com.patson.model.oil
import com.patson.model.Airline

object OilInventoryPolicyOption extends Enumeration {
  type OilInventoryPolicyOption = Value
  val CONSERVATIVE, BALANCED, AGGRESSIVE, NONE = Value
}

import OilInventoryPolicyOption._

case class OilInventoryPolicy(airline : Airline, factor : Double, startCycle : Int) {
  val inventoryPrice = (marketPrice : Double) => {
    val deltaFromDefault = marketPrice - OilPrice.DEFAULT_PRICE
    BigDecimal(OilPrice.DEFAULT_PRICE + deltaFromDefault * (1 - factor)).setScale(2, BigDecimal.RoundingMode.HALF_UP).toDouble
  }
  
  val option = factor match {
    case factor if factor >= 0.6 => CONSERVATIVE
    case factor if factor >= 0.4 => BALANCED
    case factor if factor > 0 => AGGRESSIVE
    case _ => NONE
  }

  /** policies from before the protection was reduced get what their option offers now */
  def withCurrentTerms : OilInventoryPolicy = OilInventoryPolicy.byOption(option, airline, startCycle)
}


object OilInventoryPolicy {
  val MIN_CHANGE_DURATION = 50 //how many weeks before one can change the policy again
  def byOption(option : OilInventoryPolicyOption.Value, airline : Airline, startCycle : Int) = {
    val factor : Double = 
      option match {
        case CONSERVATIVE => 0.6 //fuel in storage cannot protect an airline from everything, which is what swaps are for
        case BALANCED => 0.4
        case AGGRESSIVE => 0.15
        case NONE => 0
      }
    
    OilInventoryPolicy(airline, factor, startCycle)
  }
  
  def getDefaultPolicy(airline : Airline) = {
    byOption(CONSERVATIVE, airline, 0) 
  }
  
  val description = (value : Value) => {
    value match {
        case CONSERVATIVE => "Conservative - shields from 60% of price fluctuation"
        case BALANCED => "Balanced - shields from 40% of price fluctuation"
        case AGGRESSIVE => "Aggressive - shields from 15% of price fluctuation"
        case NONE => "No Inventory - buys all required fuel at market price"
      }
  }
    
}

