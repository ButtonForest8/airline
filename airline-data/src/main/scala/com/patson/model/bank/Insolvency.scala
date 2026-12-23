package com.patson.model.bank

import com.patson.model.Loan

/** What an airline can owe after missing a payment, in the order in which money goes out */
object ArrearsKind extends Enumeration {
  /** rent on an aircraft the airline still has. Comes first, as lessors are the quickest to act */
  val LEASE = Value("LEASE")
  val LOAN = Value("LOAN")
  val BOND = Value("BOND")
  /** what a lessor is still owed after taking an aircraft back */
  val LEASE_CLAIM = Value("LEASE_CLAIM")
  /** unpaid running costs, frozen when the airline files for protection */
  val SUPPLIER = Value("SUPPLIER")
  val JUNIOR_BOND = Value("JUNIOR_BOND")

  def isLease(kind: Value): Boolean = kind == LEASE || kind == LEASE_CLAIM
}

/**
 * An overdue amount.
 *
 * @param reference id of the airplane, loan or bond it stems from, which may be gone by now
 */
case class Arrears(kind: ArrearsKind.Value, reference: Int, label: String, amount: Long, sinceCycle: Int) {
  def weeksOverdue(cycle: Int): Int = Math.max(0, cycle - sinceCycle)
}

/** A payment to a lender or lessor that falls due this week */
case class DuePayment(kind: ArrearsKind.Value, reference: Int, label: String, amount: Long)

/** @param paid by kind, on this week's payments and older ones together */
case class Settlement(arrears: List[Arrears], paid: Map[ArrearsKind.Value, Long]) {
  def totalPaid: Long = paid.values.sum
}

/** Bankruptcy protection the airline has asked for, or was put under by its creditors */
case class Protection(airlineId: Int, filedCycle: Int, involuntary: Boolean, emergedCycle: Option[Int] = None) {
  def isActive: Boolean = emergedCycle.isEmpty
  def deadline: Int = filedCycle + Insolvency.PROTECTION_WEEKS
  def earliestPlanCycle: Int = filedCycle + Insolvency.WEEKS_BEFORE_PLAN
}

object Insolvency {
  /** a lessor takes its aircraft back after this many weeks without full rent, about the 60 days of the Cape Town Convention */
  val WEEKS_TO_REPOSSESSION = 8
  /** other creditors go to court after a quarter */
  val WEEKS_TO_PETITION = 13
  /** lenders are patient for a month before they speak of a default */
  val WEEKS_TO_DEFAULT = 4
  val LATE_INTEREST_RATE = BigDecimal("0.10")

  /** fuel, airports and staff are paid from an overdraft for a while; past it, they go to court as well */
  val SUPPLIER_CREDIT_WEEKS = 4
  val MIN_SUPPLIER_CREDIT = 5_000_000L

  val PROTECTION_WEEKS = 52
  /** creditors need time to organize before they can vote */
  val WEEKS_BEFORE_PLAN = 4
  /** courts do not protect the same airline over and over */
  val WEEKS_BETWEEN_FILINGS = 104

  def supplierCredit(annualRevenue: Long): Long =
    Math.max(MIN_SUPPLIER_CREDIT, annualRevenue / 52 * SUPPLIER_CREDIT_WEEKS)

  def withLateInterest(arrears: List[Arrears]): List[Arrears] = arrears.map { entry =>
    entry.copy(amount = entry.amount + (BigDecimal(entry.amount) * LATE_INTEREST_RATE / 52).toLong)
  }

  /**
   * Pays what falls due and what is overdue as far as the money reaches, by rank and then oldest first. Nothing is paid
   * from an overdraft. Whoever catches up on the old part is only behind since this week.
   *
   * @param available cash after the running costs of the week
   */
  def settle(existing: List[Arrears], due: List[DuePayment], available: Long, cycle: Int): Settlement = {
    val older = existing.map(entry => (entry.kind, entry.reference) -> entry).toMap
    val dueKeys = due.map(payment => (payment.kind, payment.reference)).toSet
    val owed = due.map { payment =>
      older.get((payment.kind, payment.reference)) match {
        case Some(entry) => entry.copy(amount = entry.amount + payment.amount)
        case None => Arrears(payment.kind, payment.reference, payment.label, payment.amount, cycle)
      }
    } ++ existing.filterNot(entry => dueKeys.contains((entry.kind, entry.reference)))

    var left = Math.max(0L, available)
    val settled = owed.filter(_.amount > 0).sortBy(entry => (entry.kind.id, entry.sinceCycle, entry.reference)).map { entry =>
      val paid = Math.min(left, entry.amount)
      left -= paid
      val coversOlderPart = older.get((entry.kind, entry.reference)).forall(paid >= _.amount)
      (entry.copy(amount = entry.amount - paid, sinceCycle = if (coversOlderPart) cycle else entry.sinceCycle), paid)
    }
    Settlement(
      arrears = settled.map(_._1).filter(_.amount > 0),
      paid = settled.groupBy(_._1.kind).map { case (kind, entries) => kind -> entries.map(_._2).sum })
  }

