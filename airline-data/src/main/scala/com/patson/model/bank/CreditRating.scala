package com.patson.model.bank

/**
 * A step on the agencies' scale.
 *
 * @param notch    0 is the best rating
 * @param minScore lowest scorecard result (0 - 100) that earns it
 * @param spread   what bond investors ask over SOFR for an unsecured issue without covenants, before term and size
 */
case class CreditRating(notch: Int, label: String, minScore: Int, spread: BigDecimal) {
  def isInvestmentGrade: Boolean = notch <= CreditRating.LOWEST_INVESTMENT_GRADE.notch
  def isWorseThan(that: CreditRating): Boolean = notch > that.notch
  def worst(that: CreditRating): CreditRating = if (that.isWorseThan(this)) that else this
}

object CreditRating {
  /** best to worst; the spread widens faster the further down the scale, as it does in the market */
  val SCALE: List[CreditRating] = List(
    ("AAA", 97, "0.0060"), ("AA+", 94, "0.0070"), ("AA", 91, "0.0080"), ("AA-", 88, "0.0090"),
    ("A+", 85, "0.0100"), ("A", 82, "0.0115"), ("A-", 79, "0.0135"),
    ("BBB+", 76, "0.0160"), ("BBB", 71, "0.0190"), ("BBB-", 66, "0.0230"),
    ("BB+", 60, "0.0290"), ("BB", 54, "0.0350"), ("BB-", 48, "0.0410"),
    ("B+", 41, "0.0480"), ("B", 33, "0.0560"), ("B-", 22, "0.0660"),
    ("CCC", 0, "0.0950")
  ).zipWithIndex.map { case ((label, minScore, spread), notch) => CreditRating(notch, label, minScore, BigDecimal(spread)) }

  private val byLabel = SCALE.map(rating => rating.label -> rating).toMap
  def apply(label: String): CreditRating = byLabel(label)
  def find(label: String): Option[CreditRating] = byLabel.get(label)

  val LOWEST_INVESTMENT_GRADE: CreditRating = CreditRating("BBB-")
  val LOWEST: CreditRating = SCALE.last

  def fromScore(score: Double): CreditRating = SCALE.find(score >= _.minScore).getOrElse(LOWEST)

  val REVIEW_INTERVAL = 4 //weeks
  /** a gap this wide moves the rating two notches in one review */
  val WIDE_GAP = 4

  /** agencies move gradually towards what the numbers say, except that a default is recognized at once */
  def review(published: CreditRating, assessment: CreditAssessment): CreditRating = {
    val gap = assessment.rating.notch - published.notch
    if (assessment.inDefault) LOWEST
    else SCALE(published.notch + Integer.signum(gap) * (if (Math.abs(gap) >= WIDE_GAP) 2 else Math.min(1, Math.abs(gap))))
  }

  def outlook(published: CreditRating, indicated: CreditRating): String =
    if (published.isWorseThan(indicated)) "Positive"
    else if (indicated.isWorseThan(published)) "Negative"
    else "Stable"
}

/**
 * What lenders look at. Income figures are annualized from the latest half year; debt includes lease liabilities, which
 * is why earnings are taken before rent (EBITDAR).
 */
case class CreditProfile(
  cycle: Int,
  cash: Long,
  /** owned aircraft, bases, lounges and airport assets: what a bank can lend against */
  collateral: Long,
  leasedAssets: Long,
  loans: Long,
  /** without junior bonds */
  bonds: Long,
  leases: Long,
  annualRevenue: Long,
  annualOperatingProfit: Long,
  annualEbitdar: Long,
  /** run rate on the debt outstanding today, including interest on leases and half of junior coupons */
  annualInterest: Long,
  trackRecordWeeks: Int,
  inDefault: Boolean = false,
  juniorBonds: Long = 0L
) {
  /** half of junior bonds is treated as equity */
  def debt: Long = loans + bonds + leases + JuniorDebt.countedAsDebt(juniorBonds)
  def assetBase: Long = Math.max(0L, cash) + collateral + leasedAssets

  /** debt / EBITDAR. None when there are no earnings to carry the debt */
  def leverage: Option[Double] =
    if (debt <= 0) Some(0.0)
    else if (annualEbitdar <= 0) None
    else Some(debt.toDouble / annualEbitdar)

  /** EBITDAR / interest. None when there is no interest to cover */
  def interestCover: Option[Double] =
    if (annualInterest <= 0) None else Some(annualEbitdar.toDouble / annualInterest)

  def operatingMargin: Double = if (annualRevenue <= 0) 0 else annualOperatingProfit.toDouble / annualRevenue
  def liquidity: Double = if (annualRevenue <= 0) (if (cash > 0) 1 else 0) else cash.toDouble / annualRevenue

  /** the same airline after borrowing more. A refinancing replaces debt that is being repaid, so it brings in no cash */
  def withLoan(principal: Long, annualRate: BigDecimal): CreditProfile =
    copy(loans = loans + principal, cash = cash + principal, annualInterest = annualInterest + (BigDecimal(principal) * annualRate).toLong)

  def withBond(principal: Long, annualRate: BigDecimal, refinancing: Boolean, junior: Boolean = false): CreditProfile = {
    val interest = (BigDecimal(principal) * annualRate).toLong
    copy(
      bonds = if (junior) bonds else bonds + principal,
      juniorBonds = if (junior) juniorBonds + principal else juniorBonds,
      cash = if (refinancing) cash else cash + principal,
      annualInterest = annualInterest + (if (junior) JuniorDebt.countedAsDebt(interest) else interest))
  }

  def meetsLeverage(limit: BigDecimal): Boolean = leverage.exists(_ <= limit.toDouble)
}

