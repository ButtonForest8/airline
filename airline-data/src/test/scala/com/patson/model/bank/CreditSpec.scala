package com.patson.model.bank

import com.patson.model._
import org.scalatest.{Matchers, WordSpecLike}

class CreditSpec extends WordSpecLike with Matchers {
  private val flagCarrier = CreditProfile(cycle = 100, cash = 1_500_000_000L, collateral = 8_000_000_000L, leasedAssets = 1_000_000_000L,
    loans = 500_000_000L, bonds = 1_500_000_000L, leases = 1_000_000_000L, annualRevenue = 6_000_000_000L, annualOperatingProfit = 700_000_000L,
    annualEbitdar = 1_300_000_000L, annualInterest = 180_000_000L, trackRecordWeeks = 28)
  private val startUp = CreditProfile(cycle = 12, cash = 56_000_000L, collateral = 42_000_000L, leasedAssets = 0,
    loans = 0, bonds = 10_000_000L, leases = 0, annualRevenue = 17_000_000L, annualOperatingProfit = -8_000_000L,
    annualEbitdar = -5_000_000L, annualInterest = 1_300_000L, trackRecordWeeks = 11)

  private def rating(profile: CreditProfile) = CreditScorecard.assess(profile).rating
  private def standing(profile: CreditProfile, published: Option[String] = None, loans: List[Loan] = Nil, bonds: List[CorporateBond] = Nil) =
    CreditStanding(profile, published.map(CreditRating(_)), loans, bonds)
  private def bond(covenants: BondCovenants) = CorporateBond(1, 100_000_000L, BigDecimal("0.08"), 0, 1, 261, 1, 0L, covenants = covenants)
  private def loan(covenants: LoanCovenants, failedTests: Int = 0) = Loan(1, 100_000_000L, BigDecimal("0.08"), 0, 0, 260, covenants = covenants, failedTests = failedTests)

  "credit ratings" should {
    "land where real airlines do" in {
      rating(flagCarrier).isInvestmentGrade shouldBe true
      rating(flagCarrier).isWorseThan(CreditRating("A")) shouldBe true
      rating(startUp).label should startWith("B")
      rating(startUp).isInvestmentGrade shouldBe false
    }

    "never improve when debt goes up or cash and profits go down" in {
      val base = CreditScorecard.assess(flagCarrier).score
      CreditScorecard.assess(flagCarrier.copy(bonds = 4_000_000_000L)).score should be < base
      CreditScorecard.assess(flagCarrier.copy(cash = 300_000_000L)).score should be < base
      CreditScorecard.assess(flagCarrier.copy(annualOperatingProfit = 100_000_000L)).score should be < base
    }

    "be held down by a short track record, losses, empty accounts and default" in {
      rating(flagCarrier.copy(trackRecordWeeks = 8)).label shouldBe "B+"
      rating(flagCarrier.copy(bonds = 0, loans = 0, leases = 0, annualInterest = 0, annualRevenue = 90_000_000L,
        annualOperatingProfit = 20_000_000L, annualEbitdar = 30_000_000L)).label shouldBe "BB+"
      rating(flagCarrier.copy(annualEbitdar = -1L)).isWorseThan(CreditRating("B+")) shouldBe true
      rating(flagCarrier.copy(cash = -1L)) shouldBe CreditRating.LOWEST
      rating(flagCarrier.copy(inDefault = true)) shouldBe CreditRating.LOWEST
    }

    "look past the cost of opening routes and count owned and leased aircraft alike" in {
      val income = AirlineIncome(1, links = LinksIncome(1, revenue = 1000, expense = 700, depreciation = -100),
        transactions = TransactionsIncome(1, createLink = -5000),
        others = OthersIncome(1, expense = 90, loanInterest = -40, depreciation = -20, leaseDepreciation = 30))
      income.operatingProfit shouldBe -4750L
      income.recurringOperatingProfit shouldBe 250L
      income.ebitdar shouldBe 400L
    }

    "move gradually, except on default" in {
      val strong = CreditScorecard.assess(flagCarrier)
      CreditRating.review(CreditRating("CCC"), strong).label shouldBe "B"
      CreditRating.review(CreditRating.SCALE(strong.rating.notch + 1), strong) shouldBe strong.rating
      CreditRating.review(strong.rating, strong) shouldBe strong.rating
      CreditRating.review(strong.rating, CreditScorecard.assess(flagCarrier.copy(inDefault = true))) shouldBe CreditRating.LOWEST
      CreditRating.outlook(CreditRating("BB"), CreditRating("BBB")) shouldBe "Positive"
    }

    "have spreads that widen step by step" in {
      CreditRating.SCALE.zip(CreditRating.SCALE.tail).foreach { case (better, worse) =>
        worse.spread should be > better.spread
        worse.minScore should be < better.minScore
      }
    }
  }

