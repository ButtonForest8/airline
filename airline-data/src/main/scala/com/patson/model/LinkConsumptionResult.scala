package com.patson.model

/**
 * @param profit        after depreciation, but before lease interest, which is booked at company level
 * @param leaseInterest this link's share of the interest on leased airplanes; None for weeks simulated before it was recorded
 */
case class LinkConsumptionDetails(link : Transport, fuelCost : Int, crewCost : Int, airportFees: Int, inflightCost : Int, delayCompensation: Int, maintenanceCost : Int, depreciation : Int, loungeCost : Int, revenue : Int, profit : Int, satisfaction : Double, cycle : Int, var id : Int = 0, leaseInterest : Option[Int] = None) extends IdObject
