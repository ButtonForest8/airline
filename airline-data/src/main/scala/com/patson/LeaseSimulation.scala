package com.patson

import com.patson.data.{BankSource, EquityValuationSource}
import com.patson.model.Bank
import com.patson.model.airplane.{AircraftLease, Airplane, DiscountReason, DiscountType, LeasePricing, Model, ModelDiscount}
import com.patson.util.AirplaneModelDiscountCache

object LeaseSimulation {
  /** SOFR prices the rent, the airline's borrowing rate discounts it */
  case class LeaseMarket(sofr: Double) {
    val discountRate: Double = sofr + Bank.LOAN_BASE_SPREAD.toDouble
  }

  def loadMarket(cycle: Int): LeaseMarket =
    LeaseMarket(BankSource.loadLoanInterestRateByCycle(cycle).map(_.annualRate)
      .getOrElse(EquityValuationSource.DEFAULT_SIMULATED_SOFR).toDouble)

  /**
   * What a lessor pays for the aircraft type, which the rent is based on: lessors order in bulk and get the full volume
   * discount. Discounts an airline has earned for itself (favorite model, preferred supplier) only benefit buyers.
   */
  def lessorModel(model: Model): Model = {
    val bulkDiscount = ModelDiscount(model.id, ModelDiscount.MAX_VOLUME_DISCOUNT, DiscountType.PRICE, DiscountReason.VOLUME, None)
    model.applyDiscount(bulkDiscount :: AirplaneModelDiscountCache.getModelDiscount(model.id))
  }

  case class LeaseWeek(
    interest: Long = 0,
    principal: Long = 0,
    depreciation: Long = 0,
    depositRefund: Long = 0,
    updated: List[(Int, AircraftLease)] = List.empty,
    returned: List[Int] = List.empty
  )

  /**
   * Books one week of rent for an airline. A lease that reaches the end of its term is either renewed, if the airline
   * asked for it and the lessor agrees, or the aircraft goes back and the deposit is refunded.
   */
  def book(leases: List[(Int, AircraftLease)], airplanesById: Map[Int, Airplane], cycle: Int, market: LeaseMarket, balance: Long): LeaseWeek = {
    leases.filter(_._2.isCommenced(cycle)).foldLeft(LeaseWeek()) { case (week, (airplaneId, lease)) =>
      val (interest, principal) = lease.nextPayment
      val paid = lease.payWeek
      val booked = week.copy(
        interest = week.interest + interest,
        principal = week.principal + principal,
        depreciation = week.depreciation + lease.weeklyDepreciation)

      if (!paid.isExpired) {
        booked.copy(updated = (airplaneId, paid) :: booked.updated)
      } else {
        airplanesById.get(airplaneId) match {
          case Some(airplane) if lease.autoRenew && airplane.condition >= Airplane.BAD_CONDITION && balance >= 0 =>
            val lessorPrice = lessorModel(airplane.model).price
            val currentValue = airplane.value.toLong * lessorPrice / airplane.model.price
            val renewed = LeasePricing.renew(paid, lessorPrice, currentValue, market.sofr, market.discountRate, cycle + 1)
            booked.copy(updated = (airplaneId, renewed) :: booked.updated)
          case _ =>
            booked.copy(depositRefund = booked.depositRefund + lease.deposit, returned = airplaneId :: booked.returned)
        }
      }
    }
  }
}
