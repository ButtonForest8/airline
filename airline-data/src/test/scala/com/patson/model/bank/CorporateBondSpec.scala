package com.patson.model.bank

import org.scalatest.{Matchers, WordSpecLike}

class CorporateBondSpec extends WordSpecLike with Matchers {
  private val healthy = CreditProfile(cycle = 100, cash = 500_000_000L, collateral = 1_500_000_000L, leasedAssets = 0,
    loans = 0, bonds = 600_000_000L, leases = 0, annualRevenue = 2_000_000_000L, annualOperatingProfit = 200_000_000L,
    annualEbitdar = 300_000_000L, annualInterest = 40_000_000L, trackRecordWeeks = 28)

  private def market(profile: CreditProfile, sofr: Double = 0.045, refinancing: Boolean = false) =
    BondMarketSnapshot(100, BigDecimal(sofr), CreditStanding(profile, None, Nil, Nil), refinancing)

  private val sofr = BigDecimal("0.045")

  "corporate bond pricing" should {
    "charge for the right to call and for ranking last" in {
      def offer(junior: Boolean = false, callable: Boolean = false, choice: BondCovenantChoice = BondCovenantChoice()) =
        BondMarket.estimateOffer(50_000_000L, 260, market(healthy).copy(junior = junior), choice, callable).toOption.get
      offer(callable = true).annualYield - offer().annualYield shouldBe offer(callable = true).callExtraYield
      offer(junior = true).annualYield should be > offer(callable = true).annualYield
      offer(junior = true).leverageAfterIssue.get should be < offer().leverageAfterIssue.get
      offer(junior = true, choice = BondCovenantChoice(true, true, true)).covenants.isEmpty shouldBe true
      BondMarket.estimateOffer(50_000_000L, 104, market(healthy).copy(junior = true)).isLeft shouldBe true
    }

    "price credit quality, requested amount, term and SOFR into yield" in {
      def yieldOf(profile: CreditProfile = healthy, amount: Long = 50_000_000L, years: Int = 5, sofr: Double = 0.045) =
        BondMarket.estimateOffer(amount, years * 52, market(profile, sofr)).toOption.get.annualYield
      val base = yieldOf()

      yieldOf(sofr = 0.06) should be > base
      yieldOf(healthy.copy(bonds = 1_500_000_000L)) should be > base
      yieldOf(healthy.copy(annualOperatingProfit = 0L)) should be > base
      yieldOf(healthy.copy(annualRevenue = 40_000_000L, annualOperatingProfit = 4_000_000L, annualEbitdar = 6_000_000L,
        bonds = 12_000_000L, annualInterest = 1_000_000L, cash = 10_000_000L, collateral = 100_000_000L)) should be > base
      yieldOf(amount = 200_000_000L) should be > base
      yieldOf(years = 7) should be > base

      val offer = BondMarket.estimateOffer(50_000_000L, 5 * 52, market(healthy)).toOption.get
      offer.netProceeds shouldBe offer.principal - offer.underwritingFee
      offer.underwritingFee should be > 0L
    }

    "reject invalid terms and issues above the underwritten amount" in {
      BondMarket.estimateOffer(1_000_000L, 4 * 52, market(healthy)).isLeft shouldBe true
      BondMarket.estimateOffer(market(healthy).maxIssueAmount + 1, 5 * 52, market(healthy)).isLeft shouldBe true
    }
  }

