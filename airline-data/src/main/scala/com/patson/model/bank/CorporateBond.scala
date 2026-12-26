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
  var id: Int = 0,
  covenants: BondCovenants = BondCovenants(),
  /** the airline may call the bond at a small premium from here on. None: only by paying investors for the interest they lose */
  firstCallCycle: Option[Int] = None,
  /** ranks behind all other debt, see JuniorDebt */
  junior: Boolean = false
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

  def isCallable(cycle: Int): Boolean = firstCallCycle.exists(cycle >= _)

  /** what redeeming early costs on top of the principal */
  def redemptionPremium(cycle: Int, sofr: BigDecimal): Long =
    if (cycle >= maturityCycle) 0L
    else if (isCallable(cycle)) callPremium(cycle)
    else makeWholePremium(cycle, sofr)

  /** what it takes to pay off investors now. Nothing if they have not handed over the money yet: the issue is then just cancelled */
  def earlyRepayment(cycle: Int, sofr: BigDecimal): Long =
    if (lastPaymentCycle < settlementCycle) 0L
    else principal + redemptionPremium(cycle, sofr)

  /** half a year's coupon at the first call date, falling in a straight line to nothing at maturity */
  private def callPremium(cycle: Int): Long = firstCallCycle.filter(_ < maturityCycle).fold(0L) { firstCall =>
    (BigDecimal(principal) * annualYield / 2 * Math.max(0, maturityCycle - cycle) / (maturityCycle - firstCall)).toLong
  }

  /** today's value of everything investors would have received up to the first call date, or else maturity */
  private def makeWholePremium(cycle: Int, sofr: BigDecimal): Long = {
    val end = firstCallCycle.getOrElse(maturityCycle)
    val weeks = end - Math.max(cycle, settlementCycle)
    val rate = (sofr + CallTerms.MAKE_WHOLE_MARGIN).toDouble / 52
    val discount = Math.pow(1 + rate, -weeks)
    val coupons = if (rate == 0) weeklyCoupon.toDouble * weeks else weeklyCoupon * (1 - discount) / rate
    Math.max(0L, (coupons + (principal + callPremium(end)) * discount - principal).toLong)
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
    autoRenew = autoRenew,
    covenants = offer.covenants,
    firstCallCycle = offer.firstCallAfter.map(cycle + _),
    junior = offer.junior
  )
}

object CallTerms {
  /** a make-whole payment discounts lost interest at SOFR plus this */
  val MAKE_WHOLE_MARGIN = BigDecimal("0.005")

  /** weeks before a callable bond can be called: two fifths of its term, so 2 years of a 5-year bond */
  def callProtection(term: Int): Int = term * 2 / 5

  /** what investors ask for the right to call. A weak airline is the likeliest to refinance once it recovers, so it pays more */
  def extraYield(creditSpread: BigDecimal): BigDecimal = DebtPricing.round(BigDecimal("0.001") + creditSpread * BigDecimal("0.08"))
}

/**
 * Junior (hybrid) bonds rank behind every other lender. In return for the higher yield, half of them is treated as
 * equity, in the rating as well as in every leverage limit, and lenders do not object to them during a covenant breach.
 */
object JuniorDebt {
  val DEBT_SHARE = BigDecimal("0.5")
  val MAX_SHARE_OF_ASSETS = BigDecimal("0.15")
  val TERMS = List(5 * 52, 7 * 52)

  def countedAsDebt(amount: Long): Long = (BigDecimal(amount) * DEBT_SHARE).toLong
  def extraYield(creditSpread: BigDecimal): BigDecimal = DebtPricing.round(BigDecimal("0.005") + creditSpread * BigDecimal("0.5"))

  def headroom(profile: CreditProfile): Long =
    Math.max(0L, (BigDecimal(profile.assetBase) * MAX_SHARE_OF_ASSETS).toLong - profile.juniorBonds)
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
  covenants: BondCovenants,
  covenantDiscount: BigDecimal,
  /** weeks after settlement. None if the bond is not callable */
  firstCallAfter: Option[Int],
  callExtraYield: BigDecimal,
  junior: Boolean,
  juniorExtraYield: BigDecimal,
  /** what the numbers would say after the issue, before the agencies react */
  ratingAfterIssue: CreditRating,
  leverageAfterIssue: Option[Double]
)

case class BondMarketSnapshot(
  cycle: Int,
  sofr: BigDecimal,
  standing: CreditStanding,
  /** replacing a maturing bond: allowed under every covenant, and lenders are more lenient about the amount */
  refinancing: Boolean = false,
  /** the market for junior bonds, which has its own limits */
  junior: Boolean = false,
  /** extra yield that investors want from every borrower while the economy is weak */
  economyStress: BigDecimal = BigDecimal(0)
) {
  val outstandingBondCount: Int = standing.bonds.size
  val restrictions: List[String] =
    if (refinancing) Nil
    else Option.when(outstandingBondCount >= BondMarket.MAX_OUTSTANDING_BONDS)(
      s"Only ${BondMarket.MAX_OUTSTANDING_BONDS} outstanding or pending bond issues are allowed").toList ++
      standing.bondRestrictions(BondMarket.MIN_BOND_AMOUNT, junior)
  val restriction: Option[String] = restrictions.headOption
  val maxIssueAmount: Long = if (restriction.isDefined) 0L else BondMarket.maxIssueAmount(standing, refinancing, junior)

  /** everything that keeps the market closed, for the player. Empty while bonds can be issued */
  def closedReasons: List[String] =
    if (maxIssueAmount > 0) Nil else restrictions ++ DebtPricing.shortageReasons(standing, refinancing, junior)
}