case class RatingFactor(name: String, value: String, score: Double, weight: Int, description: String)

case class CreditAssessment(score: Double, rating: CreditRating, factors: List[RatingFactor], cap: Option[String], inDefault: Boolean)

object CreditScorecard {
  val MIN_TRACK_RECORD_WEEKS = 13
  /** agencies do not give small companies a high rating, however sound they are */
  val SIZE_CEILINGS: List[(Long, CreditRating)] = List(100_000_000L -> CreditRating("BB+"), 1_000_000_000L -> CreditRating("BBB+"))

  /** straight lines between the given points, flat beyond the ends */
  private[bank] def curve(points: (Double, Double)*)(x: Double): Double =
    if (x <= points.head._1) points.head._2
    else if (x >= points.last._1) points.last._2
    else {
      val ((x1, y1), (x2, y2)) = points.zip(points.tail).find(x <= _._2._1).get
      y1 + (y2 - y1) * (x - x1) / (x2 - x1)
    }

  private val leverageScore = curve(0.0 -> 100, 1.0 -> 88, 2.0 -> 75, 3.0 -> 60, 4.0 -> 45, 6.0 -> 20, 8.0 -> 0) _
  private val coverScore = curve(1.0 -> 0, 2.0 -> 25, 4.0 -> 55, 8.0 -> 80, 15.0 -> 100) _
  private val marginScore = curve(-0.05 -> 0, 0.0 -> 20, 0.05 -> 45, 0.10 -> 65, 0.20 -> 90, 0.30 -> 100) _
  private val liquidityScore = curve(0.0 -> 0, 0.05 -> 25, 0.10 -> 45, 0.20 -> 70, 0.40 -> 100) _
  /** on the logarithm of revenue: 10M, 100M, 1B and 10B */
  private val scaleScore = curve(7.0 -> 0, 8.0 -> 35, 9.0 -> 70, 10.0 -> 100) _

  private def ratio(value: Double): String = if (value >= 100) "over 100x" else f"$value%.1fx"
  private def percent(value: Double): String = f"${value * 100}%.1f%%"

  def assess(profile: CreditProfile): CreditAssessment = {
    //without earnings, leverage only gets some credit if the airline could repay everything from its cash
    val factors = List(
      RatingFactor("Leverage", profile.leverage.map(ratio).getOrElse("No earnings"), profile.leverage.map(leverageScore).getOrElse(if (profile.cash >= profile.debt) 50.0 else 0.0), 30,
        "Debt including leases, divided by yearly earnings before interest, tax, depreciation and rent (EBITDAR). Only half of junior bonds counts. Lower is better."),
      RatingFactor("Profitability", percent(profile.operatingMargin), marginScore(profile.operatingMargin), 20,
        "Operating profit as a share of revenue, leaving out the one-off cost of opening routes."),
      RatingFactor("Size", Money.short(profile.annualRevenue) + " revenue", scaleScore(Math.log10(Math.max(1.0, profile.annualRevenue.toDouble))), 20,
        "Yearly revenue. Larger airlines cope better with a bad route or a bad year."),
      RatingFactor("Interest cover", profile.interestCover.map(ratio).getOrElse("No interest"), profile.interestCover.map(coverScore).getOrElse(100.0), 15,
        "How many times yearly EBITDAR pays the interest on today's debt."),
      RatingFactor("Liquidity", percent(profile.liquidity), liquidityScore(profile.liquidity), 15,
        "Cash as a share of yearly revenue.")
    )
    val score = factors.map(factor => factor.score * factor.weight).sum / factors.map(_.weight).sum

    //some things rule out a good rating whatever the averages say; the lowest ceiling comes first
    val ceilings = List(
      Option.when(profile.inDefault)(CreditRating.LOWEST -> "a loan is in default"),
      Option.when(profile.cash < 0)(CreditRating.LOWEST -> "it is out of cash"),
      Option.when(profile.annualEbitdar <= 0)(CreditRating("B") -> "it does not earn enough to cover its running costs"),
      Option.when(profile.trackRecordWeeks < MIN_TRACK_RECORD_WEEKS)(
        CreditRating("B+") -> s"it has less than $MIN_TRACK_RECORD_WEEKS weeks of results to show"),
      SIZE_CEILINGS.find(profile.annualRevenue < _._1).map { case (revenue, rating) =>
        rating -> s"its yearly revenue is below ${Money.short(revenue)}" }
    ).flatten
    val earned = CreditRating.fromScore(score)
    val cap = ceilings.headOption.filter(_._1.isWorseThan(earned))

    CreditAssessment(score, cap.map(_._1).getOrElse(earned), factors,
      cap.map { case (rating, reason) => s"Capped at ${rating.label} because $reason" }, profile.inDefault)
  }
}

object Money {
  def short(amount: Long): String = {
    val size = Math.abs(amount)
    val sign = if (amount < 0) "-" else ""
    if (size >= 1_000_000_000L) f"$sign$$${size / 1e9}%.1fB"
    else if (size >= 1_000_000L) f"$sign$$${size / 1e6}%.1fM"
    else f"$sign$$$size%,d"
  }
}
