package com.patson.model.bank

import com.patson.model.IdObject

case class CorporateBond(
  airlineId: Int,
  principal: Long,
  annualYield: BigDecimal,
  issueCycle: Int,
  settlementCycle: Int,
  maturityCycle: Int,
  lastPaymentCycle: Int,
  underwritingFee: Long,
  autoRenew: Boolean = false,
  var id: Int = 0
) extends IdObject {
  def weeklyCoupon: Long = Math.ceil(principal * annualYield.toDouble / 52).toLong

  def effectiveInterestExpense(fromCycleExclusive: Int, throughCycle: Int): Long = {
    val firstAccrualCycle = settlementCycle + 1
    val lastAccrualCycle = Math.min(throughCycle, maturityCycle)
    if (lastAccrualCycle < firstAccrualCycle || principal <= underwritingFee) {
      0L
    } else {
      val rate = effectiveWeeklyRate
      var carryingAmount = (principal - underwritingFee).toDouble
      var totalInterest = 0.0
      var cycle = firstAccrualCycle
      while (cycle <= lastAccrualCycle) {
        val effectiveInterest = carryingAmount * rate
        if (cycle > fromCycleExclusive) {
          totalInterest += effectiveInterest
        }
        carryingAmount += effectiveInterest - weeklyCoupon
        cycle += 1
      }
      Math.round(totalInterest)
    }
  }

  /** amortized cost: proceeds plus effective interest accrued, less coupons */
  def carryingAmount(cycle: Int): Long =
    if (cycle >= maturityCycle) principal
    else {
      val elapsedWeeks = Math.max(0, cycle - settlementCycle)
      val amortized = principal - underwritingFee + effectiveInterestExpense(settlementCycle, cycle) - weeklyCoupon * elapsedWeeks
      Math.min(principal, Math.max(principal - underwritingFee, amortized))
    }

  private def effectiveWeeklyRate: Double = {
    val periods = maturityCycle - settlementCycle
    val proceeds = (principal - underwritingFee).toDouble
    val coupon = weeklyCoupon.toDouble

    def presentValue(rate: Double): Double =
      (1 to periods).map(period => coupon / Math.pow(1 + rate, period)).sum +
        principal / Math.pow(1 + rate, periods)

    var low = 0.0
    var high = 1.0
    var iteration = 0
    while (iteration < 80) {
      val mid = (low + high) / 2
      if (presentValue(mid) > proceeds) low = mid else high = mid
      iteration += 1
    }
    (low + high) / 2
  }

  def cashFlowsAt(cycle: Int, renewAtMaturity: Boolean = false): BondCashFlows = {
    val settlementDue = lastPaymentCycle < settlementCycle && cycle >= settlementCycle
    val lastPaymentAfterSettlement = if (settlementDue) settlementCycle else lastPaymentCycle
    val couponThroughCycle = Math.min(cycle, maturityCycle)
    val couponCycles =
      if (cycle > settlementCycle) Math.max(0, couponThroughCycle - lastPaymentAfterSettlement)
      else 0
    val principalDue = cycle >= maturityCycle && lastPaymentCycle < maturityCycle && !renewAtMaturity
    val nextPaymentCycle =
      if (cycle < settlementCycle) lastPaymentCycle
      else if (cycle >= maturityCycle) maturityCycle
      else cycle

    BondCashFlows(
      netProceeds = if (settlementDue) principal - underwritingFee else 0L,
      interest = weeklyCoupon * couponCycles,
      principal = if (principalDue) principal else 0L,
      nextPaymentCycle = nextPaymentCycle,
      matured = cycle >= maturityCycle
    )
  }

  def renewedAt(cycle: Int, offer: BondOffer): CorporateBond = CorporateBond(
    airlineId = airlineId,
    principal = offer.principal,
    annualYield = offer.annualYield,
    issueCycle = cycle,
    settlementCycle = cycle,
    maturityCycle = cycle + offer.term,
    lastPaymentCycle = cycle,
    underwritingFee = offer.underwritingFee,
    autoRenew = autoRenew
  )
}

case class BondCashFlows(netProceeds: Long, interest: Long, principal: Long, nextPaymentCycle: Int, matured: Boolean)

case class BondOffer(
  principal: Long,
  term: Int,
  sofr: BigDecimal,
  annualYield: BigDecimal,
  underwritingFee: Long,
  netProceeds: Long,
  weeklyCoupon: Long,
  debtToAssetRatio: BigDecimal
)

case class BondMarketSnapshot(
  cycle: Int,
  sofr: BigDecimal,
  maxIssueAmount: Long,
  outstandingDebt: Long,
  assetBase: Long,
  annualOperatingProfit: Long,
  outstandingBondCount: Int
)