/** What a rating means for the price and the amount of new debt */
object DebtPricing {
  /** banks lend against the fleet and rank first, so they ask less than bondholders */
  val LOAN_SPREAD_FACTOR = BigDecimal("0.85")
  val LOAN_TERM_PREMIUM_PER_YEAR = BigDecimal("0.0025")
  val REFINANCING_ADVANCE_RATE = BigDecimal("1.5")
  /** cash as a share of yearly revenue below which it is worth telling the player: about 5 weeks */
  private val LOW_LIQUIDITY = 0.10

  /** share of its assets an airline can finance with debt, before counting its profits */
  def advanceRate(rating: CreditRating): BigDecimal =
    if (rating.notch <= CreditRating("A-").notch) BigDecimal("1.00")
    else if (rating.isInvestmentGrade) BigDecimal("0.95")
    else if (rating.notch <= CreditRating("BB-").notch) BigDecimal("0.85")
    else if (rating.notch <= CreditRating("B-").notch) BigDecimal("0.75")
    else BigDecimal("0.50")

  /** total debt the market will tolerate, less what is already owed */
  def debtCapacity(standing: CreditStanding, refinancing: Boolean): Long =
    debtRoom(standing, refinancing).max(0).min(BigDecimal(Long.MaxValue)).toLong

  /** the same, but negative when the airline already owes more than the market tolerates */
  def debtRoom(standing: CreditStanding, refinancing: Boolean = false): BigDecimal = {
    val rate = if (refinancing) REFINANCING_ADVANCE_RATE else advanceRate(standing.rating)
    BigDecimal(standing.profile.assetBase) * rate + profitCredit(standing.profile) - BigDecimal(standing.profile.debt)
  }

  /** profits let an airline borrow beyond its assets; losses add nothing */
  def profitCredit(profile: CreditProfile): BigDecimal = BigDecimal(Math.max(0L, profile.annualOperatingProfit)) * 2

  /** why the numbers leave no room for the smallest bond. Empty if they do */
  def shortageReasons(standing: CreditStanding, refinancing: Boolean, junior: Boolean): List[String] = {
    val profile = standing.profile
    val room = debtRoom(standing, refinancing)
    val needed = if (junior) JuniorDebt.countedAsDebt(BondMarket.MIN_BOND_AMOUNT) else BondMarket.MIN_BOND_AMOUNT
    if (room >= needed) Nil
    else List(
      Some(
        if (room < 0) s"You owe ${Money.short(profile.debt)}, which is ${Money.short(-room.toLong)} more than investors accept for an airline like yours"
        else s"You have room for only ${Money.short(room.toLong)} more debt, too little for the smallest bond of ${Money.short(BondMarket.MIN_BOND_AMOUNT)}"),
      Option.when(profile.leases > 0)(s"${Money.short(profile.leases)} of that debt is aircraft leases, which count like any other debt"),
      if (profile.annualOperatingProfit < 0)
        Some(s"You are losing money (${Money.short(-profile.annualOperatingProfit)} a year before interest), so there are no profits to borrow against")
      else Option.when(profile.annualOperatingProfit == 0)("You have no profits yet to borrow against"),
      if (profile.cash < 0) Some("You are out of cash, which also pulls your rating down to CCC")
      else Option.when(profile.liquidity < LOW_LIQUIDITY)(
        s"Your cash is low (${Money.short(profile.cash)}). Cash counts as an asset to borrow against and supports your rating"),
      Option.when(!refinancing && advanceRate(standing.rating) < advanceRate(CreditRating.LOWEST_INVESTMENT_GRADE))(
        s"At a rating of ${standing.rating.label}, investors only accept debt of up to ${(advanceRate(standing.rating) * 100).toInt}% of your assets")
    ).flatten
  }

  def round(rate: BigDecimal): BigDecimal = rate.setScale(4, BigDecimal.RoundingMode.HALF_UP)
}

object BondMarket {
  val MIN_BOND_AMOUNT = 1_000_000L
  val MAX_BOND_AMOUNT = 2_000_000_000L
  val MAX_OUTSTANDING_BONDS = 10
  val TERMS = List(2 * 52, 3 * 52, 5 * 52, 7 * 52)
  val MAX_ANNUAL_YIELD = BigDecimal(0.30)

