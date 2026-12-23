package com.patson.model.bank

/**
 * Promises made to a bank. They are maintenance covenants: tested every quarter whatever the airline does, so they can
 * be breached. Limits are fixed when the loan is signed.
 */
case class LoanCovenants(maxLeverage: Option[BigDecimal] = None, minCash: Option[Long] = None) {
  def isEmpty: Boolean = maxLeverage.isEmpty && minCash.isEmpty

  def breaches(profile: CreditProfile): List[String] = List(
    maxLeverage.filterNot(profile.meetsLeverage).map(limit =>
      s"leverage is ${profile.leverage.map(value => f"$value%.1fx").getOrElse("not measurable without earnings")} against a limit of ${limit}x"),
    minCash.filter(profile.cash < _).map(minimum =>
      s"cash is ${Money.short(profile.cash)} against a minimum of ${Money.short(minimum)}")
  ).flatten
}

/**
 * Promises made to bondholders. They are incurrence covenants: they only matter when the airline wants to do something,
 * so they restrict but can never be breached by a bad quarter.
 */
case class BondCovenants(debtLimit: Option[BigDecimal] = None, payoutLimit: Option[BigDecimal] = None, noNewLoans: Boolean = false) {
  def isEmpty: Boolean = debtLimit.isEmpty && payoutLimit.isEmpty && !noNewLoans
}

case class LoanCovenantChoice(leverage: Boolean = false, cash: Boolean = false)
case class BondCovenantChoice(debtLimit: Boolean = false, payoutLimit: Boolean = false, noNewLoans: Boolean = false)

object BondCovenantChoice {
  def of(covenants: BondCovenants): BondCovenantChoice =
    BondCovenantChoice(covenants.debtLimit.isDefined, covenants.payoutLimit.isDefined, covenants.noNewLoans)
}

object Covenants {
  /** share of the credit spread each promise saves. A strong airline has little spread to save, a weak one a lot */
  val LEVERAGE_DISCOUNT = BigDecimal("0.15")
  val CASH_DISCOUNT = BigDecimal("0.10")
  val DEBT_LIMIT_DISCOUNT = BigDecimal("0.12")
  val PAYOUT_LIMIT_DISCOUNT = BigDecimal("0.08")
  val NO_NEW_LOANS_DISCOUNT = BigDecimal("0.10")

  val PAYOUT_LEVERAGE_LIMIT = BigDecimal("2.5")

  val TEST_INTERVAL = 13 //weeks, counted from the day the loan is signed
  val WARNING_WEEKS = 4
  /** share of the outstanding loan, charged for every failed test */
  val WAIVER_FEE_RATE = BigDecimal("0.005")
  val STEP_UP_PER_FAILED_TEST = BigDecimal("0.01")
  val FAILED_TESTS_TO_DEFAULT = 3
  /** a bank in default only takes its money back if the airline keeps this much revenue in cash */
  val WEEKS_OF_REVENUE_LEFT_AFTER_CALL = 2

  private def clamp(value: BigDecimal, low: BigDecimal, high: BigDecimal) =
    value.max(low).min(high).setScale(1, BigDecimal.RoundingMode.HALF_UP)

  /** 35% headroom over the leverage after borrowing. Not on offer to an airline that would be close to a breach on day one */
  def leverageLimit(afterBorrowing: CreditProfile): Either[String, BigDecimal] = afterBorrowing.leverage match {
    case None => Left("Needs positive earnings to test against")
    case Some(leverage) if leverage > 6 => Left("Leverage would be too high to promise a limit")
    case Some(leverage) => Right(clamp(BigDecimal(leverage) * 1.35, 3, 8))
  }

  /** a tenth of yearly revenue, or 15% of the loan if that is more */
  def minimumCash(afterBorrowing: CreditProfile, principal: Long): Either[String, Long] = {
    val exact = Math.max(afterBorrowing.annualRevenue / 10, principal * 15 / 100)
    val minimum = Math.max(10_000L, exact / 10_000L * 10_000L)
    if (afterBorrowing.cash < minimum + minimum / 4) Left(s"Needs at least ${Money.short(minimum + minimum / 4)} in cash after borrowing")
    else Right(minimum)
  }

  def debtLimit(afterBorrowing: CreditProfile): BigDecimal =
    clamp(BigDecimal(afterBorrowing.leverage.getOrElse(0.0)) * 1.2, 3, 6)

  def stepUp(failedTests: Int): BigDecimal =
    STEP_UP_PER_FAILED_TEST * Math.min(failedTests, FAILED_TESTS_TO_DEFAULT)

