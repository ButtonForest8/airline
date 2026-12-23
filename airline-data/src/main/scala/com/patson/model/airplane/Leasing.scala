package com.patson.model.airplane

/**
 * An operating lease on one aircraft, accounted for by the lessee under IFRS 16:
 * at commencement (delivery) a lease liability equal to the present value of the rent is recognized together with
 * a right-of-use (ROU) asset. The liability accrues interest and is paid down by the weekly rent, while the ROU asset
 * is depreciated straight-line over the term.
 *
 * @param commencementCycle delivery cycle; nothing is on the balance sheet or payable before it
 * @param discountRate      annual incremental borrowing rate, fixed when the lease is signed
 * @param liability         present value of the remaining rent
 * @param rouAsset          carrying amount of the right-of-use asset
 * @param deposit           refundable security deposit, paid at signing
 */
case class AircraftLease(
  termWeeks: Int,
  commencementCycle: Int,
  weeklyRent: Long,
  discountRate: Double,
  liability: Long,
  rouAsset: Long,
  paymentsMade: Int = 0,
  deposit: Long = 0,
  autoRenew: Boolean = false
) {
  def remainingPayments: Int = Math.max(0, termWeeks - paymentsMade)
  def isExpired: Boolean = remainingPayments == 0
  def isCommenced(cycle: Int): Boolean = commencementCycle <= cycle
  /** the cycle in which the last rent is due */
  def lastPaymentCycle: Int = commencementCycle + termWeeks - 1
  private def weeklyDiscountRate: Double = discountRate / LeasePricing.WEEKS_PER_YEAR

  /** straight-line depreciation of the ROU asset for the coming week */
  def weeklyDepreciation: Long =
    if (isExpired) 0L else Math.round(rouAsset.toDouble / remainingPayments)

  def weeklyInterest: Long =
    if (isExpired) 0L else Math.round(liability * weeklyDiscountRate)

  /** Books one week: returns the lease after the payment */
  def payWeek: AircraftLease = {
    if (isExpired) this
    else {
      val isLast = remainingPayments == 1
      copy(
        liability = if (isLast) 0L else Math.max(0L, liability - (weeklyRent - weeklyInterest)),
        rouAsset = rouAsset - weeklyDepreciation,
        paymentsMade = paymentsMade + 1
      )
    }
  }

  /** interest and principal parts of the coming payment; they add up to the rent except for rounding in the last week */
  def nextPayment: (Long, Long) =
    if (isExpired) (0L, 0L) else (weeklyInterest, liability - payWeek.liability)

  /** the part of the liability that is settled within the next year */
  def currentLiability: Long = {
    var projected = this
    var week = 0
    while (week < LeasePricing.WEEKS_PER_YEAR && !projected.isExpired) {
      projected = projected.payWeek
      week += 1
    }
    liability - projected.liability
  }

  def terminationFee: Long =
    Math.max(weeklyRent * LeasePricing.MIN_TERMINATION_FEE_WEEKS,
      Math.round(weeklyRent * remainingPayments * LeasePricing.TERMINATION_FEE_RATIO))
}

object LeasePricing {
  val WEEKS_PER_YEAR = 52

  /** the types that lessors actually trade in volume */
  val LEASABLE_MODELS: Set[String] = Set(
    "Airbus A319", "Airbus A319neo", "Airbus A320", "Airbus A320neo", "Airbus A321", "Airbus A321neo", "Airbus A321neoLR",
    "Airbus A330-300", "Airbus A330-900neo", "Airbus A350-900", "Airbus A350-1000",
    "Boeing 737-700", "Boeing 737-800", "Boeing 737-900ER", "Boeing 737 MAX 8", "Boeing 737 MAX 9",
    "Boeing 787-8 Dreamliner", "Boeing 787-9 Dreamliner", "Boeing 777-300ER"
  )

  /** term in weeks -> premium over the base lease rate; short leases carry the lessor's re-marketing risk */
  val TERM_PREMIUMS: List[(Int, Double)] = List(
    2 * WEEKS_PER_YEAR -> 0.0225,
    5 * WEEKS_PER_YEAR -> 0.0075,
    8 * WEEKS_PER_YEAR -> 0.0
  )
  val TERMS: List[Int] = TERM_PREMIUMS.map(_._1)

  /** lessor's margin and depreciation on top of SOFR */
  val LESSOR_SPREAD = 0.05
  /** about three months of rent */
  val DEPOSIT_WEEKS = 13
  val TERMINATION_FEE_RATIO = 0.35
  val MIN_TERMINATION_FEE_WEEKS = 4
  /** on renewal the rent follows the aircraft's current value, but not below this share of list price */
  val MIN_RENEWAL_VALUE_RATIO = 0.6
  /** lessors will only take on so much exposure to one airline */
  val BASE_EXPOSURE_LIMIT = 1000000000L
  val EXPOSURE_ASSET_MULTIPLE = 3

  def isLeasable(model: Model): Boolean = LEASABLE_MODELS.contains(model.name)

  /** annual rent as a share of what the lessor pays for the aircraft */
  def annualRentRate(termWeeks: Int, sofr: Double): Double =
    sofr + LESSOR_SPREAD + TERM_PREMIUMS.toMap.getOrElse(termWeeks, 0.0)

  def weeklyRent(listPrice: Long, termWeeks: Int, sofr: Double): Long =
    Math.round(listPrice * annualRentRate(termWeeks, sofr) / WEEKS_PER_YEAR)

  def presentValue(weeklyRent: Long, termWeeks: Int, discountRate: Double): Long = {
    val rate = discountRate / WEEKS_PER_YEAR
    if (rate == 0) weeklyRent * termWeeks
    else Math.round(weeklyRent * (1 - Math.pow(1 + rate, -termWeeks)) / rate)
  }

  def sign(listPrice: Long, termWeeks: Int, sofr: Double, discountRate: Double, commencementCycle: Int, autoRenew: Boolean): AircraftLease = {
    val rent = weeklyRent(listPrice, termWeeks, sofr)
    val value = presentValue(rent, termWeeks, discountRate)
    AircraftLease(termWeeks, commencementCycle, rent, discountRate, liability = value, rouAsset = value,
      deposit = rent * DEPOSIT_WEEKS, autoRenew = autoRenew)
  }

  /** a new term on the same airframe; the deposit already held carries over */
  def renew(lease: AircraftLease, listPrice: Long, currentValue: Long, sofr: Double, discountRate: Double, commencementCycle: Int): AircraftLease = {
    val pricedValue = Math.round(listPrice * Math.min(1.0, Math.max(MIN_RENEWAL_VALUE_RATIO, currentValue.toDouble / listPrice)))
    sign(pricedValue, lease.termWeeks, sofr, discountRate, commencementCycle, lease.autoRenew).copy(deposit = lease.deposit)
  }
}