  def maxIssueAmount(standing: CreditStanding, refinancing: Boolean, junior: Boolean = false): Long = {
    val capacity = DebtPricing.debtCapacity(standing, refinancing)
    val room = if (refinancing) capacity else standing.debtHeadroom.fold(capacity)(Math.min(capacity, _))
    val allowed =
      if (!junior) room
      else {
        val juniorRoom = BigDecimal(room) / JuniorDebt.DEBT_SHARE
        (if (refinancing) juniorRoom else juniorRoom.min(BigDecimal(JuniorDebt.headroom(standing.profile)))).min(BigDecimal(MAX_BOND_AMOUNT)).toLong
      }
    if (allowed < MIN_BOND_AMOUNT) 0L else Math.min(allowed, MAX_BOND_AMOUNT)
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
    snapshot: BondMarketSnapshot,
    covenantChoice: BondCovenantChoice = BondCovenantChoice(),
    callable: Boolean = false
  ): Either[String, BondOffer] = {
    if (!TERMS.contains(term)) {
      Left("Choose a bond term of 2, 3, 5 or 7 years")
    } else if (snapshot.junior && !JuniorDebt.TERMS.contains(term)) {
      Left("Junior bonds must run for 5 or 7 years")
    } else if (snapshot.restriction.isDefined) {
      Left(snapshot.restriction.get)
    } else if (snapshot.maxIssueAmount == 0) {
      Left("The market is not buying more of your bonds right now")
    } else if (principal < MIN_BOND_AMOUNT) {
      Left(f"Bond issues must be at least $$$MIN_BOND_AMOUNT%,d")
    } else if (principal > snapshot.maxIssueAmount) {
      Left(f"The market will currently underwrite up to $$${snapshot.maxIssueAmount}%,d")
    } else Right(price(principal, term, snapshot, covenantChoice, callable))
  }

  /** yields by term at today's prices, also for an issue that the market would currently turn down */
  def yieldCurve(principal: Long, snapshot: BondMarketSnapshot, covenantChoice: BondCovenantChoice, callable: Boolean): List[(Int, BigDecimal)] =
    (if (snapshot.junior) JuniorDebt.TERMS else TERMS).map(term => term -> price(principal, term, snapshot, covenantChoice, callable).annualYield)

  private def price(principal: Long, term: Int, snapshot: BondMarketSnapshot, covenantChoice: BondCovenantChoice, callable: Boolean): BondOffer = {
    val standing = snapshot.standing
    val junior = snapshot.junior
    val choice = if (junior) BondCovenantChoice() else covenantChoice //junior investors get a higher yield instead of promises
    val afterIssue = standing.profile.withBond(principal, snapshot.sofr + standing.rating.spread, snapshot.refinancing, junior)
    val ratingAfterIssue = CreditScorecard.assess(afterIssue).rating
    val creditSpread = standing.pricingRating(afterIssue).spread
    val covenantDiscount = DebtPricing.round(creditSpread * List(
      Option.when(choice.debtLimit)(Covenants.DEBT_LIMIT_DISCOUNT),
      Option.when(choice.payoutLimit)(Covenants.PAYOUT_LIMIT_DISCOUNT),
      Option.when(choice.noNewLoans)(Covenants.NO_NEW_LOANS_DISCOUNT)
    ).flatten.sum)
    val juniorExtraYield = if (junior) JuniorDebt.extraYield(creditSpread) else BigDecimal(0)
    val callExtraYield = if (callable) CallTerms.extraYield(creditSpread + juniorExtraYield) else BigDecimal(0)
    //investors need a concession to absorb an issue that is large for the airline
    val sizeConcession = (BigDecimal(principal) / BigDecimal(Math.max(1L, standing.profile.assetBase)) * BigDecimal("0.01")).min(BigDecimal("0.03"))
    val termSpread = BigDecimal(term) / 52 * BigDecimal("0.0015")
    val marketStressSpread = (snapshot.sofr - BigDecimal("0.06")).max(BigDecimal(0)) * BigDecimal("0.25") + snapshot.economyStress
    val yieldRate = DebtPricing.round((snapshot.sofr + creditSpread - covenantDiscount + juniorExtraYield + callExtraYield + sizeConcession + termSpread + marketStressSpread)
      .min(MAX_ANNUAL_YIELD))
    val fee = underwritingFee(principal)

    BondOffer(
      principal = principal,
      term = term,
      sofr = snapshot.sofr,
      annualYield = yieldRate,
      underwritingFee = fee,
      netProceeds = principal - fee,
      weeklyCoupon = Math.ceil(principal * yieldRate.toDouble / 52).toLong,
      covenants = BondCovenants(
        debtLimit = Option.when(choice.debtLimit)(Covenants.debtLimit(afterIssue)),
        payoutLimit = Option.when(choice.payoutLimit)(Covenants.PAYOUT_LEVERAGE_LIMIT),
        noNewLoans = choice.noNewLoans),
      covenantDiscount = covenantDiscount,
      firstCallAfter = Option.when(callable)(CallTerms.callProtection(term)),
      callExtraYield = callExtraYield,
      junior = junior,
      juniorExtraYield = juniorExtraYield,
      ratingAfterIssue = ratingAfterIssue,
      leverageAfterIssue = afterIssue.leverage
    )
  }
}