  def isTestDue(creationCycle: Int, cycle: Int): Boolean = cycle > creationCycle && (cycle - creationCycle) % TEST_INTERVAL == 0
  def weeksToNextTest(creationCycle: Int, cycle: Int): Int = TEST_INTERVAL - Math.floorMod(cycle - creationCycle, TEST_INTERVAL)
}

/** Everything lenders know about an airline at one moment: its numbers, its published rating and its existing promises */
case class CreditStanding(
  profile: CreditProfile,
  published: Option[CreditRating],
  loans: List[com.patson.model.Loan],
  bonds: List[CorporateBond],
  hasArrears: Boolean = false,
  inProtection: Boolean = false
) {
  lazy val assessment: CreditAssessment = CreditScorecard.assess(profile)
  /** until the agencies have published a rating, lenders go by the numbers */
  lazy val rating: CreditRating = published.getOrElse(assessment.rating)

  /** the debt and payout limits fall away while the airline is investment grade; the ban on bank loans does not */
  def limitsSuspended: Boolean = published.exists(_.isInvestmentGrade)

  /** the weakest of the published rating and what the numbers would say after borrowing: the market moves before the agencies */
  def pricingRating(afterBorrowing: CreditProfile): CreditRating = rating.worst(CreditScorecard.assess(afterBorrowing).rating)

  private def protection: Option[String] = Option.when(inProtection)("the airline is under bankruptcy protection")

  private def breaches: List[String] =
    protection.map(List(_)).getOrElse(List(
      Option.when(hasArrears)("payments are overdue"),
      Option.when(loans.exists(_.failedTests > 0))("a loan covenant is in breach")).flatten)

  /** new shares are welcome when money is short, but not once the creditors decide who owns the airline */
  def shareIssueRestriction: Option[String] = protection.map(reason => s"No new shares while $reason")
  def leaseRestriction: Option[String] =
    protection.orElse(Option.when(hasArrears)("payments are overdue")).map(reason => s"Lessors do not sign new leases while $reason")

  /** the most that can still be borrowed under the debt limits, and why. None if nothing limits it */
  def debtHeadroom: Option[Long] =
    if (limitsSuspended) None
    else bonds.flatMap(_.covenants.debtLimit).minOption.map { limit =>
      Math.max(0L, (limit * BigDecimal(Math.max(0L, profile.annualEbitdar)) - BigDecimal(profile.debt)).toLong)
    }

  private def debtLimitText: String =
    bonds.flatMap(_.covenants.debtLimit).minOption.map(limit => s"a bond covenant bars new debt above ${limit}x leverage").getOrElse("")

  private def debtLimitRestriction(minimum: Long): Option[String] =
    debtHeadroom.filter(_ < minimum).map(_ => s"No room for new debt: $debtLimitText")

  def bondRestriction(minimum: Long, junior: Boolean = false): Option[String] = bondRestrictions(minimum, junior).headOption

  /** every rule that stands in the way. Lenders welcome junior money during a breach, as it stands behind them and helps to repair the damage */
  def bondRestrictions(minimum: Long, junior: Boolean = false): List[String] =
    if (inProtection) protection.map(reason => s"No new debt while $reason").toList
    else if (junior)
      Option.when(JuniorDebt.headroom(profile) < minimum)(s"Junior bonds cannot exceed ${(JuniorDebt.MAX_SHARE_OF_ASSETS * 100).toInt}% of your assets").toList ++
        debtLimitRestriction(JuniorDebt.countedAsDebt(minimum))
    else breaches.map(reason => s"No new debt while $reason, except junior bonds") ++ debtLimitRestriction(minimum)

  def loanRestriction(minimum: Long): Option[String] =
    Option.when(bonds.exists(_.covenants.noNewLoans))("No new bank loans: a bond covenant rules them out until that bond is repaid")
      .orElse(bondRestriction(minimum))

  def payoutRestriction: Option[String] =
    breaches.headOption.map(reason => s"No dividends or buybacks while $reason").orElse {
      if (limitsSuspended) None
      else bonds.flatMap(_.covenants.payoutLimit).minOption.filterNot(profile.meetsLeverage)
        .map(limit => s"No dividends or buybacks: a bond covenant only allows them at ${limit}x leverage or less")
    }
}

/** A line of the rating history */
case class RatingAction(airlineId: Int, cycle: Int, rating: CreditRating, previous: Option[CreditRating], score: Double)