object BondMarket {
  val MIN_BOND_AMOUNT = 1_000_000L
  val MAX_BOND_AMOUNT = 2_000_000_000L
  val MAX_OUTSTANDING_BONDS = 10
  val TERMS = List(2 * 52, 3 * 52, 5 * 52, 7 * 52)
  val MAX_ANNUAL_YIELD = BigDecimal(0.30)

  def maxIssueAmount(assetBase: Long, outstandingDebt: Long, annualOperatingProfit: Long): Long = {
    val debtCapacity = BigDecimal(Math.max(0L, assetBase)) * 1.5 +
      BigDecimal(Math.max(0L, annualOperatingProfit)) * 2
    val available = (debtCapacity - BigDecimal(Math.max(0L, outstandingDebt)))
      .setScale(0, BigDecimal.RoundingMode.DOWN)
    if (available < BigDecimal(MIN_BOND_AMOUNT)) 0L
    else available.min(BigDecimal(MAX_BOND_AMOUNT)).toLong
  }

  def underwritingFee(principal: Long): Long = {
    val feeRate =
      if (principal < 50_000_000L) 0.02
      else if (principal < 250_000_000L) 0.015
      else 0.01
    Math.max(10_000L, (principal * feeRate).toLong)
  }

  def estimateOffer(
    principal: Long,
    term: Int,
    snapshot: BondMarketSnapshot
  ): Either[String, BondOffer] = {
    if (!TERMS.contains(term)) {
      Left("Choose a bond term of 2, 3, 5 or 7 years")
    } else if (principal < MIN_BOND_AMOUNT) {
      Left(s"Bond issues must be at least $$${MIN_BOND_AMOUNT}")
    } else if (snapshot.outstandingBondCount >= MAX_OUTSTANDING_BONDS) {
      Left(s"Only $MAX_OUTSTANDING_BONDS outstanding or pending bond issues are allowed")
    } else if (principal > snapshot.maxIssueAmount) {
      Left(s"The market will currently underwrite up to $$${snapshot.maxIssueAmount}")
    } else {
      val assetBase = Math.max(1L, snapshot.assetBase)
      val debtAfterIssue = BigDecimal(snapshot.outstandingDebt) + BigDecimal(principal)
      val leverage = debtAfterIssue / BigDecimal(assetBase)
      val leverageSpread = (leverage - BigDecimal(0.25)).max(BigDecimal(0)) * BigDecimal(0.04)
      val sizeSpread =
        if (snapshot.assetBase < 10_000_000L) 0.04
        else if (snapshot.assetBase < 100_000_000L) 0.025
        else if (snapshot.assetBase < 500_000_000L) 0.015
        else if (snapshot.assetBase < 2_000_000_000L) 0.0075
        else 0.0025
      val amountSpread = (BigDecimal(principal) / BigDecimal(assetBase) * BigDecimal(0.025))
        .min(BigDecimal(0.08))
      val profitabilitySpread =
        if (snapshot.annualOperatingProfit <= 0) BigDecimal(0.045)
        else if (BigDecimal(snapshot.annualOperatingProfit) / BigDecimal(assetBase) < BigDecimal(0.01)) BigDecimal(0.025)
        else if (BigDecimal(snapshot.annualOperatingProfit) / BigDecimal(assetBase) < BigDecimal(0.05)) BigDecimal(0.0075)
        else BigDecimal(-0.005)
      val termSpread = BigDecimal(term.toDouble / 52 * 0.0015)
      val marketStressSpread = (snapshot.sofr - BigDecimal(0.06)).max(BigDecimal(0)) * BigDecimal(0.25)
      val creditSpread = BigDecimal(0.015) + leverageSpread.min(BigDecimal(0.12)) +
        BigDecimal(sizeSpread) + amountSpread + profitabilitySpread + termSpread + marketStressSpread
      val yieldRate = (snapshot.sofr + creditSpread)
        .max(snapshot.sofr + BigDecimal(0.015))
        .min(MAX_ANNUAL_YIELD)
        .setScale(4, BigDecimal.RoundingMode.HALF_UP)
      val fee = underwritingFee(principal)

      Right(BondOffer(
        principal = principal,
        term = term,
        sofr = snapshot.sofr,
        annualYield = yieldRate,
        underwritingFee = fee,
        netProceeds = principal - fee,
        weeklyCoupon = Math.ceil(principal * yieldRate.toDouble / 52).toLong,
        debtToAssetRatio = leverage.setScale(2, BigDecimal.RoundingMode.HALF_UP)
      ))
    }
  }
}