  /** hands out money in order of rank: nobody gets anything before those ahead are paid in full */
  def waterfall(amount: Long, claims: List[Long]): List[Long] = {
    var left = Math.max(0L, amount)
    claims.map { claim =>
      val paid = Math.min(left, Math.max(0L, claim))
      left -= paid
      paid
    }
  }

  def filingRestriction(previous: Option[Protection], owesAnything: Boolean, cycle: Int): Option[String] = previous match {
    case Some(protection) if protection.isActive => Some("The airline is already under bankruptcy protection")
    case Some(protection) if cycle < protection.emergedCycle.get + WEEKS_BETWEEN_FILINGS =>
      Some(s"The court will not protect the airline again for another ${protection.emergedCycle.get + WEEKS_BETWEEN_FILINGS - cycle} weeks")
    case _ => Option.when(!owesAnything)("The airline has no debts to be protected from")
  }
}

/** What creditors are owed under protection, by rank. Senior: bonds, former lessors and suppliers */
case class CreditorClaims(bank: Long, senior: Long, junior: Long) {
  def byRank: List[Long] = List(bank, senior, junior)
  def total: Long = byRank.sum
}

object Liquidation {
  /** share of their normal price that airplanes and airport assets fetch in a forced sale */
  val FORCED_SALE_RATIO = BigDecimal("0.75")
  val BASE_RATIO = BigDecimal("0.20")

  def proceeds(cash: Long, airplanes: Long, airportAssets: Long, bases: Long): Long =
    Math.max(0L, cash) + ((BigDecimal(airplanes) + airportAssets) * FORCED_SALE_RATIO + BigDecimal(bases) * BASE_RATIO).toLong
}

/**
 * @param debtPercent  share of all claims that is turned into new debt; the rest is written off
 * @param sharePercent share of the airline that creditors get
 */
case class RestructuringPlan(debtPercent: Int, sharePercent: Int, termWeeks: Int)

/** What the plan is judged against */
case class RestructuringCase(
  claims: CreditorClaims,
  cash: Long,
  /** what selling everything would bring */
  liquidationProceeds: Long,
  /** claims that only arise when the remaining aircraft go back to their lessors */
  extraLiquidationClaims: Long,
  /** recent weekly cash from flying, after rent and before debt service */
  weeklyCashFlow: Long,
  sofr: BigDecimal,
  overdueRent: Long,
  weeksToFirstVote: Int
)

case class CreditorVote(name: String, claim: Long, inLiquidation: Long, newDebt: Long, shares: Long) {
  def recovery: Long = newDebt + shares
  def accepts: Boolean = recovery >= Math.min(claim, (BigDecimal(inLiquidation) * RestructuringPlan.PREMIUM_OVER_LIQUIDATION).toLong)
}

case class PlanOutcome(
  votes: List[CreditorVote],
  equityValue: Long,
  weeklyPayments: Long,
  /** cash half a year from now if flying stays as it is */
  projectedCash: Long,
  minimumSharePercent: Int,
  bankRate: BigDecimal,
  bondYield: BigDecimal,
  juniorYield: BigDecimal,
  objections: List[String]
) {
  def isAccepted: Boolean = objections.isEmpty
  def newDebt: Long = votes.map(_.newDebt).sum
}

object RestructuringPlan {
  val TERMS: List[Int] = List(3 * 52, 5 * 52, 7 * 52)
  val PREMIUM_OVER_LIQUIDATION = BigDecimal("1.1")
  val MAX_SHARE_PERCENT = 95
  val RUNWAY_WEEKS = 26
  /** what a buyer would pay for an airline that keeps flying: this many years of its cash flow */
  val VALUE_IN_YEARS_OF_CASH_FLOW = 6
  private val NEW_DEBT_RATING = CreditRating("B-")

  /** creditors want a share of the airline at least as large as the share of their money they give up */
  def minimumSharePercent(debtPercent: Int): Int = Math.min(MAX_SHARE_PERCENT, 100 - debtPercent)

  def newLoan(airlineId: Int, principal: Long, rate: BigDecimal, term: Int, cycle: Int): Loan =
    Loan(airlineId, principal, rate, creationCycle = cycle, lastPaymentCycle = cycle, term = term)

  /** no underwriting fee, and callable from the start so that a recovered airline can get rid of it */
  def newBond(airlineId: Int, principal: Long, annualYield: BigDecimal, term: Int, cycle: Int, junior: Boolean): CorporateBond =
    CorporateBond(airlineId, principal, annualYield, issueCycle = cycle, settlementCycle = cycle, maturityCycle = cycle + term,
      lastPaymentCycle = cycle, underwritingFee = 0, firstCallCycle = Some(cycle), junior = junior)