  "a pending bond" should {
    "settle net of fees, pay weekly coupons, and repay face value at maturity" in {
      val bond = CorporateBond(
        airlineId = 1,
        principal = 1_000_000L,
        annualYield = BigDecimal(0.10),
        issueCycle = 10,
        settlementCycle = 11,
        maturityCycle = 15,
        lastPaymentCycle = 10,
        underwritingFee = 25_000L
      )

      bond.cashFlowsAt(10).netProceeds shouldBe 0L
      val settlement = bond.cashFlowsAt(11)
      settlement.netProceeds shouldBe 975_000L
      settlement.interest shouldBe 0L
      bond.cashFlowsAt(12).interest shouldBe bond.weeklyCoupon

      val maturity = bond.copy(lastPaymentCycle = 12).cashFlowsAt(15)
      maturity.interest shouldBe bond.weeklyCoupon * 3
      maturity.principal shouldBe bond.principal
      maturity.matured shouldBe true

      val rollover = bond.copy(autoRenew = true)
      rollover.cashFlowsAt(15, renewAtMaturity = true).principal shouldBe 0L
      val promises = BondCovenantChoice(debtLimit = true, noNewLoans = true)
      val offer = BondMarket.estimateOffer(bond.principal, 5 * 52, market(healthy, refinancing = true), promises).toOption.get
      val renewedBond = rollover.renewedAt(15, offer)
      renewedBond.settlementCycle shouldBe 15
      renewedBond.maturityCycle shouldBe 15 + offer.term
      renewedBond.autoRenew shouldBe true
      BondCovenantChoice.of(renewedBond.covenants) shouldBe promises
    }

    "cost half a year's coupon to call at first and nothing at maturity" in {
      val bond = CorporateBond(1, 10_000_000L, BigDecimal(0.10), 0, 1, 261, 1, 200_000L, firstCallCycle = Some(1))
      bond.redemptionPremium(1, sofr) shouldBe 500_000L
      bond.redemptionPremium(131, sofr) shouldBe 250_000L
      bond.redemptionPremium(261, sofr) shouldBe 0L
    }

    "cost the interest investors lose when it is not callable" in {
      val bond = CorporateBond(1, 10_000_000L, BigDecimal(0.10), 0, 1, 261, 1, 200_000L)
      val callable = bond.copy(firstCallCycle = Some(105))
      bond.redemptionPremium(1, sofr) should (be > 2_100_000L and be < 2_300_000L) //5% a year for 5 years, at 5%
      bond.redemptionPremium(1, BigDecimal("0.02")) should be > bond.redemptionPremium(1, sofr)
      bond.redemptionPremium(1, BigDecimal("0.12")) shouldBe 0L
      bond.redemptionPremium(261, sofr) shouldBe 0L
      callable.redemptionPremium(1, sofr) should be < bond.redemptionPremium(1, sofr)
      callable.redemptionPremium(104, sofr) shouldBe callable.redemptionPremium(105, sofr) +- 15_000L
      callable.redemptionPremium(105, sofr) shouldBe 500_000L
    }

    "cost principal and premium to pay off early, but nothing before the money has arrived" in {
      val bond = CorporateBond(1, 10_000_000L, BigDecimal(0.10), 0, 1, 261, 1, 200_000L, firstCallCycle = Some(1))
      bond.earlyRepayment(131, sofr) shouldBe 10_250_000L
      bond.earlyRepayment(261, sofr) shouldBe 10_000_000L
      bond.copy(lastPaymentCycle = 0).earlyRepayment(1, sofr) shouldBe 0L
    }

    "keep its ranking and call terms when renewed" in {
      val offer = BondMarket.estimateOffer(10_000_000L, 260, market(healthy, refinancing = true).copy(junior = true), callable = true).toOption.get
      val renewed = CorporateBond(1, 10_000_000L, BigDecimal(0.10), 0, 1, 261, 1, 0L).renewedAt(261, offer)
      renewed.junior shouldBe true
      renewed.firstCallCycle shouldBe Some(261 + 104)
    }

    "simple bank loans" should {
      "price off simulated SOFR plus the bank spread and term premium" in {
        val options = com.patson.model.Bank.getLoanOptions(1_000_000L, BigDecimal(0.085), 100)

        options.head.annualRate shouldBe BigDecimal(0.085)
        options.last.annualRate shouldBe BigDecimal(0.095)
      }
    }
  }
}