  "covenants" should {
    "make debt cheaper, most of all for weak airlines" in {
      def saving(profile: CreditProfile) = {
        val market = BondMarketSnapshot(100, BigDecimal("0.045"), standing(profile))
        val plain = BondMarket.estimateOffer(5_000_000L, 260, market).toOption.get
        val promised = BondMarket.estimateOffer(5_000_000L, 260, market, BondCovenantChoice(true, true, true)).toOption.get
        plain.annualYield - promised.annualYield
      }
      saving(flagCarrier) should be > BigDecimal(0)
      saving(startUp) should be > saving(flagCarrier) * 2

      val plain = Bank.quoteLoan(standing(flagCarrier), 100_000_000L, LoanCovenantChoice(), BigDecimal("0.045"), 100)
      val promised = Bank.quoteLoan(standing(flagCarrier), 100_000_000L, LoanCovenantChoice(true, true), BigDecimal("0.045"), 100)
      promised.options.head.annualRate should be < plain.options.head.annualRate
      plain.options.head.covenants.isEmpty shouldBe true
    }

    "leave room on the day a loan is signed" in {
      val quote = Bank.quoteLoan(standing(flagCarrier), 100_000_000L, LoanCovenantChoice(true, true), BigDecimal("0.045"), 100)
      quote.options.head.covenants.breaches(flagCarrier.withLoan(100_000_000L, BigDecimal("0.08"))) shouldBe empty
    }

    "not offer a leverage test to an airline without earnings" in {
      Covenants.leverageLimit(startUp).isLeft shouldBe true
      Bank.quoteLoan(standing(startUp), 1_000_000L, LoanCovenantChoice(leverage = true), BigDecimal("0.045"), 100).options.head.covenants.isEmpty shouldBe true
    }

    "report which loan promise is broken" in {
      val promises = LoanCovenants(Some(BigDecimal(2)), Some(2_000_000_000L))
      promises.breaches(flagCarrier) should have size 2
      promises.copy(minCash = Some(1_000_000_000L)).breaches(flagCarrier) should have size 1
      promises.breaches(startUp).head should include("without earnings")
    }

    "raise the rate step by step after failed tests" in {
      val sound = loan(LoanCovenants())
      sound.weeklyStepUp(10) shouldBe 0L
      val first = sound.copy(failedTests = 1).weeklyStepUp(10)
      first shouldBe (sound.remainingPrincipal(9) * 0.01 / 52).toLong
      sound.copy(failedTests = 5).weeklyStepUp(10) shouldBe sound.copy(failedTests = 3).weeklyStepUp(10)
      Covenants.isTestDue(0, 0) shouldBe false
      Covenants.isTestDue(5, 18) shouldBe true
      Covenants.weeksToNextTest(5, 14) shouldBe 4
    }

    "restrict new debt and payouts until investment grade" in {
      val promises = List(bond(BondCovenants(debtLimit = Some(BigDecimal("2.4")), payoutLimit = Some(BigDecimal(2)))))
      val weak = standing(flagCarrier, Some("BB"), bonds = promises)
      weak.debtHeadroom shouldBe Some(120_000_000L) //2.4 x 1.3B less 3B
      weak.bondRestriction(1_000_000L) shouldBe None
      BondMarket.maxIssueAmount(weak, refinancing = false) shouldBe 120_000_000L
      BondMarket.maxIssueAmount(weak, refinancing = true) should be > 120_000_000L
      weak.payoutRestriction shouldBe defined
      standing(flagCarrier, Some("BBB-"), bonds = promises).payoutRestriction shouldBe None
      standing(flagCarrier, Some("BBB-"), bonds = promises).debtHeadroom shouldBe None
    }

    "keep bank loans out for as long as bondholders were promised" in {
      val promised = standing(flagCarrier, Some("A"), bonds = List(bond(BondCovenants(noNewLoans = true))))
      Bank.getMaxLoan(promised, 100).rejectionOption shouldBe defined
      promised.bondRestriction(1_000_000L) shouldBe None
    }

    "count half of junior bonds and cap them at a share of the assets" in {
      val issued = flagCarrier.withBond(1_000_000_000L, BigDecimal("0.08"), refinancing = false, junior = true)
      issued.debt shouldBe flagCarrier.debt + 500_000_000L
      issued.annualInterest shouldBe flagCarrier.annualInterest + 40_000_000L
      BondMarket.maxIssueAmount(standing(flagCarrier), refinancing = false, junior = true) shouldBe 1_575_000_000L
      standing(flagCarrier.copy(juniorBonds = 2_000_000_000L)).bondRestriction(1_000_000L, junior = true) shouldBe defined
      val limited = standing(flagCarrier, Some("BB"), bonds = List(bond(BondCovenants(debtLimit = Some(BigDecimal("2.4"))))))
      BondMarket.maxIssueAmount(limited, refinancing = false, junior = true) shouldBe 240_000_000L
    }

    "let junior bonds through while a loan is in breach" in {
      val breached = standing(flagCarrier, Some("B"), loans = List(loan(LoanCovenants(Some(BigDecimal(1))), failedTests = 1)))
      breached.bondRestriction(1_000_000L) shouldBe defined
      BondMarketSnapshot(100, BigDecimal("0.045"), breached, junior = true).maxIssueAmount should be > 0L
    }

    "stop new debt and payouts while a loan is in breach" in {
      val breached = standing(flagCarrier, Some("A"), loans = List(loan(LoanCovenants(Some(BigDecimal(1))), failedTests = 1)))
      breached.payoutRestriction shouldBe defined
      BondMarketSnapshot(100, BigDecimal("0.045"), breached).maxIssueAmount shouldBe 0L
      BondMarketSnapshot(100, BigDecimal("0.045"), breached, refinancing = true).maxIssueAmount should be > 0L
    }
  }
}