  def evaluate(plan: RestructuringPlan, situation: RestructuringCase): PlanOutcome = {
    val claims = situation.claims
    val bankRate = DebtPricing.round(situation.sofr + NEW_DEBT_RATING.spread * DebtPricing.LOAN_SPREAD_FACTOR)
    val bondYield = DebtPricing.round(situation.sofr + NEW_DEBT_RATING.spread)
    val juniorYield = DebtPricing.round(bondYield + JuniorDebt.extraYield(NEW_DEBT_RATING.spread))

    val debt = Insolvency.waterfall((BigDecimal(claims.total) * plan.debtPercent / 100).toLong, claims.byRank)
    val liquidation = Insolvency.waterfall(situation.liquidationProceeds,
      List(claims.bank, claims.senior + situation.extraLiquidationClaims, claims.junior))
    //former lessors share in the second rank, so what is left for today's senior creditors is their part of it
    val seniorInLiquidation =
      if (claims.senior == 0) 0L
      else (BigDecimal(liquidation(1)) * claims.senior / (claims.senior + situation.extraLiquidationClaims)).toLong

    val goingConcern = BigDecimal(situation.liquidationProceeds)
      .max(BigDecimal(Math.max(0L, situation.cash)) + BigDecimal(situation.weeklyCashFlow) * 52 * VALUE_IN_YEARS_OF_CASH_FLOW).toLong
    val equityValue = Math.max(0L, goingConcern - debt.sum)
    val shares = Insolvency.waterfall((BigDecimal(equityValue) * plan.sharePercent / 100).toLong,
      claims.byRank.zip(debt).map { case (claim, repaid) => claim - repaid })

    val votes = List("Banks", "Bondholders, lessors and suppliers", "Junior bondholders").zipWithIndex.map { case (name, rank) =>
      CreditorVote(name, claims.byRank(rank), if (rank == 1) seniorInLiquidation else liquidation(rank), debt(rank), shares(rank))
    }.filter(_.claim > 0)

    val weeklyPayments =
      (if (debt.head > 0) newLoan(0, debt.head, bankRate, plan.termWeeks, 0).weeklyPayment else 0L) +
        newBond(0, debt(1), bondYield, plan.termWeeks, 0, junior = false).weeklyCoupon +
        newBond(0, debt(2), juniorYield, plan.termWeeks, 0, junior = true).weeklyCoupon
    val projectedCash = situation.cash + (situation.weeklyCashFlow - weeklyPayments) * RUNWAY_WEEKS
    val minimumShare = minimumSharePercent(plan.debtPercent)
    //an airline worth little more than its parts may still promise creditors a bit more than they would get for those
    val mostDebt = goingConcern.max((BigDecimal(liquidation.sum) * PREMIUM_OVER_LIQUIDATION).toLong)

    val objections = List(
      Option.when(plan.debtPercent < 0 || plan.debtPercent > 100 || plan.sharePercent < 0 || plan.sharePercent > MAX_SHARE_PERCENT ||
        !TERMS.contains(plan.termWeeks))("This is not a valid plan"),
      Option.when(situation.weeksToFirstVote > 0)(s"Creditors can vote in ${situation.weeksToFirstVote} ${if (situation.weeksToFirstVote == 1) "week" else "weeks"} at the earliest"),
      Option.when(situation.overdueRent > 0)(s"Pay the ${Money.short(situation.overdueRent)} of overdue rent first, or hand those airplanes back"),
      Option.when(plan.sharePercent < minimumShare)(s"Creditors who give up ${100 - plan.debtPercent}% of their money want at least $minimumShare% of the shares"),
      Option.when(votes.exists(!_.accepts))(s"${votes.filterNot(_.accepts).map(_.name).mkString("; ")} would not get enough more than in a liquidation"),
      Option.when(debt.sum > mostDebt)(s"The court will not approve more debt than the airline is worth, about ${Money.short(goingConcern)}"),
      Option.when(projectedCash < 0)(s"The court doubts that you can pay: cash would run out within $RUNWAY_WEEKS weeks. Cut costs, or keep less debt")
    ).flatten

    PlanOutcome(votes, equityValue, weeklyPayments, projectedCash, minimumShare, bankRate, bondYield, juniorYield, objections)
  }

  /** the plan that leaves the founder the largest stake. None if creditors would turn down everything */
  def suggest(situation: RestructuringCase): Option[RestructuringPlan] =
    (100 to 0 by -5).iterator.flatMap { debtPercent =>
      (minimumSharePercent(debtPercent) to MAX_SHARE_PERCENT by 5).iterator.map(RestructuringPlan(debtPercent, _, TERMS.last))
    }.filter(plan => evaluate(plan, situation.copy(weeksToFirstVote = 0, overdueRent = 0)).isAccepted)
      .minByOption(plan => (plan.sharePercent, -plan.debtPercent))
}
